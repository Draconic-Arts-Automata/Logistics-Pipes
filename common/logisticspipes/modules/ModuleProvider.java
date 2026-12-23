package logisticspipes.modules;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.annotation.Nullable;

import com.google.common.collect.ImmutableList;
import logisticspipes.gui.hud.modules.HUDProviderModule;
import logisticspipes.interfaces.IClientInformationProvider;
import logisticspipes.interfaces.IHUDModuleHandler;
import logisticspipes.interfaces.IHUDModuleRenderer;
import logisticspipes.interfaces.IInventoryUtil;
import logisticspipes.interfaces.ILegacyActiveModule;
import logisticspipes.interfaces.IModuleInventoryReceive;
import logisticspipes.interfaces.IModuleWatchReciver;
import logisticspipes.interfaces.IPipeServiceProvider;
import logisticspipes.interfaces.routing.IAdditionalTargetInformation;
import logisticspipes.interfaces.routing.ICraftItems;
import logisticspipes.interfaces.routing.IFilter;
import logisticspipes.interfaces.routing.IProvideItems;
import logisticspipes.interfaces.routing.IRequestItems;
import logisticspipes.inventory.IExternalCrafter;
import logisticspipes.inventory.SharedStorage;
import logisticspipes.logistics.LogisticsManager;
import logisticspipes.logisticspipes.IRoutedItem;
import logisticspipes.network.NewGuiHandler;
import logisticspipes.network.PacketHandler;
import logisticspipes.network.abstractguis.ModuleCoordinatesGuiProvider;
import logisticspipes.network.abstractguis.ModuleInHandGuiProvider;
import logisticspipes.network.guis.module.inhand.ProviderModuleInHand;
import logisticspipes.network.guis.module.inpipe.ProviderModuleGuiProvider;
import logisticspipes.network.packets.hud.HUDStartModuleWatchingPacket;
import logisticspipes.network.packets.hud.HUDStopModuleWatchingPacket;
import logisticspipes.network.packets.module.ModuleInventory;
import logisticspipes.network.packets.modules.SneakyModuleDirectionUpdate;
import logisticspipes.particle.Particles;
import logisticspipes.pipes.basic.CoreRoutedPipe.ItemSendMode;
import logisticspipes.proxy.MainProxy;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.proxy.computers.interfaces.CCCommand;
import logisticspipes.proxy.computers.interfaces.CCType;
import logisticspipes.request.ICraftingTemplate;
import logisticspipes.request.IPromise;
import logisticspipes.request.ItemCraftingTemplate;
import logisticspipes.request.RequestTree;
import logisticspipes.request.RequestTreeNode;
import logisticspipes.request.resources.DictResource;
import logisticspipes.request.resources.IResource;
import logisticspipes.request.resources.ItemResource;
import logisticspipes.routing.IRouter;
import logisticspipes.routing.LogisticsPromise;
import logisticspipes.routing.order.ExternalCraftingOrder;
import logisticspipes.routing.order.IOrderInfoProvider.ResourceType;
import logisticspipes.routing.order.LogisticsItemOrder;
import logisticspipes.routing.order.LogisticsItemOrderManager;
import logisticspipes.routing.order.LogisticsOrder;
import logisticspipes.utils.PlayerCollectionList;
import logisticspipes.utils.SinkReply;
import logisticspipes.utils.item.ItemIdentifier;
import logisticspipes.utils.item.ItemIdentifierInventory;
import logisticspipes.utils.item.ItemIdentifierStack;
import logisticspipes.utils.tuples.Pair;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import network.rs485.logisticspipes.connection.NeighborTileEntity;
import network.rs485.logisticspipes.inventory.IItemIdentifierInventory;
import network.rs485.logisticspipes.inventory.ProviderMode;
import network.rs485.logisticspipes.module.Gui;
import network.rs485.logisticspipes.module.SneakyDirection;
import network.rs485.logisticspipes.property.BooleanProperty;
import network.rs485.logisticspipes.property.EnumProperty;
import network.rs485.logisticspipes.property.ItemIdentifierInventoryProperty;
import network.rs485.logisticspipes.property.NullableEnumProperty;
import network.rs485.logisticspipes.property.Property;

