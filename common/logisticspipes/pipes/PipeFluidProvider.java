package logisticspipes.pipes;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import logisticspipes.interfaces.ISpecialTankAccessHandler;
import logisticspipes.interfaces.ISpecialTankUtil;
import logisticspipes.interfaces.ITankUtil;
import logisticspipes.interfaces.routing.IAdditionalTargetInformation;
import logisticspipes.interfaces.routing.ICraftFluids;
import logisticspipes.interfaces.routing.IFilter;
import logisticspipes.interfaces.routing.IRequestFluid;
import logisticspipes.inventory.IExternalCrafter;
import logisticspipes.inventory.SharedStorage;
import logisticspipes.logisticspipes.IRoutedItem;
import logisticspipes.logisticspipes.IRoutedItem.TransportMode;
import logisticspipes.pipes.basic.fluid.FluidRoutedPipe;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.request.ExternalCalculations;
import logisticspipes.request.FluidCraftingTemplate;
import logisticspipes.request.ICraftingTemplate;
import logisticspipes.request.IPromise;
import logisticspipes.request.RequestTree;
import logisticspipes.request.RequestTreeNode;
import logisticspipes.request.resources.FluidResource;
import logisticspipes.request.resources.IResource;
import logisticspipes.routing.FluidLogisticsPromise;
import logisticspipes.routing.order.ExternalFluidOrder;
import logisticspipes.routing.order.ExternalRequest;
import logisticspipes.routing.order.IOrderInfoProvider;
import logisticspipes.routing.order.IOrderInfoProvider.ResourceType;
import logisticspipes.routing.order.LogisticsFluidOrder;
import logisticspipes.routing.order.LogisticsFluidOrderManager;
import logisticspipes.textures.Textures;
import logisticspipes.textures.Textures.TextureType;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.FluidIdentifierStack;
import logisticspipes.utils.item.ItemIdentifier;
import logisticspipes.utils.item.ItemIdentifierStack;
import logisticspipes.utils.tuples.Pair;
import net.minecraft.SharedConstants;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.fluids.FluidStack;
import network.rs485.logisticspipes.connection.NeighborTileEntity;
import javax.annotation.Nullable;

public class PipeFluidProvider extends FluidRoutedPipe implements ICraftFluids {

	/**
	 * How long a crafting order read back from the saved world, whose request the autocrafting system had
	 * not taken on yet, waits for the system to be ready again before it fails.
	 */
	private static final int RESTART_PATIENCE_TICKS = SharedConstants.TICKS_PER_MINUTE;

	/**
	 * How much leaves the pipe each time, for orders of either kind.
	 */
	private static final int SEND_AMOUNT = 5000;

	private int ticksRun = 0;

	public PipeFluidProvider(Item item) {
		super(item);
	}

	@Override
	public void enabledUpdateEntity() {
		super.enabledUpdateEntity();
		touchSharedStores();
		if (ticksRun < RESTART_PATIENCE_TICKS) {
			ticksRun++;
		}
		if (!isNthTick(6)) {
			return;
		}
		LogisticsFluidOrder order = getFluidOrderManager().peekAtTopRequest(ResourceType.PROVIDER);
		if (order != null && send(order, SEND_AMOUNT) == 0) {
			getFluidOrderManager().sendFailed();
		}
		tickCraftingOrders();
	}

