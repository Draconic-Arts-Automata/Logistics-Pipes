package logisticspipes.interfaces;

import java.util.List;
import java.util.stream.Stream;
import javax.annotation.Nullable;

import logisticspipes.inventory.IExternalCrafter;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.FluidIdentifierStack;

public interface ITankUtil {

	boolean containsTanks();

	int fill(FluidIdentifierStack stack, boolean doFill);

	@Nullable FluidIdentifierStack drain(FluidIdentifierStack stack, boolean doDrain);

	@Nullable FluidIdentifierStack drain(int amount, boolean doDrain);

	/** Returns the contents of each non-empty tank slot. */
	Stream<FluidIdentifierStack> tanks();

	/**
	 * Whether there is any point in bringing {@code fluid} here. False for a chemical when the tanks are
	 * for fluids, and the other way round; a chemical must also be let in at this side at the moment.
	 */
	default boolean canHold(FluidIdentifier fluid) {
		return !fluid.isChemical();
	}

	/**
	 * Whether any of the tanks are for fluids and not for chemicals.
	 */
	default boolean containsFluidTanks() {
		return containsTanks();
	}

	/**
	 * The fluid tanks and the chemical tanks of a block that has both, each on its own.
	 */
	default List<ITankUtil> parts() {
		return List.of(this);
	}

	/**
	 * Type only — amount is ignored
	 */
	boolean canDrain(FluidIdentifier fluid);

	int getFreeSpaceInsideTank(FluidIdentifier type);

	/**
	 * What identifies the store behind this tank when several blocks are views of the same one, such as
	 * the ME Interfaces of one AE2 network; null for a tank of its own. See
	 * {@link logisticspipes.inventory.SharedStorage}.
	 */
	default @Nullable Object getSharedStorageKey() {
		return null;
	}

	/**
	 * The autocrafting system behind this tank, or null when there is none. It names a fluid by its container,
	 * see {@link FluidIdentifier#getItemIdentifier()}.
	 */
	default @Nullable IExternalCrafter getExternalCrafter() {
		return null;
	}
}
