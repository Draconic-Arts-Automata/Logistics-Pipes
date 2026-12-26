package logisticspipes.transport;

import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.FluidIdentifierStack;
import java.util.ArrayList;
import java.util.List;
import logisticspipes.network.PacketHandler;
import logisticspipes.network.abstractpackets.ModernPacket;
import logisticspipes.network.packets.pipe.PipeFluidUpdate;
import logisticspipes.pipes.basic.fluid.FluidRoutedPipe;
import logisticspipes.proxy.MainProxy;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.utils.SafeTimeTracker;
import logisticspipes.utils.item.ItemIdentifierStack;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

public class PipeFluidTransportLogistics extends PipeTransportLogistics {

	public FluidTank[] sideTanks = new FluidTank[Direction.values().length];
	public FluidTank internalTank = new FluidTank(getInnerCapacity());

	private final PipeTank.OfChemical[] chemicalSideTanks = new PipeTank.OfChemical[Direction.values().length];
	private final PipeTank.OfChemical chemicalInnerTank = new PipeTank.OfChemical(getInnerCapacity());
	private final List<List<PipeTank>> pipeSideTanks = new ArrayList<>(Direction.values().length);
	private final List<PipeTank> pipeInnerTanks = List.of(new PipeTank.OfFluid(internalTank), chemicalInnerTank);

	public FluidStack[] renderCache = new FluidStack[7];

	public PipeFluidTransportLogistics() {
		super(true);
		for (Direction dir : Direction.values()) {
			sideTanks[dir.ordinal()] = new FluidTank(getSideCapacity());
			chemicalSideTanks[dir.ordinal()] = new PipeTank.OfChemical(getSideCapacity());
			pipeSideTanks.add(List.of(new PipeTank.OfFluid(sideTanks[dir.ordinal()]), chemicalSideTanks[dir.ordinal()]));
		}
	}

	/**
	 * The tanks at one side of the pipe: the one for a fluid, and the one for a chemical.
	 */
	public List<PipeTank> getSideTanks(Direction side) {
		return pipeSideTanks.get(side.ordinal());
	}

	/**
	 * The tanks in the middle of the pipe: the one for a fluid, and the one for a chemical.
	 */
	public List<PipeTank> getInnerTanks() {
		return pipeInnerTanks;
	}

	public PipeTank getSideTank(Direction side, FluidIdentifier fluid) {
		return getSideTanks(side).get(fluid.isChemical() ? 1 : 0);
	}

	public PipeTank getInnerTank(FluidIdentifier fluid) {
		return pipeInnerTanks.get(fluid.isChemical() ? 1 : 0);
	}

	/**
	 * Puts something in from the outside, at one side.
	 *
	 * @return how much went in
	 */
	public int fill(Direction from, FluidIdentifierStack stack, boolean doFill) {
		return getFluidPipe().canReceiveFluid() ? getSideTank(from, stack.getFluid()).fill(stack, doFill) : 0;
	}

	public IFluidHandler getIFluidHandler(Direction face) {
		return new FluidHandler(face);
	}

	private FluidRoutedPipe getFluidPipe() {
		return (FluidRoutedPipe) getPipe();
	}

	/** Returns the current fluid in the side tank for the given direction, or the internal tank if null. */
	public FluidStack getFluidInSideTank(Direction from) {
		if (from == null) return internalTank.getFluid();
		return sideTanks[from.ordinal()].getFluid();
	}

	public int fill(Direction from, FluidStack resource, boolean doFill) {
		if (from.ordinal() < Direction.values().length && getFluidPipe().canReceiveFluid()) {
			return sideTanks[from.ordinal()].fill(resource,
					doFill ? IFluidHandler.FluidAction.EXECUTE : IFluidHandler.FluidAction.SIMULATE);
		} else {
			return 0;
		}
	}

	public FluidStack drain(Direction from, int maxDrain, boolean doDrain) {
		if (from.ordinal() < Direction.values().length) {
			return sideTanks[from.ordinal()].drain(maxDrain,
					doDrain ? IFluidHandler.FluidAction.EXECUTE : IFluidHandler.FluidAction.SIMULATE);
		} else {
			return null;
		}
	}

