package logisticspipes.pipes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import logisticspipes.logisticspipes.IRoutedItem;
import logisticspipes.logisticspipes.IRoutedItem.TransportMode;
import logisticspipes.pipes.basic.fluid.FluidRoutedPipe;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.textures.Textures;
import logisticspipes.textures.Textures.TextureType;
import logisticspipes.transport.PipeFluidTransportLogistics;
import logisticspipes.transport.PipeTank;
import logisticspipes.utils.FluidIdentifierStack;
import logisticspipes.utils.FluidSinkReply;
import logisticspipes.utils.item.ItemIdentifierStack;
import logisticspipes.utils.tuples.Pair;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Item;

public class PipeFluidInsertion extends FluidRoutedPipe {

	private static final int TANKS = Direction.values().length * 2;

	private final List<Pair<Integer, Integer>> localJamList = new ArrayList<>();
	// One for the fluid tank of each side, and then one for the chemical tank of each side.
	private int[] nextSendMax = new int[TANKS];
	private int[] nextSendMin = new int[TANKS];

	public PipeFluidInsertion(Item item) {
		super(item);
	}

	@Override
	public void enabledUpdateEntity() {
		super.enabledUpdateEntity();
		List<Integer> tempJamList = new ArrayList<>();
		if (!localJamList.isEmpty()) {
			List<Pair<Integer, Integer>> toRemove = new ArrayList<>();
			for (Pair<Integer, Integer> part : localJamList) {
				part.setValue2(part.getValue2() - 1);
				if (part.getValue2() <= 0) {
					toRemove.add(part);
				} else {
					tempJamList.add(part.getValue1());
				}
			}
			if (!toRemove.isEmpty()) {
				localJamList.removeAll(toRemove);
			}
		}
		PipeFluidTransportLogistics transport = (PipeFluidTransportLogistics) this.transport;
		for (Direction dir : Direction.values()) {
			List<PipeTank> tanks = transport.getSideTanks(dir);
			for (int kind = 0; kind < tanks.size(); kind++) {
				sendFrom(tanks.get(kind), dir, kind * Direction.values().length + dir.ordinal(), tempJamList);
			}
		}
	}

	private void sendFrom(PipeTank tank, Direction dir, int timer, List<Integer> jamList) {
		FluidIdentifierStack stack = tank.getContent();
		if (stack == null) {
			return;
		}
		if (nextSendMax[timer] > 0 && stack.getAmount() < tank.getCapacity()) {
			nextSendMax[timer]--;
			return;
		}
		if (nextSendMin[timer] > 0) {
			nextSendMin[timer]--;
			return;
		}

		Pair<Integer, FluidSinkReply> result = SimpleServiceLocator.logisticsFluidManager.getBestReply(stack, getRouter(), jamList);
		if (result == null || result.getValue2().sinkAmount <= 0
				|| !useEnergy((int) (0.01 * result.getValue2().getSinkAmountInt()))) {
			nextSendMax[timer] = 100;
			nextSendMin[timer] = 10;
			return;
		}

		FluidIdentifierStack toSend = tank.drain(result.getValue2().getSinkAmountInt(), true);
		if (toSend == null) {
			return;
		}
		ItemIdentifierStack liquidContainer = SimpleServiceLocator.logisticsFluidManager.getFluidContainer(toSend, getWorld().registryAccess());
		IRoutedItem routed = SimpleServiceLocator.routedItemHelper.createNewTravelItem(liquidContainer);
		routed.setDestination(result.getValue1());
		routed.setTransportMode(TransportMode.Passive);
		this.queueRoutedItem(routed, dir);
		nextSendMax[timer] = 100;
		nextSendMin[timer] = 5;
	}

	@Override
	public void writeToNBT(CompoundTag tag, HolderLookup.Provider provider) {
		super.writeToNBT(tag, provider);
		tag.putIntArray("nextSendMax", nextSendMax);
		tag.putIntArray("nextSendMin", nextSendMin);
	}

	@Override
	public void readFromNBT(CompoundTag tag, HolderLookup.Provider provider) {
		super.readFromNBT(tag, provider);
		nextSendMax = Arrays.copyOf(tag.getIntArray("nextSendMax"), TANKS);
		nextSendMin = Arrays.copyOf(tag.getIntArray("nextSendMin"), TANKS);
	}

	@Override
	public TextureType getCenterTexture() {
		return Textures.LOGISTICSPIPE_LIQUID_INSERTION;
	}

	@Override
	public boolean canInsertToTanks() {
		return false;
	}

	@Override
	public boolean canInsertFromSideToTanks() {
		return false;
	}

	@Override
	public boolean canReceiveFluid() {
		return true;
	}
}