/**
 * Supplies the network from the inventories next to it. When such an inventory has an autocrafting
 * system behind it, an Applied Energistics 2 network seen through an ME Interface, the provider also
 * offers to craft what that system can make: it hands the request on and sends the result once it
 * shows up in the inventory.
 */
@CCType(name = "Provider Module")
public class ModuleProvider extends LogisticsModule implements SneakyDirection, ILegacyActiveModule,
		IClientInformationProvider, IHUDModuleHandler, IModuleWatchReciver, IModuleInventoryReceive, Gui,
		ICraftItems {

	/**
	 * How long a crafting order read back from the saved world, whose request the autocrafting
	 * system had not taken on yet, waits for the system to be ready again before it fails.
	 */
	private static final int RESTART_PATIENCE_TICKS = SharedConstants.TICKS_PER_MINUTE;

	/**
	 * How long a crafting order whose request is no longer being made waits for something to send before
	 * it fails: a moment, for a network that is just being put together again.
	 */
	private static final int ENDED_PATIENCE_TICKS = 5 * SharedConstants.TICKS_PER_SECOND;

	public final ArrayList<ItemIdentifierStack> displayList = new ArrayList<>();
	public final ItemIdentifierInventoryProperty filterInventory = new ItemIdentifierInventoryProperty(
			new ItemIdentifierInventory(9, "Items to provide (or empty for all)", 1), "filterInv");
	public final BooleanProperty isActive = new BooleanProperty(false, "isActive");
	public final BooleanProperty isExclusionFilter = new BooleanProperty(false, "filterisexclude");
	public final EnumProperty<ProviderMode> providerMode =
			new EnumProperty<>(ProviderMode.DEFAULT, "extractionMode", ProviderMode.values());
	public final NullableEnumProperty<Direction> sneakyDirection =
			new NullableEnumProperty<>(null, "sneakydirection", Direction.values());
	public final ImmutableList<Property<?>> propertyList = ImmutableList.<Property<?>>builder()
			.add(filterInventory)
			.add(isActive)
			.add(isExclusionFilter)
			.add(providerMode)
			.add(sneakyDirection)
			.build();
	private final Map<ItemIdentifier, Integer> displayMap = new TreeMap<>();
	private final ArrayList<ItemIdentifierStack> oldList = new ArrayList<>();
	private final PlayerCollectionList localModeWatchers = new PlayerCollectionList();
	private final IHUDModuleRenderer HUD = new HUDProviderModule(this);
	/**
	 * How many ticks this module has run, to know when the autocrafting system has had time to
	 * come back after loading.
	 */
	private int ticksRun = 0;

	public ModuleProvider() {}

	public static String getName() {
		return "provider";
	}

	@Override
	public String getLPName() {
		return getName();
	}

	/**
	 * Returns a list of all the properties of this module.
	 */
	@Override
	public List<Property<?>> getProperties() {
		return propertyList;
	}

	@Override
	public Direction getSneakyDirection() {
		return sneakyDirection.getValue();
	}

	@Override
	public void setSneakyDirection(Direction direction) {
		sneakyDirection.setValue(direction);
		MainProxy.runOnServer(getWorld(), () -> () ->
				MainProxy.sendToPlayerList(
						PacketHandler.getPacket(SneakyModuleDirectionUpdate.class)
								.setDirection(sneakyDirection.getValue())
								.setModulePos(this),
						localModeWatchers
				)
		);
	}

	protected int neededEnergy() {
		return (int) (1 * Math.pow(1.1, getUpgradeManager().getItemExtractionUpgrade()) * Math
				.pow(1.2, getUpgradeManager().getItemStackExtractionUpgrade()));
	}

	protected int itemsToExtract() {
		return 8 * (int) Math.pow(2, getUpgradeManager().getItemExtractionUpgrade());
	}

	protected int stacksToExtract() {
		return 1 + getUpgradeManager().getItemStackExtractionUpgrade();
	}

	public ItemSendMode itemSendMode() {
		return getUpgradeManager().getItemExtractionUpgrade() > 0 ? ItemSendMode.Fast : ItemSendMode.Normal;
	}

	@Override
	public @Nullable SinkReply sinksItem(ItemStack stack, ItemIdentifier item, int bestPriority, int bestCustomPriority,
			boolean allowDefault, boolean includeInTransit, boolean forcePassive) {
		return null;
	}

	@Override
	public void tick() {
		final IPipeServiceProvider service = this.service;
		if (service == null) return;
		if (service.isNthTick(6)) {
			checkUpdate(null);
		}
		touchSharedStores(service);
		if (ticksRun < RESTART_PATIENCE_TICKS) {
			ticksRun++;
		}
		int itemsLeft = itemsToExtract();
		int stacksLeft = stacksToExtract();
		LogisticsItemOrder firstOrder = null;
		LogisticsItemOrder order = null;
		while (itemsLeft > 0 && stacksLeft > 0 && service.getItemOrderManager().hasOrders(ResourceType.PROVIDER) && (
				firstOrder == null || firstOrder != order)) {
			if (firstOrder == null) {
				firstOrder = order;
			}
			order = service.getItemOrderManager().peekAtTopRequest(ResourceType.PROVIDER);
			int sent = sendStack(order.getResource().stack, itemsLeft, order.getDestination().getRouter().getSimpleID(),
					order.getInformation());
			if (sent < 0) {
				break;
			}
			service.spawnParticle(Particles.VIOLET_SPARKLE, 3);
			stacksLeft -= 1;
			itemsLeft -= sent;
		}
		tickCraftingOrders(service, itemsLeft, stacksLeft);
	}

	/**
	 * Moves the crafting orders along: follows the requests handed to the autocrafting system, sends
	 * what it has made so far and gives up on the orders it cannot make.
	 */
	private void tickCraftingOrders(IPipeServiceProvider service, int itemsLeft, int stacksLeft) {
		LogisticsItemOrderManager orderManager = service.getItemOrderManager();
		LogisticsItemOrder firstDeferred = null;
		while (itemsLeft > 0 && stacksLeft > 0) {
			LogisticsItemOrder order = orderManager.peekAtTopRequest(ResourceType.CRAFTING);
			if (order == null || order == firstDeferred) {
				break;
			}
			IExternalCrafter.Job job = isOwn(order) ? jobOf((ExternalCraftingOrder) order) : null;
			if (job == null) {
				// Another module's order, such as a crafter's in the same chassis, or one of ours
				// whose autocrafting system is not back yet after loading.
				if (firstDeferred == null) {
					firstDeferred = order;
				}
				orderManager.deferSend();
				continue;
			}
			IExternalCrafter.State state = job.poll();
			if (state == IExternalCrafter.State.FAILED) {
				orderManager.sendFailed();
				continue;
			}
			ItemIdentifier item = order.getResource().getItem();
			boolean nothingToSend = state == IExternalCrafter.State.PENDING
				|| availableForCrafting(orderManager, item) <= 0;
			if (hasRunDry((ExternalCraftingOrder) order, state, nothingToSend)) {
				orderManager.sendFailed();
				continue;
			}
			if (nothingToSend) {
				// Not made yet: look at the next order, and stop once every one has been looked at.
				if (firstDeferred == null) {
					firstDeferred = order;
				}
				orderManager.deferSend();
				continue;
			}
			int sent = sendStack(order.getResource().stack, itemsLeft, order.getDestination().getRouter().getSimpleID(),
					order.getInformation());
			if (sent < 0) {
				break;
			}
			service.spawnParticle(Particles.VIOLET_SPARKLE, 3);
			stacksLeft -= 1;
			itemsLeft -= sent;
		}
	}

	/**
	 * Whether nothing more will come for an order: the system is no longer making it, because it was
	 * cancelled there or because someone else took the result, and there has been nothing to send for a
	 * while.
	 */
	private boolean hasRunDry(ExternalCraftingOrder order, IExternalCrafter.State state, boolean nothingToSend) {
		Level level = getWorld();
		if (state != IExternalCrafter.State.ENDED || !nothingToSend || level == null) {
			order.clearEnded();
			return false;
		}
		return order.markEnded(level.getGameTime()) >= ENDED_PATIENCE_TICKS;
	}

	private boolean isOwn(LogisticsItemOrder order) {
		return order instanceof ExternalCraftingOrder external && external.getOwnerSlot() == getPositionInt();
	}

	/**
	 * The request behind one of this provider's crafting orders. An order read back from the saved
	 * world has none yet: when the system had taken it on, it is looked up there, since the system
	 * saves its jobs too; otherwise it is handed to the system again once that is ready, or failed
	 * when it does not come back.
	 *
	 * @return the request, or null while the order has to wait for the system
	 */
	@Nullable
	private IExternalCrafter.Job jobOf(ExternalCraftingOrder order) {
		IExternalCrafter.Job job = order.getJob();
		if (job != null) {
			return job;
		}
		if (order.isAccepted()) {
			String reference = order.getReference();
			if (reference == null) {
				job = IExternalCrafter.SettledJob.ACCEPTED;
			} else {
				ItemIdentifier item = order.getResource().getItem();
				IExternalCrafter crafter = findCrafterFor(item);
				if (crafter == null) {
					// Its pattern may be gone since, and the system still be making this one.
					crafter = externalCrafters().findFirst().orElse(null);
				}
				if (crafter == null) {
					return null;
				}
				job = crafter.resumeCrafting(item, reference);
			}
		} else {
			ItemIdentifier item = order.getResource().getItem();
			IExternalCrafter crafter = findCrafterFor(item);
			if (crafter != null) {
				job = crafter.startCrafting(item, order.getAmount());
			} else if (ticksRun >= RESTART_PATIENCE_TICKS) {
				job = IExternalCrafter.SettledJob.FAILED;
			} else {
				return null;
			}
		}
		order.setJob(job);
		return job;
	}

	/**
	 * How many of {@code item} the inventories hold beyond what the plain provider orders have
	 * already been promised, so a crafting order does not take what was there before it.
	 */
	private int availableForCrafting(LogisticsItemOrderManager orderManager, ItemIdentifier item) {
		int promised = 0;
		for (LogisticsItemOrder order : orderManager) {
			if (order.getType() == ResourceType.PROVIDER && order.getResource().getItem().equals(item)) {
				promised += order.getAmount();
			}
		}
		return getTotalItemCount(item) - promised;
	}

	public boolean filterBlocksItem(ItemIdentifier item) {
		if (filterInventory.isEmpty()) {
			return false;
		}
		boolean isFiltered = filterInventory.containsItem(item);
		return isExclusionFilter.getValue() == isFiltered;
	}

	@Override
	public void onBlockRemoval() {
		final IPipeServiceProvider service = this.service;
		if (service == null) return;
		LogisticsItemOrderManager orderManager = service.getItemOrderManager();
		LogisticsItemOrder firstSkipped = null;
		while (true) {
			LogisticsItemOrder order = orderManager.peekAtTopRequest(ResourceType.PROVIDER, ResourceType.CRAFTING);
			if (order == null || order == firstSkipped) {
				break;
			}
			if (order.getType() == ResourceType.CRAFTING && !isOwn(order)) {
				// Another module's crafting order: it fails it itself.
				if (firstSkipped == null) {
					firstSkipped = order;
				}
				orderManager.deferSend();
				continue;
			}
			if (order instanceof ExternalCraftingOrder external && external.getJob() != null) {
				external.getJob().cancel();
			}
			orderManager.sendFailed();
		}
	}

	public Stream<IInventoryUtil> inventoriesWithMode() {
		final IPipeServiceProvider service = this.service;
		if (service == null) return Stream.empty();
		return service.getAvailableAdjacent().inventories().stream()
				.map(this::getInventoryUtilWithMode)
				.filter(Objects::nonNull)
				.filter(this::offersStore);
	}

	/**
	 * The inventories this provider offers {@code item} from: those of {@link #inventoriesWithMode}
	 * that the request being worked out does not leave out for it.
	 */
	private Stream<IInventoryUtil> inventoriesFor(ItemIdentifier item) {
		return inventoriesWithMode().filter(inv -> !SharedStorage.isExcluded(inv.getSharedStorageKey(), item));
	}

	/**
	 * Whether this provider offers {@code inventory}: always, unless it is a view of a shared store
	 * that another provider of the network offers already, or that the request being worked out
	 * leaves out entirely. See {@link SharedStorage}.
	 */
	private boolean offersStore(IInventoryUtil inventory) {
		Object key = inventory.getSharedStorageKey();
		if (key == null) {
			return true;
		}
		if (SharedStorage.isExcluded(key, null)) {
			return false;
		}
		IPipeServiceProvider service = this.service;
		Level level = getWorld();
		return service == null || level == null
				|| SharedStorage.isReader(key, service.getRouter(), level.getGameTime());
	}

	/**
	 * Tells {@link SharedStorage} which shared stores this provider faces, so that the providers
	 * facing one store agree on which of them offers it.
	 */
	private void touchSharedStores(IPipeServiceProvider service) {
		Level level = getWorld();
		if (level == null) {
			return;
		}
		for (NeighborTileEntity<BlockEntity> neighbor : service.getAvailableAdjacent().inventories()) {
			IInventoryUtil inventory = getInventoryUtilWithMode(neighbor);
			Object key = inventory == null ? null : inventory.getSharedStorageKey();
			if (key != null) {
				SharedStorage.touch(key, service.getRouter(), level.getGameTime());
			}
		}
	}

	@Override
	public void canProvide(RequestTreeNode tree, RequestTree root, List<IFilter> filters) {
		List<ItemIdentifier> possible = new ArrayList<>();
		if (tree.getRequestType() instanceof ItemResource) {
			possible.add(((ItemResource) tree.getRequestType()).getItem());
		} else if (tree.getRequestType() instanceof DictResource) {
			possible.addAll(
					inventoriesWithMode()
							.map(IInventoryUtil::getItemsAndCount)
							.flatMap(inventory -> inventory.keySet().stream())
							.filter(item -> tree.getRequestType().matches(item, IResource.MatchSettings.NORMAL))
							.collect(Collectors.toList())
			);
		}
		for (ItemIdentifier item : possible) {
			int canProvide = getAvailableItemCount(item);
			canProvide -= root.getAllPromissesFor((IProvideItems) service, item);
			canProvide = Math.min(canProvide, tree.getMissingAmount());
			if (canProvide < 1) {
				continue;
			}
			LogisticsPromise promise = new LogisticsPromise(item, canProvide, (IProvideItems) service,
					ResourceType.PROVIDER);
			tree.addPromise(promise);
		}
	}

	@Override
	public LogisticsOrder fullFill(LogisticsPromise promise, IRequestItems destination,
			IAdditionalTargetInformation info) {
		final IPipeServiceProvider service = this.service;
		if (service == null) return null;
		service.spawnParticle(Particles.WHITE_SPARKLE, 2);
		if (promise.type == ResourceType.CRAFTING) {
			IExternalCrafter crafter = findCrafterFor(promise.item);
			// Without a crafter the order fails on the next tick.
			IExternalCrafter.Job job = crafter == null
					? IExternalCrafter.SettledJob.FAILED
					: crafter.startCrafting(promise.item, promise.numberOfItems);
			return service.getItemOrderManager().addExternalCraftingOrder(
					new ItemIdentifierStack(promise.item, promise.numberOfItems), destination, info, getPositionInt(),
					job);
		}
		return service.getItemOrderManager()
				.addOrder(new ItemIdentifierStack(promise.item, promise.numberOfItems), destination,
						ResourceType.PROVIDER, info);
	}

	/* Crafting through an autocrafting system behind the inventory */

	/**
	 * The autocrafting systems behind the inventories this provider faces.
	 */
	private Stream<IExternalCrafter> externalCrafters() {
		return inventoriesWithMode().map(IInventoryUtil::getExternalCrafter).filter(Objects::nonNull);
	}

	@Nullable
	private IExternalCrafter findCrafterFor(ItemIdentifier item) {
		if (filterBlocksItem(item)) {
			return null;
		}
		return inventoriesFor(item).map(IInventoryUtil::getExternalCrafter).filter(Objects::nonNull)
				.filter(crafter -> crafter.canCraft(item)).findFirst().orElse(null);
	}

	@Nullable
	private static ItemIdentifier itemOf(IResource resource) {
		if (resource instanceof ItemResource itemResource) {
			return itemResource.getItem();
		}
		if (resource instanceof DictResource dictResource) {
			return dictResource.getItem();
		}
		return null;
	}

	@Override
	public boolean canCraft(IResource toCraft) {
		ItemIdentifier item = itemOf(toCraft);
		return item != null && findCrafterFor(item) != null;
	}

	@Override
	public @Nullable ICraftingTemplate addCrafting(IResource toCraft) {
		ItemIdentifier item = itemOf(toCraft);
		if (item == null) {
			return null;
		}
		IExternalCrafter crafter = findCrafterFor(item);
		return crafter == null ? null : new ExternalCraftingTemplate(item, crafter, this);
	}

	@Override
	public List<ItemIdentifierStack> getCraftedItems() {
		return craftableItems().stream().map(item -> new ItemIdentifierStack(item, 1)).collect(Collectors.toList());
	}

	/**
	 * What the autocrafting systems behind the inventories can make, less what the filter blocks.
	 */
	public Set<ItemIdentifier> craftableItems() {
		return externalCrafters()
				.flatMap(crafter -> crafter.getCraftables().stream())
				.filter(item -> !filterBlocksItem(item))
				.collect(Collectors.toSet());
	}

	@Override
	public void registerExtras(IPromise promise) {
		// The system makes exactly what is asked, so there is never anything left over.
	}

	@Override
	public int getTodo() {
		final IPipeServiceProvider service = this.service;
		if (service == null) return 0;
		int todo = 0;
		for (LogisticsItemOrder order : service.getItemOrderManager()) {
			if (isOwn(order)) {
				todo += order.getAmount();
			}
		}
		return todo;
	}

	@Override
	public IRouter getRouter() {
		return Objects.requireNonNull(service, "service was null").getRouter();
	}

	@Override
	public int getID() {
		final IPipeServiceProvider service = this.service;
		return service == null ? -1 : service.getRouter().getSimpleID();
	}

	@Override
	public int compareTo(IRequestItems other) {
		return Integer.compare(getID(), other.getID());
	}

	@Override
	public void itemCouldNotBeSend(ItemIdentifierStack item, IAdditionalTargetInformation info) {
		// Nothing is ever requested for this provider: the system brings its own ingredients.
	}

	@Override
	public void itemLost(ItemIdentifierStack item, IAdditionalTargetInformation info) {}

	@Override
	public void itemArrived(ItemIdentifierStack item, IAdditionalTargetInformation info) {}

	private int getAvailableItemCount(ItemIdentifier item) {
		final IPipeServiceProvider service = this.service;
		if (service == null) return 0;
		return getTotalItemCount(item) - service.getItemOrderManager().totalItemsCountInOrders(item);
	}

	@Override
	public void getAllItems(Map<ItemIdentifier, Integer> items, List<IFilter> filters) {
		final IPipeServiceProvider service = this.service;
		if (service == null) return;
		items.putAll(
				inventoriesWithMode()
						.map(IInventoryUtil::getItemsAndCount)
						.flatMap(inventory -> inventory.entrySet().stream())
						.filter(item -> {
							if (items.containsKey(item.getKey()))
								return false; // already provided by any previous module. No comparison of the amount
							if (filterBlocksItem(item.getKey())) return false; // skip provider-filtered items
							final boolean blockedInFilters = filters.stream().anyMatch(
									filter -> filter.isBlocked() == filter.isFilteredItem(item.getKey().getUndamaged())
											|| filter.blockProvider()
							);
							return !blockedInFilters; // skip filters-parameter-filtered items
						})
						.map(item ->
								new Pair<>(item.getKey(), item.getValue() - service.getItemOrderManager()
										.totalItemsCountInOrders(item.getKey()))
						)
						.filter(itemIdentAndRemaining -> itemIdentAndRemaining.getValue2()
								> 0) // reduce what has been reserved
						.collect(Pair.toMap(Integer::sum)) // sum up the provided amount by the inventories
		);
	}

	// returns -1 on permanently failed, don't try another stack this tick
	// returns 0 on "unable to do this delivery"
	public int sendStack(ItemIdentifierStack stack, int maxCount, int destination, IAdditionalTargetInformation info) {
		final IPipeServiceProvider service = this.service;
		if (service == null) return -1;

		ItemIdentifier item = stack.getItem();

		Iterator<Pair<IInventoryUtil, Direction>> iterator = service.getAvailableAdjacent().inventories().stream()
				.flatMap(neighbor -> {
					final IInventoryUtil invUtil = getInventoryUtilWithMode(neighbor);
					if (invUtil == null) return Stream.empty();
					return Stream.of(new Pair<>(invUtil, neighbor.getDirection()));
				}).iterator();

		while (iterator.hasNext()) {
			final Pair<IInventoryUtil, Direction> current = iterator.next();
			int available = current.getValue1().itemCount(item);
			if (available == 0) {
				continue;
			}

			int wanted = Math.min(available, stack.getStackSize());
			wanted = Math.min(wanted, maxCount);
			wanted = Math.min(wanted, item.getMaxStackSize());
			IRouter dRtr = SimpleServiceLocator.routerManager.getServerRouter(destination);
			if (dRtr == null) {
				service.getItemOrderManager().sendFailed();
				return 0;
			}
			SinkReply reply = LogisticsManager
					.canSink(stack.makeNormalStack(), dRtr, null, true, stack.getItem(), null, true, false);
			boolean deferSend = false;
			if (reply != null) {// some pipes are not aware of the space in the adjacent inventory, so they return null
				if (reply.maxNumberOfItems < wanted) {
					wanted = reply.maxNumberOfItems;
					if (wanted <= 0) {
						service.getItemOrderManager().deferSend();
						return 0;
					}
					deferSend = true;
				}
			}
			if (!service.canUseEnergy(wanted * neededEnergy())) {
				return -1;
			}
			ItemStack removed = current.getValue1().getMultipleItems(item, wanted);
			if (removed.isEmpty()) {
				continue;
			}
			int sent = removed.getCount();
			service.useEnergy(sent * neededEnergy());

			final IRoutedItem routedItem = service
					.sendStack(removed, destination, itemSendMode(), info, current.getValue2());
			service.getItemOrderManager().sendSuccessfull(sent, deferSend, routedItem);
			return sent;
		}

		service.getItemOrderManager().sendFailed();
		return 0;
	}

	public int getTotalItemCount(final ItemIdentifier item) {
		if (filterBlocksItem(item)) return 0;
		return inventoriesFor(item).map(invUtil -> invUtil.itemCount(item)).reduce(Integer::sum).orElse(0);
	}

	/*** GUI STUFF ***/

	@CCCommand(description = "Returns the FilterInventory of this Module")
	public IItemIdentifierInventory getFilterInventory() {
		return filterInventory;
	}

	@Override
	public List<String> getClientInformation() {
		List<String> list = new ArrayList<>();
		list.add(!(boolean) isExclusionFilter.getValue() ? "Included" : "Excluded");
		list.add("Mode: " + providerMode.getValue().name());
		list.add("Filter: ");
		list.add("<inventory>");
		list.add("<that>" + filterInventory.getTagKey());
		return list;
	}

	private void checkUpdate(Player player) {
		if (localModeWatchers.size() == 0 && player == null) {
			return;
		}
		displayList.clear();
		displayMap.clear();
		getAllItems(displayMap, new ArrayList<>(0));
		displayList.ensureCapacity(displayMap.size());
		displayList.addAll(displayMap.entrySet().stream()
				.map(item -> new ItemIdentifierStack(item.getKey(), item.getValue()))
				.collect(Collectors.toList()));
		if (!oldList.equals(displayList)) {
			oldList.clear();
			oldList.ensureCapacity(displayList.size());
			oldList.addAll(displayList);
			MainProxy.sendToPlayerList(
					PacketHandler.getPacket(ModuleInventory.class).setIdentList(displayList).setModulePos(this)
							.setCompressable(true), localModeWatchers);
		} else if (player != null) {
			MainProxy.sendPacketToPlayer(
					PacketHandler.getPacket(ModuleInventory.class).setIdentList(displayList).setModulePos(this)
							.setCompressable(true), player);
		}
	}

	@Override
	public void startHUDWatching() {
		MainProxy.sendPacketToServer(PacketHandler.getPacket(HUDStartModuleWatchingPacket.class).setModulePos(this));
	}

	@Override
	public void stopHUDWatching() {
		MainProxy.sendPacketToServer(PacketHandler.getPacket(HUDStopModuleWatchingPacket.class).setModulePos(this));
	}

	@Override
	public void startWatching(Player player) {
		localModeWatchers.add(player);
		checkUpdate(player);
	}

	@Override
	public void stopWatching(Player player) {
		localModeWatchers.remove(player);
	}

	@Override
	public IHUDModuleRenderer getHUDRenderer() {
		return HUD;
	}

	@Override
	public void handleInvContent(Collection<ItemIdentifierStack> list) {
		displayList.clear();
		displayList.addAll(list);
	}

	@Override
	public boolean hasGenericInterests() {
		return false;
	}

	@Override
	public void collectSpecificInterests(Collection<ItemIdentifier> itemIdentifiers) {
		//when filter is empty or in exclude mode, this is interested in attached inventory already
		if (!isExclusionFilter.getValue() && !filterInventory.isEmpty()) {
			// when items included this is only interested in items in the filter
			itemIdentifiers.addAll(filterInventory.getItemsAndCount().keySet());
		}
		// A request only reaches a crafter that is interested in the item.
		itemIdentifiers.addAll(craftableItems());
	}

	@Override
	public boolean interestedInAttachedInventory() {
		// when items included this is only interested in items in the filter
		return isExclusionFilter.getValue() || filterInventory.isEmpty();
		// when items not included, we can only serve those items in the filter.
	}

	@Override
	public boolean interestedInUndamagedID() {
		return false;
	}

	@Override
	public boolean receivePassive() {
		return false;
	}

	@Override
	public ModuleCoordinatesGuiProvider getPipeGuiProvider() {
		return NewGuiHandler.getGui(ProviderModuleGuiProvider.class).setExtractorMode(providerMode.getValue().ordinal())
				.setExclude(isExclusionFilter.getValue());
	}

	@Override
	public ModuleInHandGuiProvider getInHandGuiProvider() {
		return NewGuiHandler.getGui(ProviderModuleInHand.class);
	}

	private IInventoryUtil getInventoryUtilWithMode(NeighborTileEntity<BlockEntity> neighbor) {
		return SimpleServiceLocator.inventoryUtilFactory
				.getHidingInventoryUtil(neighbor.getTileEntity(), neighbor.getOurDirection(), providerMode.getValue());
	}

	/**
	 * Crafting by the system behind the inventory. It brings its own ingredients, so the network is
	 * asked for none, but it says how many it can make and what it lacks for the rest.
	 */
	private static final class ExternalCraftingTemplate extends ItemCraftingTemplate {

		private final IExternalCrafter crafter;
		/**
		 * Calculations already made for this request, by amount: the request tree asks the same
		 * question more than once while it balances crafters.
		 */
		private final Map<Integer, IExternalCrafter.Calculation> calculations = new TreeMap<>();
		private Map<ItemIdentifier, Integer> lastMissing = Map.of();

		private ExternalCraftingTemplate(ItemIdentifier item, IExternalCrafter crafter, ModuleProvider provider) {
			super(new ItemIdentifierStack(item, 1), provider, 0);
			this.crafter = crafter;
		}

		@Override
		public int getMaxCraftingSets(int wanted) {
			IExternalCrafter.Calculation calculation = calculations.computeIfAbsent(wanted,
					amount -> crafter.calculate(result.getItem(), amount));
			if (calculation.craftable() < wanted) {
				lastMissing = calculation.missing();
			}
			return calculation.craftable();
		}

		@Override
		public List<IResource> getMissingFor(int sets) {
			// What the system said it lacks for the amount it was last short of, as a terminal says.
			return lastMissing.entrySet().stream()
					.map(entry -> (IResource) new ItemResource(new ItemIdentifierStack(entry.getKey(), entry.getValue()),
							null))
					.collect(Collectors.toList());
		}
	}
}
