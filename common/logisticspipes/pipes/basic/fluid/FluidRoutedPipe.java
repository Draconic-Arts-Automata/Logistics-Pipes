package logisticspipes.pipes.basic.fluid;

import logisticspipes.utils.SafeNbt;
import java.util.List;
import javax.annotation.Nullable;
import logisticspipes.LogisticsPipes;
import logisticspipes.interfaces.ITankUtil;
import logisticspipes.modules.LogisticsModule;
import logisticspipes.pipes.PipeFluidUtil;
import logisticspipes.pipes.basic.CoreRoutedPipe;
import logisticspipes.pipes.basic.LogisticsTileGenericPipe;
import logisticspipes.proxy.MainProxy;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.routing.ItemRoutingInformation;
import logisticspipes.routing.order.LogisticsFluidOrderManager;
import logisticspipes.routing.order.LogisticsOrderManager;
import logisticspipes.textures.Textures;
import logisticspipes.textures.Textures.TextureType;
import logisticspipes.transport.LPTravelingItem.LPTravelingItemServer;
import logisticspipes.transport.PipeFluidTransportLogistics;
import logisticspipes.utils.CacheHolder.CacheTypes;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.FluidIdentifierStack;
import logisticspipes.utils.item.ItemIdentifierStack;
import logisticspipes.utils.tuples.Pair;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import network.rs485.logisticspipes.connection.LPNeighborTileEntityKt;
import network.rs485.logisticspipes.connection.NeighborTileEntity;

public abstract class FluidRoutedPipe extends CoreRoutedPipe {

	private LogisticsFluidOrderManager orderFluidManager;

	public FluidRoutedPipe(Item item) {
		super(new PipeFluidTransportLogistics(), item);
	}

	@Override
	public void setTile(BlockEntity tile) {
		super.setTile(tile);
	}

	@Override
	public boolean logisticsIsPipeConnected(BlockEntity tile, Direction dir) {
		ITankUtil tank = PipeFluidUtil.INSTANCE.getTankUtilForTE(tile, dir.getOpposite());
		return (tank != null && tank.containsTanks()) || tile instanceof LogisticsTileGenericPipe;
	}

	@Override
	public ItemSendMode getItemSendMode() {
		return ItemSendMode.Normal;
	}

	@Override
	public TextureType getNonRoutedTexture(Direction connection) {
		if (isFluidSidedTexture(connection)) {
			return Textures.LOGISTICSPIPE_LIQUID_TEXTURE;
		}
		return super.getNonRoutedTexture(connection);
	}

	private boolean isFluidSidedTexture(Direction connection) {
		return getAvailableAdjacent().fluidTanks().stream()
				.filter(neighbor -> neighbor.getDirection() == connection)
				.findFirst()
				.map(neighbor -> {
					final ITankUtil tankUtil = LPNeighborTileEntityKt.getTankUtil(neighbor);
					return tankUtil != null && tankUtil.containsTanks();
				})
				.orElse(false);
	}

	@Override
	public @Nullable LogisticsModule getLogisticsModule() {
		return null;
	}

	/***
	 * @param tile
	 *            The connected BlockEntity
	 * @param dir
	 *            The direction the BlockEntity is in relative to the current
	 *            pipe
	 * @param flag
	 *            Whether to list a Nearby Pipe or not
	 */

	public final boolean isConnectableTank(BlockEntity tile, Direction dir, boolean flag) {
		if (SimpleServiceLocator.specialTankHandler.hasHandlerFor(tile)) {
			return true;
		}
		// dir points from this pipe to the tile, so the tile is asked about the side facing us -- the
		// same side getTankUtil() uses when it builds the util we would end up filling.
		boolean fluidTile = SimpleServiceLocator.specialTankHandler.hasSpecialTankUtilFor(tile, dir.getOpposite());
		if (tile != null && tile.getLevel() != null) {
			Level level = tile.getLevel();
			IFluidHandler fluidHandler = level.getCapability(Capabilities.FluidHandler.BLOCK, tile.getBlockPos(), dir.getOpposite());
			if (fluidHandler != null) {
				fluidTile = true;
			}
		}
		if (tile instanceof IFluidHandler) {
			fluidTile = true;
		}
		if (!fluidTile) {
			return false;
		}
		if (!this.canPipeConnect(tile, dir)) {
			return false;
		}
		if (tile instanceof LogisticsTileGenericPipe) {
			if (((LogisticsTileGenericPipe) tile).pipe instanceof FluidRoutedPipe) {
				return false;
			}
			if (!flag) {
				return false;
			}
			if (((LogisticsTileGenericPipe) tile).pipe == null || !(((LogisticsTileGenericPipe) tile).pipe.transport instanceof IFluidHandler)) {
				return false;
			}
		}
		return true;
	}