	/**
	 * Sends up to {@code limit} mB for {@code order}, the first in line, out of the tanks beside the pipe.
	 *
	 * @return how much was sent
	 */
	private int send(LogisticsFluidOrder order, int limit) {
		AtomicInteger amountToSend = new AtomicInteger(Math.min(order.getAmount(), limit));
		int attempted = amountToSend.get();
		for (Pair<NeighborTileEntity<BlockEntity>, ITankUtil> pair : PipeFluidUtil.INSTANCE.getAdjacentTanks(this, false)) {
			if (amountToSend.get() <= 0) {
				break;
			}
			boolean fallback = true;
			if (pair.getValue2() instanceof ISpecialTankUtil util) {
				fallback = false;
				ISpecialTankAccessHandler handler = util.getSpecialHandler();
				FluidStack drained = handler.drainFrom(pair.getValue1().getTileEntity(), order.getFluid(), amountToSend.get(), false);
				if (drained != null && drained.getAmount() > 0 && order.getFluid().equals(FluidIdentifier.get(drained))) {
					drained = handler.drainFrom(pair.getValue1().getTileEntity(), order.getFluid(), amountToSend.get(), true);
					int amount = drained.getAmount();
					amountToSend.addAndGet(-amount);
					ItemIdentifierStack stack = SimpleServiceLocator.logisticsFluidManager.getFluidContainer(FluidIdentifierStack.getFromStack(drained), getWorld().registryAccess());
					IRoutedItem item = SimpleServiceLocator.routedItemHelper.createNewTravelItem(stack);
					item.setDestination(order.getRouter().getSimpleID());
					item.setTransportMode(TransportMode.Active);
					this.queueRoutedItem(item, pair.getValue1().getDirection());
					getFluidOrderManager().sendSuccessfull(amount, false, item);
					if (amountToSend.get() <= 0) {
						break;
					}
				}
			}
			if (fallback) {
				if (pair.getValue2().containsTanks()) {
					pair.getValue2().tanks().forEach(fluidStack -> {
						if (amountToSend.get() <= 0) {
							return;
						}
						if (fluidStack != null && fluidStack.getFluid() != null) {
							if (order.getFluid().equals(fluidStack.getFluid())) {
								int amount = Math.min(fluidStack.getAmount(), amountToSend.get());
								// Drain the ordered fluid by name, not "whatever comes out first": the
								// amount-only overload takes the first fluid the container reports, which is
								// the right one for a tank holding a single fluid but arbitrary for a storage
								// network holding several, so an order for anything but that one fluid would
								// drain the wrong fluid and get thrown away by the check below.
								FluidIdentifierStack drained = pair.getValue2().drain(order.getFluid().makeFluidIdentifierStack(amount), false);
								if (drained != null && drained.getAmount() > 0 && order.getFluid().equals(drained.getFluid())) {
									drained = pair.getValue2().drain(order.getFluid().makeFluidIdentifierStack(amount), true);
									while (drained.getAmount() < amountToSend.get()) {
										int missing = amountToSend.get() - drained.getAmount();
										FluidIdentifierStack addition = pair.getValue2().drain(order.getFluid().makeFluidIdentifierStack(missing), false);
										if (addition != null && addition.getAmount() > 0 && order.getFluid().equals(addition.getFluid())) {
											addition = pair.getValue2().drain(order.getFluid().makeFluidIdentifierStack(missing), true);
											drained.raiseAmount(addition.getAmount());
										} else {
											break;
										}
									}
									amount = drained.getAmount();
									amountToSend.addAndGet(-amount);
									ItemIdentifierStack stack = SimpleServiceLocator.logisticsFluidManager.getFluidContainer(drained, getWorld().registryAccess());
									IRoutedItem item = SimpleServiceLocator.routedItemHelper.createNewTravelItem(stack);
									item.setDestination(order.getRouter().getSimpleID());
									item.setTransportMode(TransportMode.Active);
									queueRoutedItem(item, pair.getValue1().getDirection());
									getFluidOrderManager().sendSuccessfull(amount, false, item);
								}
							}
						}
					});
				}
			}
		}
		return attempted - amountToSend.get();
	}

	private List<Pair<NeighborTileEntity<BlockEntity>, ITankUtil>> getOfferedTanks() {
		return getOfferedTanks(null);
	}

	/**
	 * The tanks this provider offers {@code fluid} from, or any fluid when that is null: all beside it, but of
	 * the views of one shared store only one, and none when another provider of the network offers that store
	 * already or the request being worked out comes from it. See {@link SharedStorage}.
	 */
	private List<Pair<NeighborTileEntity<BlockEntity>, ITankUtil>> getOfferedTanks(@Nullable FluidIdentifier fluid) {
		List<Pair<NeighborTileEntity<BlockEntity>, ITankUtil>> offered = new ArrayList<>();
		Set<Object> seen = new HashSet<>();
		for (Pair<NeighborTileEntity<BlockEntity>, ITankUtil> tank : PipeFluidUtil.INSTANCE.getAdjacentTanks(this, false)) {
			Object store = tank.getValue2().getSharedStorageKey();
			if (SharedStorage.isExcluded(store, fluid == null ? null : fluid.getItemIdentifier())) {
				continue;
			}
			if (store == null || (seen.add(store)
					&& SharedStorage.isReader(SharedStorage.Kind.FLUIDS, store, getRouter(), getWorld().getGameTime()))) {
				offered.add(tank);
			}
		}
		return offered;
	}

	/**
	 * Tells {@link SharedStorage} which shared stores this provider faces, so that the providers facing
	 * one store agree on which of them offers it.
	 */
	private void touchSharedStores() {
		for (Pair<NeighborTileEntity<BlockEntity>, ITankUtil> tank : PipeFluidUtil.INSTANCE.getAdjacentTanks(this, false)) {
			Object store = tank.getValue2().getSharedStorageKey();
			if (store != null) {
				SharedStorage.touch(SharedStorage.Kind.FLUIDS, store, getRouter(), getWorld().getGameTime());
			}
		}
	}

