package logisticspipes.utils;

import java.util.stream.Stream;
import javax.annotation.Nullable;

import logisticspipes.interfaces.ITankUtil;

/**
 * An {@link ITankUtil} over a storage network, which holds fluids without any notion of a tank.
 *
 * <p>Deliberately not built on {@link TankUtil}: that one works through {@code IFluidHandler}'s
 * slot API, and expressing a network as fake tanks makes {@code getFreeSpaceInsideTank} guess --
 * {@code getTankCapacity(int)} takes no fluid, so a synthetic empty tank cannot say how much room
 * there is for a <i>particular</i> fluid. Implementing the interface directly lets every question be
 * answered by asking the network about the fluid actually being asked about.</p>
 *
 * <p>Amounts are millibuckets throughout, matching NeoForge. Both networks agree: AE2 defines
 * {@code AEFluidKey.AMOUNT_BUCKET = 1000} and Refined Storage stores fluids in the same unit its
 * {@code IFluidHandler} integration uses.</p>
 */
public abstract class NetworkTankUtil implements ITankUtil {

    /**
     * Probe size for "how much of this fluid would you take?". Nothing is committed, so asking for
     * the maximum is free and avoids a second round trip to narrow the answer down.
     */
    private static final int UNLIMITED = Integer.MAX_VALUE;

    /**
     * Everything currently stored, amounts already clamped into int range.
     */
    protected abstract Stream<FluidIdentifierStack> stored();

    /**
     * @return how much of {@code amount} the network accepted, or would accept when simulating; 0 for a
     *         chemical when the network does not hold those.
     */
    protected abstract int insert(FluidIdentifier fluid, int amount, boolean simulate);

    /**
     * @return how much of {@code amount} the network gave up, or would give up when simulating.
     */
    protected abstract int extract(FluidIdentifier fluid, int amount, boolean simulate);

    /**
     * @return how much of that fluid the network holds.
     */
    protected abstract long storedAmount(FluidIdentifier fluid);

    /**
     * Always true. A network that could not be talked to never gets this far -- the handler returns
     * no util at all in that case -- and reporting false here would make pipes refuse to connect:
     * {@code FluidRoutedPipe#canPipeConnect} gates on exactly this.
     */
    @Override
    public boolean containsTanks() {
        return true;
    }

    @Override
    public int fill(FluidIdentifierStack stack, boolean doFill) {
        return stack.getAmount() <= 0 ? 0 : insert(stack.getFluid(), stack.getAmount(), !doFill);
    }

    @Override
    public @Nullable FluidIdentifierStack drain(FluidIdentifierStack stack, boolean doDrain) {
        int drained = stack.getAmount() <= 0 ? 0 : extract(stack.getFluid(), stack.getAmount(), !doDrain);
        return drained <= 0 ? null : stack.getFluid().makeFluidIdentifierStack(drained);
    }

    /**
     * Drains any fluid, up to {@code amount}. A network has no "first tank", so the first fluid it
     * reports is used -- which is arbitrary but matches what draining an unspecified tank means.
     */
    @Override
    public @Nullable FluidIdentifierStack drain(int amount, boolean doDrain) {
        FluidIdentifierStack first = stored().findFirst().orElse(null);
        return first == null ? null : drain(first.getFluid().makeFluidIdentifierStack(amount), doDrain);
    }

    @Override
    public Stream<FluidIdentifierStack> tanks() {
        return stored();
    }

    @Override
    public boolean canHold(FluidIdentifier fluid) {
        return !fluid.isChemical() || insert(fluid, 1, true) > 0;
    }

    @Override
    public boolean canDrain(FluidIdentifier fluid) {
        return storedAmount(fluid) > 0;
    }

    @Override
    public int getFreeSpaceInsideTank(FluidIdentifier type) {
        return insert(type, NetworkTankUtil.UNLIMITED, true);
    }
}