	@Override
	public void enabledUpdateEntity() {
		super.enabledUpdateEntity();
		if (canInsertFromSideToTanks()) {
			int validDirections = 0;
			final List<Pair<NeighborTileEntity<BlockEntity>, ITankUtil>> list =
					PipeFluidUtil.INSTANCE.getAdjacentTanks(this, true);
			for (Pair<NeighborTileEntity<BlockEntity>, ITankUtil> pair : list) {
				if (pair.getValue2() instanceof LogisticsTileGenericPipe) {
					if (((LogisticsTileGenericPipe) pair.getValue2()).pipe instanceof CoreRoutedPipe) {
						continue;
					}
				}
				FluidTank internalTank = ((PipeFluidTransportLogistics) transport).sideTanks[pair.getValue1().getDirection().ordinal()];
				validDirections++;
				if (internalTank.getFluid().isEmpty()) {
					continue;
				}
				int filled = pair.getValue2().fill(FluidIdentifierStack.getFromStack(internalTank.getFluid()), true);
				if (filled == 0) {
					continue;
				}
				FluidStack drain = internalTank.drain(filled, IFluidHandler.FluidAction.EXECUTE);
				if (drain == null || filled != drain.getAmount()) {
					if (LogisticsPipes.isDEBUG()) {
						throw new UnsupportedOperationException("Fluid Multiplication");
					}
				}
			}
			if (validDirections == 0) {
				return;
			}
			FluidTank tank = ((PipeFluidTransportLogistics) transport).internalTank;
			FluidStack stack = tank.getFluid();
			if (stack.isEmpty()) {
				return;
			}
			for (Pair<NeighborTileEntity<BlockEntity>, ITankUtil> pair : list) {
				if (pair.getValue1().isLogisticsPipe()) {
					if (((LogisticsTileGenericPipe) pair.getValue1().getTileEntity()).pipe instanceof CoreRoutedPipe) {
						continue;
					}
				}
				FluidTank tankSide = ((PipeFluidTransportLogistics) transport).sideTanks[pair.getValue1().getDirection().ordinal()];
				stack = tank.getFluid();
				if (stack.isEmpty()) {
					continue;
				}
				stack = stack.copy();
				int filled = tankSide.fill(stack, IFluidHandler.FluidAction.EXECUTE);
				if (filled == 0) {
					continue;
				}
				FluidStack drain = tank.drain(filled, IFluidHandler.FluidAction.EXECUTE);
				if (drain == null || filled != drain.getAmount()) {
					if (LogisticsPipes.isDEBUG()) {
						throw new UnsupportedOperationException("Fluid Multiplication");
					}
				}
			}
		}
	}

	public int countOnRoute(FluidIdentifier ident) {
		int amount = 0;
		for (ItemRoutingInformation next : inTransitToMe) {
			ItemIdentifierStack item = next.getItem();
			if (item.getItem().isFluidContainer()) {
				FluidIdentifierStack liquid = SimpleServiceLocator.logisticsFluidManager.getFluidFromContainer(item, getWorld().registryAccess());
				if (liquid != null && liquid.getFluid().equals(ident)) {
					amount += liquid.getAmount();
				}
			}
		}
		return amount;
	}

	public abstract boolean canInsertFromSideToTanks();

	public abstract boolean canInsertToTanks();

	public abstract boolean canReceiveFluid();

