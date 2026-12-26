package logisticspipes.routing.order;

import logisticspipes.interfaces.routing.IRequireReliableFluidTransport;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import logisticspipes.interfaces.IChangeListener;
import logisticspipes.interfaces.ILPPositionProvider;
import logisticspipes.interfaces.routing.IAdditionalTargetInformation;
import logisticspipes.interfaces.routing.IRequestFluid;
import logisticspipes.pipes.basic.CoreRoutedPipe;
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

	private static class IC implements LogisticsOrderLinkedList.IIdentityProvider<LogisticsFluidOrder, FluidIdentifier> {

		@Override
		public FluidIdentifier getIdentity(LogisticsFluidOrder o) {
			return o.getFluid();
		}

		@Override
		public boolean isExtra(LogisticsFluidOrder o) {
			return false;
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

	/**
	 * Turns the orders read back from the saved world into live ones, as the pipes they go to load.
	 * Called on the server every tick.
	 */
	public boolean hasOrdersToSave() {
		return !orders.isEmpty() || !savedOrders.pending().isEmpty();
	}

	public void restoreSavedOrders() {
		savedOrders.restore(this::restore, SavedFluidOrder::target, pos);
	}

	private boolean restore(SavedFluidOrder saved) {
		CoreRoutedPipe pipe = saved.target().findPipe();
		if (!(pipe instanceof IRequestFluid destination)) {
			return false;
		}
		orders.addLast(new LogisticsFluidOrder(saved.fluid(), saved.amount(), destination, saved.type(),
				saved.target().information()));
		listen();
		if (destination instanceof IRequireReliableFluidTransport requester) {
			requester.liquidExpected(saved.fluid(), saved.amount());
		}
		return true;
	}

	/**
	 * An order as saved with the world.
	 */
	private record SavedFluidOrder(FluidIdentifier fluid, int amount, ResourceType type,
			SavedOrders.Target target) {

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
				SavedOrders.Target.CODEC.fieldOf("target").forGetter(SavedFluidOrder::target)
		).apply(instance, SavedFluidOrder::new));

		/**
		 * The order as it can be saved, or null when it is done or going nowhere.
		 */
		@Nullable
		static SavedFluidOrder of(LogisticsFluidOrder order) {
			if (order.isFinished() || order.getAmount() <= 0) {
				return null;
			}
			SavedOrders.Target target = SavedOrders.Target.of(order.getRouter(), order.getInformation());
			if (target == null || target.router().isEmpty()) {
				return null;
			}
			return new SavedFluidOrder(order.getFluid(), order.getAmount(), order.getType(), target);
		}
	}
}
