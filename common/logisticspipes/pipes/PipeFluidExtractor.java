package logisticspipes.pipes;

import java.util.Arrays;

import logisticspipes.interfaces.ITankUtil;
import logisticspipes.textures.Textures;
import logisticspipes.textures.Textures.TextureType;
import logisticspipes.transport.PipeFluidTransportLogistics;
import logisticspipes.transport.PipeTank;
import logisticspipes.utils.FluidIdentifierStack;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Item;

public class PipeFluidExtractor extends PipeFluidInsertion {

	private static final int SIDES = Direction.values().length;

	// One for the fluids of each side, and then one for the chemicals of each side.
	private int[] liquidToExtract = new int[SIDES * 2];

	private static final int flowRate = 500;
	private static final int energyPerFlow = 5;

	public PipeFluidExtractor(Item item) {
		super(item);
	}

	@Override
	public void enabledUpdateEntity() {
		super.enabledUpdateEntity();
		if (!isNthTick(10)) {
			return;
		}
		PipeFluidUtil.INSTANCE.getAdjacentTanks(this, false)
				.forEach(tankData -> tankData.getValue2().parts()
						.forEach(part -> extractFrom(part, tankData.getValue1().getDirection())));
	}

	private void extractFrom(ITankUtil container, Direction side) {
		PipeFluidTransportLogistics tanks = (PipeFluidTransportLogistics) transport;
		int kind = container.containsFluidTanks() ? 0 : 1;
		PipeTank inside = tanks.getSideTanks(side).get(kind);
		int allowance = kind * SIDES + side.ordinal();
		FluidIdentifierStack contained = inside.getContent();
		int wanted = Math.min(PipeFluidExtractor.flowRate, inside.getCapacity() - (contained == null ? 0 : contained.getAmount()));
		if (liquidToExtract[allowance] < wanted) {
			if (this.useEnergy(PipeFluidExtractor.energyPerFlow)) {
				liquidToExtract[allowance] += wanted;
			}
		}
		FluidIdentifierStack offered = container.drain(Math.min(liquidToExtract[allowance], PipeFluidExtractor.flowRate), false);
		if (offered == null) {
			return;
		}
		int room = tanks.fill(side, offered, false);
		if (room <= 0) {
			return;
		}
		// By name, and only what really came out goes in.
		FluidIdentifierStack taken = container.drain(offered.getFluid().makeFluidIdentifierStack(room), true);
		if (taken != null) {
			tanks.fill(side, taken, true);
			liquidToExtract[allowance] -= taken.getAmount();
		}
	}

	@Override
	public void writeToNBT(CompoundTag nbttagcompound, HolderLookup.Provider provider) {
		super.writeToNBT(nbttagcompound, provider);
		nbttagcompound.putIntArray("liquidToExtract", liquidToExtract);
	}

	@Override
	public void readFromNBT(CompoundTag nbttagcompound, HolderLookup.Provider provider) {
		super.readFromNBT(nbttagcompound, provider);
		liquidToExtract = Arrays.copyOf(nbttagcompound.getIntArray("liquidToExtract"), SIDES * 2);
	}

	@Override
	public TextureType getCenterTexture() {
		return Textures.LOGISTICSPIPE_LIQUID_EXTRACTOR;
	}
}