	public FluidStack drain(Direction from, FluidStack resource, boolean doDrain) {
		if (sideTanks[from.ordinal()].getFluid() == null || !(FluidStack.isSameFluidSameComponents(sideTanks[from.ordinal()].getFluid(), resource))) {
			return new FluidStack(resource.getFluid(), 0);
		}
		return drain(from, resource.getAmount(), doDrain);
	}

	public class FluidHandler implements IFluidHandler {

		private final Direction from;

		FluidHandler(Direction from) {
			this.from = from;
		}

		@Override
		public int getTanks() {
			return 1;
		}

		@Override
		public FluidStack getFluidInTank(int tank) {
			if (from.ordinal() < Direction.values().length) {
				return sideTanks[from.ordinal()].getFluid();
			}
			return FluidStack.EMPTY;
		}

		@Override
		public int getTankCapacity(int tank) {
			if (from.ordinal() < Direction.values().length) {
				return sideTanks[from.ordinal()].getCapacity();
			}
			return 0;
		}

		@Override
		public boolean isFluidValid(int tank, FluidStack stack) {
			return true;
		}

		@Override
		public int fill(FluidStack resource, FluidAction action) {
			if (from.ordinal() < Direction.values().length && getFluidPipe().canReceiveFluid()) {
				return sideTanks[from.ordinal()].fill(resource, action);
			} else {
				return 0;
			}
		}

		@Override
		public FluidStack drain(int maxDrain, FluidAction action) {
			if (from.ordinal() < Direction.values().length) {
				return sideTanks[from.ordinal()].drain(maxDrain, action);
			} else {
				return FluidStack.EMPTY;
			}
		}

		@Override
		public FluidStack drain(FluidStack resource, FluidAction action) {
			if (sideTanks[from.ordinal()].getFluid() == null || !(FluidStack.isSameFluidSameComponents(sideTanks[from.ordinal()].getFluid(), resource))) {
				return new FluidStack(resource.getFluid(), 0);
			}
			return drain(resource.getAmount(), action);
		}
	}

	@Override
	public void readFromNBT(CompoundTag nbttagcompound, HolderLookup.Provider provider) {
		super.readFromNBT(nbttagcompound, provider);

		for (Direction direction : Direction.values()) {
			if (nbttagcompound.contains("tank[" + direction.ordinal() + "]")) {
				sideTanks[direction.ordinal()].readFromNBT(provider, nbttagcompound.getCompound("tank[" + direction.ordinal() + "]"));
			}
			chemicalSideTanks[direction.ordinal()].readFromNBT(nbttagcompound.getCompound("chemicalTank[" + direction.ordinal() + "]"));
		}
		chemicalInnerTank.readFromNBT(nbttagcompound.getCompound("chemicalTank[middle]"));
		if (nbttagcompound.contains("tank[middle]")) {
			internalTank.readFromNBT(provider, nbttagcompound.getCompound("tank[middle]"));
		}
	}

	@Override
	public void writeToNBT(CompoundTag nbttagcompound, HolderLookup.Provider provider) {
		super.writeToNBT(nbttagcompound, provider);

		for (Direction direction : Direction.values()) {
			CompoundTag subTag = new CompoundTag();
			sideTanks[direction.ordinal()].writeToNBT(provider, subTag);
			nbttagcompound.put("tank[" + direction.ordinal() + "]", subTag);
			chemicalSideTanks[direction.ordinal()].writeToNBT(nbttagcompound, "chemicalTank[" + direction.ordinal() + "]");
		}
		chemicalInnerTank.writeToNBT(nbttagcompound, "chemicalTank[middle]");
		CompoundTag subTag = new CompoundTag();
		internalTank.writeToNBT(provider, subTag);
		nbttagcompound.put("tank[middle]", subTag);
	}

	@Override
	protected boolean hasContent() {
		if (!internalTank.isEmpty() || !chemicalInnerTank.isEmpty()) {
			return true;
		}
		for (int side = 0; side < sideTanks.length; side++) {
			if (!sideTanks[side].isEmpty() || !chemicalSideTanks[side].isEmpty()) {
				return true;
			}
		}
		return super.hasContent();
	}

	@Override
	protected List<FluidIdentifierStack> takeFluidsInside() {
		List<FluidIdentifierStack> fluids = super.takeFluidsInside();
		List<PipeTank> tanks = new ArrayList<>(pipeInnerTanks);
		pipeSideTanks.forEach(tanks::addAll);
		for (PipeTank tank : tanks) {
			FluidIdentifierStack content = tank.empty();
			if (content != null) {
				fluids.add(content);
			}
		}
		return fluids;
	}

