package logisticspipes.routing.order;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import logisticspipes.interfaces.IChangeListener;
import logisticspipes.interfaces.ILPPositionProvider;
import logisticspipes.interfaces.routing.IAdditionalTargetInformation;
import logisticspipes.interfaces.routing.IRequestItems;
import logisticspipes.inventory.IExternalCrafter;
import logisticspipes.pipes.basic.CoreRoutedPipe;
import logisticspipes.request.resources.DictResource;
import logisticspipes.routing.order.IOrderInfoProvider.ResourceType;
import logisticspipes.utils.item.ItemIdentifier;
import logisticspipes.utils.item.ItemIdentifierStack;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;

public class LogisticsItemOrderManager extends LogisticsOrderManager<LogisticsItemOrder, DictResource.Identifier> {

	/**
	 * Where the orders are saved in the pipe's data.
	 */
	public static final String SAVE_KEY = "itemOrders";

	private final SavedOrders<SavedItemOrder> savedOrders = new SavedOrders<>();

	private static class IC implements LogisticsOrderLinkedList.IIdentityProvider<LogisticsItemOrder, DictResource.Identifier> {

		@Override
		public DictResource.Identifier getIdentity(LogisticsItemOrder o) {
			if (o == null || o.getResource() == null) {
				return null;
			}
			return o.getResource().getIdentifier();
		}

		@Override
		public boolean isExtra(LogisticsItemOrder o) {
			return o instanceof LogisticsItemOrderExtra;
		}
	}

	private static class LogisticsItemOrderExtra extends LogisticsItemOrder {

		public LogisticsItemOrderExtra(DictResource item, IRequestItems destination, ResourceType type, IAdditionalTargetInformation info) {
			super(item, destination, type, info);
		}
	}

	public LogisticsItemOrderManager(ILPPositionProvider pos) {
		super(new LogisticsOrderLinkedList<LogisticsItemOrder, DictResource.Identifier>(new IC()), pos);
	}

	public LogisticsItemOrderManager(IChangeListener listener, ILPPositionProvider pos) {
		super(listener, pos, new LogisticsOrderLinkedList<LogisticsItemOrder, DictResource.Identifier>(new IC()));
	}

	@Override
	public void sendFailed() {
		orders.getFirst().sendFailed();
		super.sendFailed();
	}

	public LogisticsItemOrder addOrder(ItemIdentifierStack stack, IRequestItems requester, ResourceType type, IAdditionalTargetInformation info) {
		LogisticsItemOrder order = new LogisticsItemOrder(new DictResource(stack, null), requester, type, info);
		orders.addLast(order);
		listen();
		return order;
	}

	public LogisticsItemOrder addOrder(DictResource stack, IRequestItems requester, ResourceType type, IAdditionalTargetInformation info) {
		LogisticsItemOrder order = new LogisticsItemOrder(stack, requester, type, info);
		orders.addLast(order);
		listen();
		return order;
	}

	public ExternalCraftingOrder addExternalCraftingOrder(ItemIdentifierStack stack, IRequestItems requester,
			IAdditionalTargetInformation info, int ownerSlot, IExternalCrafter.Job job) {
		ExternalCraftingOrder order =
				new ExternalCraftingOrder(new DictResource(stack, null), requester, info, ownerSlot, new ExternalRequest(job));
		orders.addLast(order);
		listen();
		return order;
	}

	public LogisticsItemOrderExtra addExtra(DictResource stack) {
		LogisticsItemOrderExtra order = new LogisticsItemOrderExtra(stack, null, ResourceType.EXTRA, null);
		orders.addLast(order);
		listen();
		return order;
	}

	public void removeExtras(DictResource resource) {
		int itemsToRemove = resource.getRequestedAmount();
		DictResource.Identifier ident = resource.getIdentifier();
		Iterator<LogisticsItemOrder> iter = orders.iterator();
		List<LogisticsItemOrder> toRemove = new LinkedList<LogisticsItemOrder>();
		while (iter.hasNext()) {
			LogisticsItemOrder order = iter.next();
			if (order.getType() != ResourceType.EXTRA) continue;
			if (order.getResource().getIdentifier().equals(ident)) {
				if (itemsToRemove >= order.getAmount()) {
					itemsToRemove -= order.getAmount();
					toRemove.add(order);
					if (itemsToRemove == 0) {
						orders.removeAll(toRemove);
						return;
					}
				} else {
					order.getResource().getItemStack().setStackSize(order.getAmount() - itemsToRemove);
					break;
				}
			}
		}
		orders.removeAll(toRemove);
	}

	public int totalItemsCountInOrders(ItemIdentifier item) {
		int itemCount = 0;
		for (LogisticsItemOrder request : orders) {
			if (!request.getResource().getItem().equals(item)) {
				continue;
			}
			itemCount += request.getResource().stack.getStackSize();
		}
		return itemCount;
	}

	/* Kept across a reload */

	public boolean hasOrdersToSave() {
		return !orders.isEmpty() || !savedOrders.pending().isEmpty();
	}

