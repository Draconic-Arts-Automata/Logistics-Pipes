package logisticspipes.integrations.mekanism;

import java.util.Objects;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.annotation.Nullable;

import mekanism.api.Action;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalHandler;

import logisticspipes.interfaces.ITankUtil;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.FluidIdentifierStack;

/**
 * The chemical tanks of a block, as one of its sides shows them.
 */
class ChemicalTankUtil implements ITankUtil {

    private final IChemicalHandler handler;

    ChemicalTankUtil(IChemicalHandler handler) {
        this.handler = handler;
    }

    @Override
    public boolean containsTanks() {
        return handler.getChemicalTanks() > 0;
    }

    @Override
    public boolean containsFluidTanks() {
        return false;
    }

    @Override
    public int fill(FluidIdentifierStack stack, boolean doFill) {
        ChemicalStack chemical = MekanismChemicals.toStack(stack);
        if (chemical.isEmpty()) {
            return 0;
        }
        long remainder = handler.insertChemical(chemical, Action.get(doFill)).getAmount();
        return (int) (stack.getAmount() - remainder);
    }

    @Override
    public @Nullable FluidIdentifierStack drain(FluidIdentifierStack stack, boolean doDrain) {
        ChemicalStack chemical = MekanismChemicals.toStack(stack);
        return chemical.isEmpty() ? null
            : MekanismChemicals.fromStack(handler.extractChemical(chemical, Action.get(doDrain)));
    }

    @Override
    public @Nullable FluidIdentifierStack drain(int amount, boolean doDrain) {
        return amount <= 0 ? null
            : MekanismChemicals.fromStack(handler.extractChemical(amount, Action.get(doDrain)));
    }

    @Override
    public Stream<FluidIdentifierStack> tanks() {
        return IntStream.range(0, handler.getChemicalTanks())
            .mapToObj(tank -> MekanismChemicals.fromStack(handler.getChemicalInTank(tank)))
            .filter(Objects::nonNull);
    }

    @Override
    public boolean canHold(FluidIdentifier fluid) {
        return fill(fluid.makeFluidIdentifierStack(1), false) > 0;
    }

    @Override
    public boolean canDrain(FluidIdentifier fluid) {
        return drain(fluid.makeFluidIdentifierStack(1), false) != null;
    }

    /**
     * The room in the tanks, and not only what goes in at once, which Mekanism limits for its smaller
     * tanks. Nothing at a side that lets nothing in, and only tanks that take this chemical count.
     */
    @Override
    public int getFreeSpaceInsideTank(FluidIdentifier type) {
        if (!canHold(type)) {
            return 0;
        }
        ChemicalStack chemical = MekanismChemicals.toStack(type.makeFluidIdentifierStack(1));
        long free = 0;
        for (int tank = 0; tank < handler.getChemicalTanks(); tank++) {
            ChemicalStack content = handler.getChemicalInTank(tank);
            if (handler.isValid(tank, chemical)
                && (content.isEmpty() || ChemicalStack.isSameChemical(content, chemical))) {
                free += Math.min(Integer.MAX_VALUE, handler.getChemicalTankCapacity(tank) - content.getAmount());
            }
        }
        return (int) Math.min(Integer.MAX_VALUE, free);
    }
}