	public int getInnerCapacity() {
		return 10000;
	}

	public int getSideCapacity() {
		return 5000;
	}

	@Override
	public void onNeighborBlockChange() {
		super.onNeighborBlockChange();

		for (Direction direction : Direction.values()) {
			if (!MainProxy.checkPipesConnections(container, container.getTile(PipeFluidTransportLogistics.orientations[direction.ordinal()]), PipeFluidTransportLogistics.orientations[direction.ordinal()])) {
				if (MainProxy.isServer(getWorld())) {
					for (PipeTank tank : getSideTanks(direction)) {
						FluidIdentifierStack stack = tank.empty();
						if (stack != null) {
							stack.lowerAmount(getInnerTank(stack.getFluid()).fill(stack, true));
							(getFluidPipe().canInsertToTanks() ? arrivedFluids : strandedFluids).add(stack);
						}
					}
				}
				if (renderCache[direction.ordinal()] != null) {
					renderCache[direction.ordinal()].setAmount(1);
				}
			}
		}
	}

	@Override
	public void updateEntity() {
		super.updateEntity();
		updateFluid();
	}

	/*
	 * BuildCraft Fluid Sync Code
	 */
	private final SafeTimeTracker tracker = new SafeTimeTracker(10);
	private long clientSyncCounter = 30;
	public byte initClient = 0;

	private static final Direction[] orientations = Direction.values();

	private void updateFluid() {
		if (MainProxy.isClient(getWorld())) {
			return;
		}
		if (tracker.markTimeIfDelay(getWorld())) {

			boolean init = false;
			if (++clientSyncCounter > 40) {
				clientSyncCounter = 0;
				init = true;
			}
			if (clientSyncCounter < 0) {
				clientSyncCounter = 0;
			}
			ModernPacket packet = computeFluidUpdate(init, true);
			if (packet != null) {
				MainProxy.sendPacketToAllWatchingChunk(container, packet);
			}
		}
	}

	/**
	 * Computes the PacketFluidUpdate packet for transmission to a client
	 *
	 * @param initPacket    everything is sent, no delta stuff ( first packet )
	 * @param persistChange The render cache change is persisted
	 * @return PacketFluidUpdate liquid update packet
	 */
	private ModernPacket computeFluidUpdate(boolean initPacket, boolean persistChange) {

		boolean changed = false;

		if (initClient > 0) {
			initClient--;
			if (initClient == 1) {
				changed = true;
			}
		}

		FluidStack[] renderCache = this.renderCache.clone();

		for (Direction dir : PipeFluidTransportLogistics.orientations) {
			FluidStack current;
			if (dir != null) {
				current = sideTanks[dir.ordinal()].getFluid();
			} else {
				current = internalTank.getFluid();
			}
			FluidStack prev = renderCache[dir.ordinal()];

			if (prev == null && (current == null || current.isEmpty())) {
				continue;
			} else if (prev == null) {
				changed = true;
				renderCache[dir.ordinal()] = current.copy();
				continue;
			} else if (current == null || current.isEmpty()) {
				changed = true;
				renderCache[dir.ordinal()] = null;
				continue;
			}

			if (prev.getFluid() != current.getFluid() || initPacket) {
				changed = true;
				renderCache[dir.ordinal()] = new FluidStack(current.getFluid(), renderCache[dir.ordinal()].getAmount());
			}

			if (prev.getAmount() != current.getAmount() || initPacket) {
				changed = true;
				renderCache[dir.ordinal()].setAmount(current.getAmount());
			}
		}

		if (persistChange) {
			this.renderCache = renderCache;
		}

		if (changed || initPacket) {
			return PacketHandler.getPacket(PipeFluidUpdate.class).setRenderCache(renderCache).setTilePos(container).setChunkDataPacket(initPacket);
		}

		return null;
	}

	@Override
	protected boolean isItemUnwanted(ItemIdentifierStack stack) {
		return false;
	}

	@Override
	protected boolean isPipeCheck(BlockEntity tile) {
		return SimpleServiceLocator.pipeInformationManager.isPipe(tile);
	}
}
