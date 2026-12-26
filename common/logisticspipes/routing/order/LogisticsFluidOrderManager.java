package logisticspipes.routing.order;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.annotation.Nullable;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import logisticspipes.interfaces.IChangeListener;
import logisticspipes.interfaces.ILPPositionProvider;
import logisticspipes.interfaces.routing.IAdditionalTargetInformation;
import logisticspipes.interfaces.routing.IRequestFluid;
import logisticspipes.interfaces.routing.IRequireReliableFluidTransport;
import logisticspipes.pipes.basic.CoreRoutedPipe;
import logisticspipes.routing.FluidLogisticsExtraPromise;
import logisticspipes.routing.FluidLogisticsPromise;
import logisticspipes.routing.order.IOrderInfoProvider.ResourceType;
import logisticspipes.utils.FluidIdentifier;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.RegistryOps;
import net.neoforged.neoforge.fluids.FluidStack;

public class LogisticsFluidOrderManager extends LogisticsOrderManager<LogisticsFluidOrder, FluidIdentifier> {

	/**
	 * Where the orders are saved in the pipe's data.
	 */
	public static final String SAVE_KEY = "fluidOrders";

	private final SavedOrders<SavedFluidOrder> savedOrders = new SavedOrders<>();

	/**
	 * Extras used by an order of the request that makes them, before they were noted themselves.
	 */
	private final Map<FluidIdentifier, Integer> takenAhead = new HashMap<>();

	private static class IC implements LogisticsOrderLinkedList.IIdentityProvider<LogisticsFluidOrder, FluidIdentifier> {

		@Override
		public FluidIdentifier getIdentity(LogisticsFluidOrder o) {
			return o.getFluid();
		}

		@Override
		public boolean isExtra(LogisticsFluidOrder o) {
			return o.getType() == ResourceType.EXTRA;
		}
	}

	public LogisticsFluidOrderManager(ILPPositionProvider pos) {
		super(new LogisticsOrderLinkedList<LogisticsFluidOrder, FluidIdentifier>(new IC()), pos);
	}

	public LogisticsFluidOrderManager(IChangeListener listener, ILPPositionProvider pos) {
		super(listener, pos, new LogisticsOrderLinkedList<LogisticsFluidOrder, FluidIdentifier>(new IC()));
	}

	@Override
	public void sendFailed() {
		orders.getFirst().sendFailed();
		super.sendFailed();
	}

	public LogisticsFluidOrder addOrder(FluidLogisticsPromise promise, IRequestFluid destination, ResourceType type, IAdditionalTargetInformation info) {
		if (promise.amount < 0) {
			throw new RuntimeException("The amount can't be less than zero");
		}
		LogisticsFluidOrder order = new LogisticsFluidOrder(promise.liquid, promise.amount, destination, type, info);
		orders.addLast(order);
		listen();
		return order;
	}

	public ExternalFluidOrder addExternalCraftingOrder(FluidLogisticsPromise promise, IRequestFluid destination,
			IAdditionalTargetInformation info, ExternalRequest request) {
		ExternalFluidOrder order = new ExternalFluidOrder(promise.liquid, promise.amount, destination, info, request);
		orders.addLast(order);
		listen();
		return order;
	}

	/**
	 * Notes fluid that is made without anyone having asked for it.
	 */
	public void addExtra(FluidIdentifier fluid, int amount) {
		int taken = Math.min(amount, takenAhead.getOrDefault(fluid, 0));
		if (taken > 0) {
			takenAhead.merge(fluid, -taken, Integer::sum);
			takenAhead.remove(fluid, 0);
			amount -= taken;
		}
		if (amount <= 0) {
			return;
		}
		for (LogisticsFluidOrder order : orders) {
			if (order.getType() == ResourceType.EXTRA && order.getFluid().equals(fluid)) {
				order.raiseAmountBy(amount);
				listen();
				return;
			}
		}
		orders.addLast(new LogisticsFluidOrder(fluid, amount, null, ResourceType.EXTRA, null));
		listen();
	}

	/**
	 * Takes {@code amount} off the extras, for an order that gets it instead.
	 *
	 * @param registered whether they are among the extras already. Within one request, an order can use
	 *                   what another one leaves over before that is noted: it is then taken off once it is.
	 */
	public void removeExtras(FluidIdentifier fluid, int amount, boolean registered) {
		if (!registered) {
			takenAhead.merge(fluid, amount, Integer::sum);
			return;
		}
		List<LogisticsFluidOrder> used = new ArrayList<>();
		for (LogisticsFluidOrder order : orders) {
			if (amount <= 0) {
				break;
			}
			if (order.getType() == ResourceType.EXTRA && order.getFluid().equals(fluid)) {
				int taken = Math.min(amount, order.getAmount());
				order.reduceAmountBy(taken);
				amount -= taken;
				if (order.getAmount() <= 0) {
					used.add(order);
				}
			}
		}
		orders.removeAll(used);
		listen();
	}

	/**
	 * Gives an order what an extra had, or what is still to be crafted.
	 */
	public LogisticsFluidOrder addCraftingOrder(FluidLogisticsPromise promise, IRequestFluid destination,
			IAdditionalTargetInformation info) {
		if (promise instanceof FluidLogisticsExtraPromise extra) {
			removeExtras(extra.liquid, extra.amount, extra.isProvided());
		}
		return addOrder(promise, destination, ResourceType.CRAFTING, info);
	}