	public void writeToNBT(CompoundTag tag, HolderLookup.Provider provider) {
		List<SavedItemOrder> toSave = new ArrayList<>(savedOrders.pending());
		for (LogisticsItemOrder order : orders) {
			SavedItemOrder saved = SavedItemOrder.of(order);
			if (saved != null) {
				toSave.add(saved);
			}
		}
		if (!toSave.isEmpty()) {
			SavedItemOrder.CODEC.listOf().encodeStart(RegistryOps.create(NbtOps.INSTANCE, provider), toSave)
					.ifSuccess(saved -> tag.put(SAVE_KEY, saved));
		}
	}

	public void readFromNBT(CompoundTag tag, HolderLookup.Provider provider) {
		List<SavedItemOrder> saved = List.of();
		if (tag.contains(SAVE_KEY)) {
			saved = SavedItemOrder.CODEC.listOf().parse(RegistryOps.create(NbtOps.INSTANCE, provider), tag.get(SAVE_KEY))
					.result().orElse(List.of());
		}
		savedOrders.load(saved);
	}

	/**
	 * Turns the orders read back from the saved world into live ones, as the pipes they go to load.
	 * Called on the server every tick.
	 */
	public void restoreSavedOrders() {
		savedOrders.restore(this::restore, SavedItemOrder::target, pos);
	}

	private boolean restore(SavedItemOrder saved) {
		IRequestItems destination = null;
		if (saved.type() != ResourceType.EXTRA) {
			CoreRoutedPipe pipe = saved.target().findPipe();
			if (pipe == null) {
				return false;
			}
			destination = pipe;
		}
		DictResource resource = new DictResource(new ItemIdentifierStack(saved.item(), saved.amount()), destination)
				.loadFromBitSet(BitSet.valueOf(new long[] { saved.fuzzyFlags() }));
		IAdditionalTargetInformation info = saved.target().information();
		LogisticsItemOrder order;
		if (destination == null) {
			order = new LogisticsItemOrderExtra(resource, null, ResourceType.EXTRA, null);
		} else if (saved.externalOwner().isPresent()) {
			order = new ExternalCraftingOrder(resource, destination, info, saved.externalOwner().get(),
					new ExternalRequest(saved.accepted(), saved.reference().orElse(null)));
		} else {
			order = new LogisticsItemOrder(resource, destination, saved.type(), info);
		}
		orders.addLast(order);
		listen();
		if (destination instanceof CoreRoutedPipe pipe) {
			pipe.expectAgain(new ItemIdentifierStack(saved.item(), saved.amount()), info);
		}
		return true;
	}

	/**
	 * An order as saved with the world.
	 *
	 * @param externalOwner for an order handed to an autocrafting system, the slot of the provider
	 *                      module it belongs to
	 * @param accepted      whether that system had taken it on
	 * @param reference     what that system needs to find it again
	 */
	private record SavedItemOrder(ItemIdentifier item, int amount, int fuzzyFlags, ResourceType type,
			SavedOrders.Target target, Optional<Integer> externalOwner, boolean accepted,
			Optional<String> reference) {

		static final Codec<SavedItemOrder> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				ItemStack.CODEC.xmap(ItemIdentifier::get, item -> item.makeNormalStack(1))
						.fieldOf("item").forGetter(SavedItemOrder::item),
				Codec.INT.fieldOf("amount").forGetter(SavedItemOrder::amount),
				Codec.INT.optionalFieldOf("fuzzyFlags", 0).forGetter(SavedItemOrder::fuzzyFlags),
				Codec.STRING.xmap(ResourceType::valueOf, ResourceType::name)
						.fieldOf("type").forGetter(SavedItemOrder::type),
				SavedOrders.Target.CODEC.fieldOf("target").forGetter(SavedItemOrder::target),
				Codec.INT.optionalFieldOf("externalOwner").forGetter(SavedItemOrder::externalOwner),
				Codec.BOOL.optionalFieldOf("accepted", false).forGetter(SavedItemOrder::accepted),
				Codec.STRING.optionalFieldOf("reference").forGetter(SavedItemOrder::reference)
		).apply(instance, SavedItemOrder::new));

		/**
		 * The order as it can be saved, or null when it is done, going nowhere, or turned down.
		 */
		@Nullable
		static SavedItemOrder of(LogisticsItemOrder order) {
			if (order.isFinished() || order.getAmount() <= 0) {
				return null;
			}
			SavedOrders.Target target = SavedOrders.Target.of(order.getRouter(), order.getInformation());
			if (target == null || (order.getType() != ResourceType.EXTRA && target.router().isEmpty())) {
				return null;
			}
			Optional<Integer> externalOwner = Optional.empty();
			boolean accepted = false;
			Optional<String> reference = Optional.empty();
			if (order instanceof ExternalCraftingOrder external) {
				ExternalRequest request = external.getRequest();
				if (request.hasFailed()) {
					return null;
				}
				externalOwner = Optional.of(external.getOwnerSlot());
				accepted = request.isAccepted();
				reference = Optional.ofNullable(request.getReference());
			}
			long[] flags = order.getResource().getBitSet().toLongArray();
			return new SavedItemOrder(order.getResource().getItem(), order.getAmount(),
					flags.length == 0 ? 0 : (int) flags[0], order.getType(), target, externalOwner, accepted,
					reference);
		}
	}
}
