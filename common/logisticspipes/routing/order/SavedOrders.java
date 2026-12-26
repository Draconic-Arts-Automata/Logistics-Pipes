package logisticspipes.routing.order;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.annotation.Nullable;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import logisticspipes.LogisticsPipes;
import logisticspipes.interfaces.ILPPositionProvider;
import logisticspipes.interfaces.routing.IAdditionalTargetInformation;
import logisticspipes.modules.ModuleCrafter.CraftingChassisInformation;
import logisticspipes.pipes.PipeLogisticsChassis.ChassiTargetInformation;
import logisticspipes.pipes.basic.CoreRoutedPipe;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.routing.IRouter;
import net.minecraft.SharedConstants;
import net.minecraft.core.UUIDUtil;

/**
 * Orders read back from a saved world, waiting for the pipes they go to.
 *
 * <p>A pipe can load before the pipes its orders go to, or those may be gone for good, so each
 * order is turned back into a live one only once its destination is loaded. An order for a pipe that
 * has not been seen since the server started goes on waiting, as its chunk can load at any time. One
 * for a pipe that was there and is gone is given up after a minute.</p>
 *
 * @param <S> the saved form of an order
 */
final class SavedOrders<S> {

	private static final int PATIENCE_TICKS = SharedConstants.TICKS_PER_MINUTE;

	private final List<S> pending = new ArrayList<>();
	private int ticksLeft = 0;

	void load(List<S> saved) {
		pending.clear();
		pending.addAll(saved);
		ticksLeft = PATIENCE_TICKS;
	}

	/**
	 * The orders still waiting, which are saved again along with the live ones.
	 */
	List<S> pending() {
		return pending;
	}

	/**
	 * Tries every waiting order again; {@code restore} turns one into a live order and says whether
	 * it could.
	 */
	void restore(Predicate<S> restore, Function<S, Target> target, ILPPositionProvider pos) {
		if (pending.isEmpty()) {
			return;
		}
		pending.removeIf(restore);
		if (pending.stream().noneMatch(order -> target.apply(order).isGone())) {
			ticksLeft = PATIENCE_TICKS;
		} else if (--ticksLeft <= 0) {
			pending.removeIf(order -> target.apply(order).isGone());
			LogisticsPipes.LOG.info("Dropped the orders of the pipe at {} for pipes that are gone",
					pos.getLPPosition());
		}
	}

	/**
	 * Where a saved order goes: the router of the pipe, and the chassis slots the additional target
	 * information named.
	 *
	 * @param router       the destination's router; empty for an order that goes nowhere, such as
	 *                     an extra
	 * @param moduleSlot   the chassis slot of the module the order goes to
	 * @param craftingSlot the crafting slot of that module the ingredient is for
	 */
	record Target(Optional<UUID> router, Optional<Integer> moduleSlot, Optional<Integer> craftingSlot) {

		static final Codec<Target> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				UUIDUtil.CODEC.optionalFieldOf("router").forGetter(Target::router),
				Codec.INT.optionalFieldOf("moduleSlot").forGetter(Target::moduleSlot),
				Codec.INT.optionalFieldOf("craftingSlot").forGetter(Target::craftingSlot)
		).apply(instance, Target::new));

		/**
		 * The target as it can be saved, or null when the information is of a kind that cannot.
		 */
		@Nullable
		static Target of(@Nullable IRouter router, @Nullable IAdditionalTargetInformation info) {
			Optional<UUID> routerId = router == null ? Optional.empty() : Optional.of(router.getId());
			if (info == null) {
				return new Target(routerId, Optional.empty(), Optional.empty());
			}
			if (info instanceof CraftingChassisInformation crafting) {
				return new Target(routerId, Optional.of(crafting.getModuleSlot()),
						Optional.of(crafting.getCraftingSlot()));
			}
			if (info instanceof ChassiTargetInformation chassis) {
				return new Target(routerId, Optional.of(chassis.getModuleSlot()), Optional.empty());
			}
			return null;
		}

		/**
		 * The pipe the order goes to, or null while it is not loaded.
		 */
		@Nullable
		CoreRoutedPipe findPipe() {
			if (router.isEmpty()) {
				return null;
			}
			IRouter found = SimpleServiceLocator.routerManager.getRouter(
					SimpleServiceLocator.routerManager.getIDforUUID(router.get()));
			return found == null ? null : found.getPipe();
		}

		/**
		 * Whether the pipe was there since the server started, and is not any more.
		 */
		boolean isGone() {
			return router.isEmpty() || (SimpleServiceLocator.routerManager.hasSeen(router.get())
					&& SimpleServiceLocator.routerManager.getRouter(
					SimpleServiceLocator.routerManager.getIDforUUID(router.get())) == null);
		}

		@Nullable
		IAdditionalTargetInformation information() {
			if (moduleSlot.isEmpty()) {
				return null;
			}
			return craftingSlot.isPresent()
					? new CraftingChassisInformation(craftingSlot.get(), moduleSlot.get())
					: new ChassiTargetInformation(moduleSlot.get());
		}
	}
}
