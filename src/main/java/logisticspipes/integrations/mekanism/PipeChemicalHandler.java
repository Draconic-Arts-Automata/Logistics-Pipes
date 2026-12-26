package logisticspipes.integrations.mekanism;

import net.minecraft.core.Direction;

import mekanism.api.Action;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalHandler;

import logisticspipes.transport.PipeFluidTransportLogistics;
import logisticspipes.transport.PipeTank;
import logisticspipes.utils.FluidIdentifierStack;

/**
 * One side of a fluid pipe as Mekanism's machines and tubes see it, so that they can push chemicals
 * into a pipe that takes them.
 */
class PipeChemicalHandler implements IChemicalHandler {

    private final PipeFluidTransportLogistics transport;
    private final Direction side;

    PipeChemicalHandler(PipeFluidTransportLogistics transport, Direction side) {
        this.transport = transport;
        this.side = side;
    }

    private PipeTank tank() {
        return transport.getSideTanks(side).get(1);
    }

    @Override
    public int getChemicalTanks() {
        return 1;
    }

    @Override
    public ChemicalStack getChemicalInTank(int tank) {
        FluidIdentifierStack content = tank().getContent();
        return content == null ? ChemicalStack.EMPTY : MekanismChemicals.toStack(content);
    }

    @Override
    public void setChemicalInTank(int tank, ChemicalStack stack) {
        tank().empty();
        FluidIdentifierStack content = MekanismChemicals.fromStack(stack);
        if (content != null) {
            tank().fill(content, true);
        }
    }

    @Override
    public long getChemicalTankCapacity(int tank) {
        return tank().getCapacity();
    }

    @Override
    public boolean isValid(int tank, ChemicalStack stack) {
        return true;
    }

    @Override
    public ChemicalStack insertChemical(int tank, ChemicalStack stack, Action action) {
        FluidIdentifierStack offered = MekanismChemicals.fromStack(stack);
        if (offered == null) {
            return stack;
        }
        return stack.copyWithAmount(stack.getAmount() - transport.fill(side, offered, action.execute()));
    }

    @Override
    public ChemicalStack extractChemical(int tank, long amount, Action action) {
        FluidIdentifierStack drained = tank().drain((int) Math.min(Integer.MAX_VALUE, amount), action.execute());
        return drained == null ? ChemicalStack.EMPTY : MekanismChemicals.toStack(drained);
    }
}
