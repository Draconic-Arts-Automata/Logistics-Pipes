package logisticspipes.utils;

import java.util.List;
import java.util.stream.Stream;
import javax.annotation.Nullable;

import logisticspipes.interfaces.ITankUtil;

/**
 * The tanks of a block that holds fluids and chemicals, such as an Electrolytic Separator.
 */
public class CombinedTankUtil implements ITankUtil {

	private final ITankUtil fluids;
	private final ITankUtil chemicals;

	public CombinedTankUtil(ITankUtil fluids, ITankUtil chemicals) {
		this.fluids = fluids;
		this.chemicals = chemicals;
	}

	private ITankUtil partFor(FluidIdentifier fluid) {
		return fluid.isChemical() ? chemicals : fluids;
	}

	@Override
	public boolean containsTanks() {
		return fluids.containsTanks() || chemicals.containsTanks();
	}

	@Override
	public boolean containsFluidTanks() {
		return fluids.containsTanks();
	}

	@Override
	public int fill(FluidIdentifierStack stack, boolean doFill) {
		return partFor(stack.getFluid()).fill(stack, doFill);
	}

	@Override
	public @Nullable FluidIdentifierStack drain(FluidIdentifierStack stack, boolean doDrain) {
		return partFor(stack.getFluid()).drain(stack, doDrain);
	}

	@Override
	public @Nullable FluidIdentifierStack drain(int amount, boolean doDrain) {
		FluidIdentifierStack drained = fluids.drain(amount, doDrain);
		return drained != null ? drained : chemicals.drain(amount, doDrain);
	}

	@Override
	public Stream<FluidIdentifierStack> tanks() {
		return Stream.concat(fluids.tanks(), chemicals.tanks());
	}

	@Override
	public boolean canHold(FluidIdentifier fluid) {
		return partFor(fluid).canHold(fluid);
	}

	@Override
	public boolean canDrain(FluidIdentifier fluid) {
		return partFor(fluid).canDrain(fluid);
	}

	@Override
	public int getFreeSpaceInsideTank(FluidIdentifier type) {
		return partFor(type).getFreeSpaceInsideTank(type);
	}

	@Override
	public List<ITankUtil> parts() {
		return List.of(fluids, chemicals);
	}
}