	/**
	 * How much of {@code fluid} the orders of {@code type} are for.
	 */
	public int countOrdered(FluidIdentifier fluid, ResourceType type) {
		int amount = 0;
		for (LogisticsFluidOrder order : orders) {
			if (order.getType() == type && order.getFluid().equals(fluid)) {
				amount += order.getAmount();
			}
		}
		return amount;
	}

	public Integer totalFluidsCountInOrders(FluidIdentifier fluid) {
		int itemCount = 0;
		for (LogisticsFluidOrder request : orders) {
			if (!request.getFluid().equals(fluid)) {
				continue;
			}
			itemCount += request.getAmount();
		}
		return itemCount;
	}

	/* Kept across a reload */

	public void writeToNBT(CompoundTag tag, HolderLookup.Provider provider) {
		List<SavedFluidOrder> toSave = new ArrayList<>(savedOrders.pending());
		for (LogisticsFluidOrder order : orders) {
			SavedFluidOrder saved = SavedFluidOrder.of(order);
			if (saved != null) {
				toSave.add(saved);
			}
		}
		if (!toSave.isEmpty()) {
			SavedFluidOrder.CODEC.listOf().encodeStart(RegistryOps.create(NbtOps.INSTANCE, provider), toSave)
					.ifSuccess(saved -> tag.put(SAVE_KEY, saved));
		}
	}

	public void readFromNBT(CompoundTag tag, HolderLookup.Provider provider) {
		List<SavedFluidOrder> saved = List.of();
		if (tag.contains(SAVE_KEY)) {
			saved = SavedFluidOrder.CODEC.listOf().parse(RegistryOps.create(NbtOps.INSTANCE, provider), tag.get(SAVE_KEY))
					.result().orElse(List.of());
		}
		savedOrders.load(saved);
	}

	public boolean hasOrdersToSave() {
		return !orders.isEmpty() || !savedOrders.pending().isEmpty();
	}

	/**
	 * Turns the orders read back from the saved world into live ones, as the pipes they go to load.
	 * Called on the server every tick.
	 */
	public void restoreSavedOrders() {
		savedOrders.restore(this::restore, SavedFluidOrder::target, pos);
	}

	private boolean restore(SavedFluidOrder saved) {
		if (saved.type() == ResourceType.EXTRA) {
			addExtra(saved.fluid(), saved.amount());
			return true;
		}
		CoreRoutedPipe pipe = saved.target().findPipe();
		if (!(pipe instanceof IRequestFluid destination)) {
			return false;
		}
		IAdditionalTargetInformation info = saved.target().information();
		orders.addLast(saved.external()
				? new ExternalFluidOrder(saved.fluid(), saved.amount(), destination, info,
						new ExternalRequest(saved.accepted(), saved.reference().orElse(null)))
				: new LogisticsFluidOrder(saved.fluid(), saved.amount(), destination, saved.type(), info));
		listen();
		if (destination instanceof IRequireReliableFluidTransport requester) {
			requester.liquidExpected(saved.fluid(), saved.amount());
		}
		return true;
	}

	/**
	 * An order as saved with the world.
	 *
	 * @param external  whether the order was handed to an autocrafting system
	 * @param accepted  whether that system had taken it on
	 * @param reference what that system needs to find it again
	 */
	private record SavedFluidOrder(FluidIdentifier fluid, int amount, ResourceType type,
			SavedOrders.Target target, boolean external, boolean accepted, Optional<String> reference) {

		// A saved fluid has an "id", so the two cannot be mistaken for each other.
		private static final Codec<FluidIdentifier> FLUID_CODEC = Codec.either(
				ResourceLocation.CODEC.fieldOf("chemical").codec(), FluidStack.CODEC).xmap(
				saved -> saved.map(FluidIdentifier::getChemical, FluidIdentifier::get),
				fluid -> fluid.chemical != null ? Either.left(fluid.chemical) : Either.right(fluid.makeFluidStack(1)));

		static final Codec<SavedFluidOrder> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				FLUID_CODEC.fieldOf("fluid").forGetter(SavedFluidOrder::fluid),
				Codec.INT.fieldOf("amount").forGetter(SavedFluidOrder::amount),
				Codec.STRING.xmap(ResourceType::valueOf, ResourceType::name)
						.fieldOf("type").forGetter(SavedFluidOrder::type),
				SavedOrders.Target.CODEC.fieldOf("target").forGetter(SavedFluidOrder::target),
				Codec.BOOL.optionalFieldOf("external", false).forGetter(SavedFluidOrder::external),
				Codec.BOOL.optionalFieldOf("accepted", false).forGetter(SavedFluidOrder::accepted),
				Codec.STRING.optionalFieldOf("reference").forGetter(SavedFluidOrder::reference)
		).apply(instance, SavedFluidOrder::new));

		/**
		 * The order as it can be saved, or null when it is done, going nowhere, or turned down.
		 */
		@Nullable
		static SavedFluidOrder of(LogisticsFluidOrder order) {
			if (order.isFinished() || order.getAmount() <= 0) {
				return null;
			}
			SavedOrders.Target target = SavedOrders.Target.of(order.getRouter(), order.getInformation());
			if (target == null || (order.getType() != ResourceType.EXTRA && target.router().isEmpty())) {
				return null;
			}
			if (order instanceof ExternalFluidOrder external) {
				ExternalRequest request = external.getRequest();
				return request.hasFailed() ? null : new SavedFluidOrder(order.getFluid(), order.getAmount(),
						order.getType(), target, true, request.isAccepted(), Optional.ofNullable(request.getReference()));
			}
			return new SavedFluidOrder(order.getFluid(), order.getAmount(), order.getType(), target, false, false,
					Optional.empty());
		}
	}
}