	@Override
	public Map<FluidIdentifier, Integer> getAvailableFluids() {
		Map<FluidIdentifier, Integer> map = new HashMap<>();
		for (Pair<NeighborTileEntity<BlockEntity>, ITankUtil> pair : getOfferedTanks()) {
			boolean fallback = true;
			if (pair.getValue2() instanceof ISpecialTankUtil) {
				final ISpecialTankUtil util = (ISpecialTankUtil) pair.getValue2();
				fallback = false;
				ISpecialTankAccessHandler handler = util.getSpecialHandler();
				BlockEntity tile = util.getTileEntity();
				Map<FluidIdentifier, Long> tmp = handler.getAvailableLiquid(tile);
				for (Entry<FluidIdentifier, Long> entry : tmp.entrySet()) {
					if (map.containsKey(entry.getKey())) {
						long addition = ((long) map.get(entry.getKey())) + entry.getValue();
						map.put(entry.getKey(), addition > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) addition);
					} else {
						map.put(entry.getKey(), entry.getValue() > Integer.MAX_VALUE ? Integer.MAX_VALUE : entry.getValue().intValue());
					}
				}
			}
			if (fallback) {
				if (pair.getValue2().containsTanks()) {
					pair.getValue2().tanks().forEach(liquid -> {
						if (liquid != null && liquid.getFluid() != null) {
							FluidIdentifier ident = liquid.getFluid();
							if (pair.getValue2().canDrain(ident)) {
								if (pair.getValue2().drain(ident.makeFluidIdentifierStack(1), false) != null) {
									if (map.containsKey(ident)) {
										long addition = ((long) map.get(ident)) + liquid.getAmount();
										map.put(ident, addition > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) addition);
									} else {
										map.put(ident, liquid.getAmount());
									}
								}
							}
						}
					});
				}
			}
		}
		Map<FluidIdentifier, Integer> result = new HashMap<>();
		//Reduce what has been reserved, add.
		for (Entry<FluidIdentifier, Integer> fluid : map.entrySet()) {
			int remaining = fluid.getValue() - getFluidOrderManager().totalFluidsCountInOrders(fluid.getKey());
			if (remaining < 1) {
				continue;
			}
			result.put(fluid.getKey(), remaining);
		}
		return result;
	}

	@Override
	public TextureType getCenterTexture() {
		return Textures.LOGISTICSPIPE_LIQUID_PROVIDER;
	}

	@Override
	public void canProvide(RequestTreeNode tree, RequestTree root, List<IFilter> filter) {
		if (tree.isDone()) {
			return;
		}
		if (!(tree.getRequestType() instanceof FluidResource)) {
			return;
		}
		FluidIdentifier fluid = ((FluidResource) tree.getRequestType()).getFluid();
		AtomicInteger containedAmount = new AtomicInteger(0);
		for (Pair<NeighborTileEntity<BlockEntity>, ITankUtil> pair : getOfferedTanks(fluid)) {
			boolean fallback = true;
			if (pair.getValue2() instanceof ISpecialTankUtil) {
				final ISpecialTankUtil util = (ISpecialTankUtil) pair.getValue2();
				fallback = false;
				ISpecialTankAccessHandler handler = util.getSpecialHandler();
				BlockEntity tile = util.getTileEntity();
				Map<FluidIdentifier, Long> map = handler.getAvailableLiquid(tile);
				if (map.containsKey(fluid)) {
					long addition = (containedAmount.get()) + map.get(fluid);
					containedAmount.set(addition > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) addition);
				}
			}
			if (fallback) {
				if (pair.getValue2().containsTanks()) {
					pair.getValue2().tanks().forEach(liquid -> {
						if (liquid != null && liquid.getFluid() != null) {
							if (fluid.equals(liquid.getFluid())) {
								if (pair.getValue2().canDrain(liquid.getFluid())) {
									if (pair.getValue2().drain(liquid.getFluid().makeFluidIdentifierStack(1), false) != null) {
										long addition = ((long) containedAmount.get()) + liquid.getAmount();
										containedAmount.set(addition > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) addition);
									}
								}
							}
						}
					});
				}
			}
		}
		FluidLogisticsPromise promise = new FluidLogisticsPromise();
		promise.liquid = fluid;
		// Less what earlier orders have been promised and not sent yet, and what this request has.
		int free = containedAmount.get() - getFluidOrderManager().totalFluidsCountInOrders(fluid)
				- root.getAllPromissesFor(this, fluid.getItemIdentifier());
		promise.amount = Math.min(tree.getMissingAmount(), free);
		promise.sender = this;
		promise.type = ResourceType.PROVIDER;
		if (promise.amount > 0) {
			tree.addPromise(promise);
		}
	}

	@Override
	public IOrderInfoProvider fullFill(FluidLogisticsPromise promise, IRequestFluid destination, ResourceType type, IAdditionalTargetInformation info) {
		if (type == ResourceType.CRAFTING) {
			ItemIdentifier wanted = promise.liquid.getItemIdentifier();
			IExternalCrafter crafter = findCrafterFor(wanted);
			// Without a crafter the order fails on the next tick.
			IExternalCrafter.Job job = crafter == null ? IExternalCrafter.SettledJob.FAILED
					: crafter.startCrafting(wanted, promise.amount);
			return getFluidOrderManager().addExternalCraftingOrder(promise, destination, info, new ExternalRequest(job));
		}
		return getFluidOrderManager().addOrder(promise, destination, type, info);
	}

	/* Crafting through an autocrafting system behind the tanks */

	private static Stream<IExternalCrafter> crafters(List<Pair<NeighborTileEntity<BlockEntity>, ITankUtil>> tanks) {
		return tanks.stream().map(tank -> tank.getValue2().getExternalCrafter()).filter(Objects::nonNull);
	}

	/**
	 * @param wanted the container of the fluid
	 */
	@Nullable
	private IExternalCrafter findCrafterFor(ItemIdentifier wanted) {
		return crafters(getOfferedTanks(FluidIdentifier.get(wanted))).filter(crafter -> crafter.canCraft(wanted))
				.findFirst().orElse(null);
	}

	@Override
	public Collection<FluidIdentifier> getCraftedFluids() {
		return crafters(getOfferedTanks())
				.flatMap(crafter -> crafter.getCraftables().stream())
				.filter(ItemIdentifier::isFluidContainer)
				.map(FluidIdentifier::get)
				.filter(Objects::nonNull)
				.collect(Collectors.toSet());
	}

	@Override
	public boolean canCraft(IResource toCraft) {
		return toCraft instanceof FluidResource fluid && findCrafterFor(fluid.getFluid().getItemIdentifier()) != null;
	}

	@Override
	public @Nullable ICraftingTemplate addCrafting(IResource toCraft) {
		if (!isEnabled() || !(toCraft instanceof FluidResource fluid)) {
			return null;
		}
		IExternalCrafter crafter = findCrafterFor(fluid.getFluid().getItemIdentifier());
		return crafter == null ? null : new ExternalCraftingTemplate(fluid.getFluid(), crafter, this);
	}

	@Override
	public void registerExtras(IPromise promise) {
		// The system keeps what it makes beyond the order.
	}

	@Override
	public int getTodo() {
		int amount = 0;
		for (LogisticsFluidOrder order : getFluidOrderManager()) {
			if (order.getType() == ResourceType.CRAFTING) {
				amount += order.getAmount();
			}
		}
		return Math.ceilDiv(amount, 1000);
	}

	@Override
	public void itemCouldNotBeSend(ItemIdentifierStack item, IAdditionalTargetInformation info) {
		// Nothing is ever requested for this pipe: the system brings its own ingredients.
	}

	/**
	 * Moves the crafting orders along: follows the requests handed to the autocrafting system, sends what it
	 * has made so far and gives up on the orders it cannot make.
	 */
	private void tickCraftingOrders() {
		LogisticsFluidOrderManager orders = getFluidOrderManager();
		int left = SEND_AMOUNT;
		LogisticsFluidOrder firstDeferred = null;
		while (left > 0) {
			LogisticsFluidOrder order = orders.peekAtTopRequest(ResourceType.CRAFTING);
			if (order == null || order == firstDeferred) {
				return;
			}
			if (!(order instanceof ExternalFluidOrder external)) {
				orders.sendFailed();
				continue;
			}
			ExternalRequest request = external.getRequest();
			IExternalCrafter.Job job = request.findJob(order.getFluid().getItemIdentifier(), order.getAmount(),
					this::findCrafterFor, () -> crafters(getOfferedTanks()).findFirst().orElse(null),
					ticksRun >= RESTART_PATIENCE_TICKS);
			int available = 0;
			if (job != null) {
				IExternalCrafter.State state = job.poll();
				available = state == IExternalCrafter.State.PENDING ? 0 : availableForCrafting(order.getFluid());
				if (state == IExternalCrafter.State.FAILED
						|| request.hasRunDry(state, available <= 0, getWorld().getGameTime())) {
					orders.sendFailed();
					continue;
				}
			}
			int sent = available <= 0 ? 0 : send(order, Math.min(left, available));
			if (sent <= 0) {
				// Not made yet, or the system is not back yet after loading: look at the next order, and stop
				// once every one has been looked at.
				if (firstDeferred == null) {
					firstDeferred = order;
				}
				orders.deferSend();
				continue;
			}
			left -= sent;
		}
	}

	/**
	 * How much of {@code fluid} the tanks hold beyond what the plain provider orders have already been
	 * promised, so a crafting order does not take what was there before it.
	 */
	private int availableForCrafting(FluidIdentifier fluid) {
		long stored = 0;
		Set<Object> seen = new HashSet<>();
		for (Pair<NeighborTileEntity<BlockEntity>, ITankUtil> tank : PipeFluidUtil.INSTANCE.getAdjacentTanks(this, false)) {
			Object store = tank.getValue2().getSharedStorageKey();
			if (store == null || seen.add(store)) {
				stored += tank.getValue2().tanks().filter(content -> fluid.equals(content.getFluid()))
						.mapToLong(FluidIdentifierStack::getAmount).sum();
			}
		}
		return (int) Math.min(Integer.MAX_VALUE,
				stored - getFluidOrderManager().countOrdered(fluid, ResourceType.PROVIDER));
	}

	@Override
	public void onAllowedRemoval() {
		LogisticsFluidOrderManager orders = getFluidOrderManager();
		while (orders.hasOrders(ResourceType.PROVIDER, ResourceType.CRAFTING)) {
			if (orders.peekAtTopRequest(ResourceType.PROVIDER, ResourceType.CRAFTING) instanceof ExternalFluidOrder order) {
				order.getRequest().cancel();
			}
			orders.sendFailed();
		}
	}

	@Override
	public int useHeldFluid(FluidIdentifierStack held) {
		return fillTanksWithSameFluid(held);
	}

	@Override
	public boolean canInsertToTanks() {
		return true;
	}

	@Override
	public boolean canInsertFromSideToTanks() {
		return true;
	}

	@Override
	//work in progress, currently not active code.
	public void collectSpecificInterests(Collection<ItemIdentifier> itemIdentifiers) {
		getCraftedFluids().forEach(fluid -> itemIdentifiers.add(fluid.getItemIdentifier()));
		for (Pair<NeighborTileEntity<BlockEntity>, ITankUtil> pair : getOfferedTanks()) {
			boolean fallback = true;
			if (pair.getValue2() instanceof ISpecialTankUtil) {
				final ISpecialTankUtil util = (ISpecialTankUtil) pair.getValue2();
				fallback = false;
				ISpecialTankAccessHandler handler = util.getSpecialHandler();
				BlockEntity tile = util.getTileEntity();
				handler.getAvailableLiquid(tile).keySet().stream()
						.map(FluidIdentifier::getItemIdentifier)
						.forEach(itemIdentifiers::add);
			}
			if (fallback) {
				if (pair.getValue2().containsTanks()) {
					pair.getValue2().tanks().forEach(liquid -> {
						if (liquid != null && liquid.getFluid() != null) {
							if (pair.getValue2().canDrain(liquid.getFluid())) {
								if (pair.getValue2().drain(1, false) != null) {
									FluidIdentifier ident = liquid.getFluid();
									itemIdentifiers.add(ident.getItemIdentifier());
								}
							}
						}
					});
				}
			}
		}
	}

	@Override
	public boolean canReceiveFluid() {
		return false;
	}

	/**
	 * What an autocrafting system makes, any amount at a time. It brings the ingredients itself, so the
	 * recipe has none.
	 */
	private static final class ExternalCraftingTemplate extends FluidCraftingTemplate {

		private final ExternalCalculations calculations;

		private ExternalCraftingTemplate(FluidIdentifier fluid, IExternalCrafter crafter, PipeFluidProvider provider) {
			super(fluid.makeFluidIdentifierStack(1), provider, 0);
			calculations = new ExternalCalculations(crafter, fluid.getItemIdentifier());
		}

		@Override
		public int getMaxCraftingSets(int wanted) {
			return calculations.getCraftable(wanted);
		}

		@Override
		public List<IResource> getMissingFor(int sets) {
			return calculations.getMissing();
		}
	}
}