	/**
	 * Puts as much of {@code liquid} as fits into the tanks beside the pipe, and then into those of the
	 * pipe itself.
	 *
	 * @param side the side the liquid came out at, or null when it did not go towards a tank
	 * @return how much went in; {@code liquid} is left as it is
	 */
	public int insertIntoTanks(FluidIdentifierStack liquid, @Nullable Direction side) {
		FluidIdentifierStack left = liquid.getFluid().makeFluidIdentifierStack(liquid.getAmount());
		for (Pair<NeighborTileEntity<BlockEntity>, ITankUtil> util : PipeFluidUtil.INSTANCE.getAdjacentTanks(this, false)) {
			if (left.getAmount() <= 0) {
				break;
			}
			left.lowerAmount(util.getValue2().fill(left, true));
		}
		PipeFluidTransportLogistics tanks = (PipeFluidTransportLogistics) transport;
		if (side != null && left.getAmount() > 0) {
			left.lowerAmount(tanks.sideTanks[side.ordinal()].fill(left.makeFluidStack(), IFluidHandler.FluidAction.EXECUTE));
		}
		if (left.getAmount() > 0) {
			left.lowerAmount(tanks.internalTank.fill(left.makeFluidStack(), IFluidHandler.FluidAction.EXECUTE));
		}
		return liquid.getAmount() - left.getAmount();
	}

	public boolean endReached(LPTravelingItemServer arrivingItem, BlockEntity tile) {
		if (canInsertToTanks() && MainProxy.isServer(getWorld())) {
			getCacheHolder().trigger(CacheTypes.Inventory);
			if (arrivingItem.getItemIdentifierStack() == null || !(arrivingItem.getItemIdentifierStack().getItem().isFluidContainer())) {
				return false;
			}
			if (getRouter().getSimpleID() != arrivingItem.getDestination()) {
				return false;
			}
			FluidIdentifierStack liquid = SimpleServiceLocator.logisticsFluidManager.getFluidFromContainer(arrivingItem.getItemIdentifierStack(), getWorld().registryAccess());
			if (liquid == null) {
				return true;
			}
			liquid.lowerAmount(insertIntoTanks(liquid, isConnectableTank(tile, arrivingItem.output, false) ? arrivingItem.output : null));
			// What does not fit waits in the pipe, which looks for another place for it as well.
			transport.holdArrived(liquid);
			return true;
		}
		return false;
	}

	@Override
	public boolean isFluidPipe() {
		return true;
	}

	@Override
	public boolean isOnSameContainer(CoreRoutedPipe other) {
		if (!(other instanceof FluidRoutedPipe)) {
			return false;
		}
		List<BlockEntity> theirs = PipeFluidUtil.INSTANCE.getAllTankTiles((FluidRoutedPipe) other);
		for (BlockEntity tile : PipeFluidUtil.INSTANCE.getAllTankTiles(this)) {
			if (theirs.contains(tile)) {
				return true;
			}
		}
		return false;
	}

	public LogisticsFluidOrderManager getFluidOrderManager() {
		orderFluidManager = orderFluidManager != null ? orderFluidManager : new LogisticsFluidOrderManager(this);
		return orderFluidManager;
	}

	@Override
	public LogisticsOrderManager<?, ?> getOrderManager() {
		return getFluidOrderManager();
	}

	@Override
	public boolean hasWorkToSave() {
		return super.hasWorkToSave() || (orderFluidManager != null && orderFluidManager.hasOrdersToSave());
	}

	@Override
	public void writeToNBT(CompoundTag nbttagcompound, HolderLookup.Provider provider) {
		super.writeToNBT(nbttagcompound, provider);
		if (orderFluidManager != null) {
			SafeNbt.part(() -> "the orders of " + this, () -> orderFluidManager.writeToNBT(nbttagcompound, provider));
		}
	}

	@Override
	public void readFromNBT(CompoundTag nbttagcompound, HolderLookup.Provider provider) {
		super.readFromNBT(nbttagcompound, provider);
		SafeNbt.part(() -> "the orders of " + this, () -> getFluidOrderManager().readFromNBT(nbttagcompound, provider));
	}

	@Override
	protected void restoreSavedOrders() {
		super.restoreSavedOrders();
		if (orderFluidManager != null) {
			orderFluidManager.restoreSavedOrders();
		}
	}
}
