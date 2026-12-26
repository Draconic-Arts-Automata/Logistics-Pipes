/*
 * Copyright (c) Krapht, 2011
 * "LogisticsPipes" is distributed under the terms of the Minecraft Mod Public
 * License 1.0, or MMPL. Please check the contents of the license located in
 * http://www.mod-buildcraft.com/MMPL-1.0.txt
 */

package logisticspipes.transport;

import logisticspipes.utils.item.ItemIdentifierInventory;
import logisticspipes.utils.SafeNbt;
import logisticspipes.utils.FluidSinkReply;
import logisticspipes.utils.FluidIdentifierStack;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.proxy.LPRegistries;
import logisticspipes.interfaces.routing.IRequireReliableFluidTransport;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Random;

import logisticspipes.LPConstants;
import logisticspipes.LogisticsPipes;
import logisticspipes.api.ILogisticsPowerProvider;
import logisticspipes.world.level.block.entity.LogisticsPowerJunctionBlockEntity;
import logisticspipes.interfaces.IBufferItems;
import logisticspipes.interfaces.IInventoryUtil;
import logisticspipes.interfaces.IItemAdvancedExistance;
import logisticspipes.interfaces.ISlotUpgradeManager;
import logisticspipes.interfaces.ISpecialInsertion;
import logisticspipes.interfaces.ISubSystemPowerProvider;
import logisticspipes.interfaces.routing.ITargetSlotInformation;
import logisticspipes.logisticspipes.IRoutedItem;
import logisticspipes.logisticspipes.IRoutedItem.TransportMode;
import logisticspipes.modules.LogisticsModule.ModulePositionType;
import logisticspipes.network.PacketHandler;
import logisticspipes.network.packets.pipe.ItemBufferSyncPacket;
import logisticspipes.network.packets.pipe.PipeContentPacket;
import logisticspipes.network.packets.pipe.PipeContentRequest;
import logisticspipes.network.packets.pipe.PipePositionPacket;
import logisticspipes.pipes.PipeItemsFluidSupplier;
import logisticspipes.pipes.PipeLogisticsChassis;
import logisticspipes.pipes.PipeLogisticsChassis.ChassiTargetInformation;
import logisticspipes.pipes.basic.CoreRoutedPipe;
import logisticspipes.pipes.basic.CoreUnroutedPipe;
import logisticspipes.pipes.basic.LogisticsTileGenericPipe;
import logisticspipes.pipes.basic.fluid.FluidRoutedPipe;
import logisticspipes.proxy.MainProxy;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.routing.IRouter;
import logisticspipes.routing.ItemRoutingInformation;
import logisticspipes.routing.pathfinder.IPipeInformationProvider;
import logisticspipes.transport.LPTravelingItem.LPTravelingItemClient;
import logisticspipes.transport.LPTravelingItem.LPTravelingItemServer;
import logisticspipes.utils.CacheHolder.CacheTypes;
import logisticspipes.utils.InventoryHelper;
import logisticspipes.utils.OrientationsUtil;
import logisticspipes.utils.SyncList;
import logisticspipes.utils.item.ItemIdentifierStack;
import logisticspipes.utils.tuples.Pair;
import logisticspipes.utils.tuples.Triplet;
import lombok.AllArgsConstructor;
import lombok.Data;
import org.jetbrains.annotations.Nullable;

import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.chunk.LevelChunk;
import network.rs485.logisticspipes.util.items.ItemStackLoader;
import network.rs485.logisticspipes.world.CoordinateUtils;
import network.rs485.logisticspipes.world.DoubleCoordinates;

public class PipeTransportLogistics {

	@Data
	@AllArgsConstructor
	static class RoutingResult {

		private Direction face;
		private boolean hasRoute;
	}

	private final int bufferTimeOut = 20 * 2; // 2 Seconds
	public final SyncList<Triplet<ItemIdentifierStack, Pair<Integer /* Time */, Integer /* BufferCounter */>, LPTravelingItemServer>> itemBuffer = new SyncList<>();
	private LevelChunk chunk;
	public LPItemList items = new LPItemList(this);
	public LogisticsTileGenericPipe container;
	public final boolean isRouted;
	public final int MAX_DESTINATION_UNREACHABLE_BUFFER = 30;
	/**
	 * How long after loading a pipe keeps items that have nowhere to go: long enough for every pipe
	 * around it to have looked for its neighbours.
	 */
	private static final int SETTLING_TICKS = 10 * 20;
	private int settlingTicks = 0;

	/**
	 * How often, in ticks, a pipe looks for a place for the fluids it holds.
	 */
	private static final int HELD_FLUID_INTERVAL = 20;

	/**
	 * Fluids that go to any pipe that wants them.
	 */
	protected final HeldFluids strandedFluids = new HeldFluids();
	/**
	 * Fluids that have arrived here, and go into the tanks of this pipe and beside it as soon as there is
	 * room, or to another pipe that wants them.
	 */
	protected final HeldFluids arrivedFluids = new HeldFluids();
	/**
	 * What {@link #dropAll} has collected while the pipe is taken away.
	 */
	private final HeldFluids fluidsToDrop = new HeldFluids();
	private boolean hadContent = false;

	public PipeTransportLogistics(boolean isRouted) {
		this.isRouted = isRouted;
	}

	public void initialize() {
		if (MainProxy.isServer(getWorld())) {
			// Cache the chunk for marking dirty, without forcing a load: initialize() runs while
			// the chunk is still being loaded, and getChunkAt() would re-enter the chunk system
			// asking for FULL status. getChunkNow returns null when it is not ready, which
			// markChunkModified already tolerates.
			chunk = getWorld().getChunkSource().getChunkNow(
					SectionPos.blockToSectionCoord(container.getBlockPos().getX()),
					SectionPos.blockToSectionCoord(container.getBlockPos().getZ()));
			ItemBufferSyncPacket packet = PacketHandler.getPacket(ItemBufferSyncPacket.class);
			packet.setTilePos(container);
			itemBuffer.setPacketType(packet, getWorld().dimension().location().hashCode(), container.getX(), container.getZ());
		}
	}

	public void markChunkModified(BlockEntity tile) {
		if (tile != null && chunk != null) {
			// items are crossing a chunk boundary, mark both chunks modified
			if (container.getBlockPos().getX() >> 4 != tile.getBlockPos().getX() >> 4 || container.getBlockPos().getZ() >> 4 != tile.getBlockPos().getZ() >> 4) {
				chunk.setUnsaved(true);
				if (tile instanceof LogisticsTileGenericPipe && ((LogisticsTileGenericPipe) tile).pipe != null && ((LogisticsTileGenericPipe) tile).pipe.transport != null && ((LogisticsTileGenericPipe) tile).pipe.transport.chunk != null) {
					((LogisticsTileGenericPipe) tile).pipe.transport.chunk.setUnsaved(true);
				} else {
					// Same reasoning as in initialize(): never force-load the neighbour's chunk
					// just to flag it dirty. If it is not loaded there is nothing to flag.
					LevelChunk neighbourChunk = getWorld().getChunkSource().getChunkNow(
							SectionPos.blockToSectionCoord(tile.getBlockPos().getX()),
							SectionPos.blockToSectionCoord(tile.getBlockPos().getZ()));
					if (neighbourChunk != null) {
						neighbourChunk.setUnsaved(true);
					}
				}
			}
		}
	}

	protected CoreUnroutedPipe getPipe() {
		return container.pipe;
	}

	protected CoreRoutedPipe getRoutedPipe() {
		if (!isRouted) {
			throw new UnsupportedOperationException("Can't use a Transport pipe as a routing pipe");
		}
		return (CoreRoutedPipe) container.pipe;
	}

	public void updateEntity() {
		if (MainProxy.isServer(getWorld())) {
			// Before anything moves: what arrives without having been announced would be taken for something
			// else that is still on its way.
			announceLoaded();
		}
		moveSolids();
		if (MainProxy.isServer(getWorld())) {
			if (settlingTicks > 0) {
				settlingTicks--;
			}
			if (!itemBuffer.isEmpty()) {
				List<LPTravelingItem> toAdd = new LinkedList<>();
				Iterator<Triplet<ItemIdentifierStack, Pair<Integer, Integer>, LPTravelingItemServer>> iterator = itemBuffer.iterator();
				while (iterator.hasNext()) {
					Triplet<ItemIdentifierStack, Pair<Integer, Integer>, LPTravelingItemServer> next = iterator.next();
					int currentTimeOut = next.getValue2().getValue1();
					if (currentTimeOut > 0) {
						next.getValue2().setValue1(currentTimeOut - 1);
					} else if (next.getValue3() != null) {
						// Its destination is known by the UUID alone after a reload.
						next.getValue3().checkIDFromUUID();
						if (getRoutedPipe().getRouter().hasRoute(next.getValue3().getDestination(), next.getValue3().getTransportMode() == TransportMode.Active, next.getValue3().getItemIdentifierStack().getItem()) || next.getValue2().getValue2() > MAX_DESTINATION_UNREACHABLE_BUFFER) {
							next.getValue3().setBufferCounter(next.getValue2().getValue2() + 1);
							toAdd.add(next.getValue3());
							iterator.remove();
						} else {
							next.getValue2().setValue2(next.getValue2().getValue2() + 1);
							next.getValue2().setValue1(bufferTimeOut);
						}
					} else {
						LPTravelingItemServer item = SimpleServiceLocator.routedItemHelper.createNewTravelItem(next.getValue1());
						item.setDoNotBuffer(true);
						item.setBufferCounter(next.getValue2().getValue2() + 1);
						toAdd.add(item);
						iterator.remove();
					}
				}
				for (LPTravelingItem item : toAdd) {
					this.injectItem(item, Direction.UP);
				}
			}
			itemBuffer.sendUpdateToWaters();
			if (getWorld().getGameTime() % HELD_FLUID_INTERVAL == 0) {
				releaseHeldFluids();
			}
			// Saved whenever something is inside, and once more when the last of it has left: what has moved
			// on must not come back after a reload.
			boolean hasContent = hasContent();
			if (hasContent || hadContent) {
				getWorld().blockEntityChanged(container.getBlockPos());
			}
			hadContent = hasContent;
		}
	}

	private void announceLoaded() {
		items.forEachIncludingLoaded(item -> ((LPTravelingItemServer) item).announceAfterLoading(true));
		for (Triplet<ItemIdentifierStack, Pair<Integer, Integer>, LPTravelingItemServer> buffered : itemBuffer) {
			if (buffered.getValue3() != null) {
				buffered.getValue3().announceAfterLoading(true);
			}
		}
	}

	/**
	 * Whether anything is inside the pipe that has to be saved with it.
	 */
	protected boolean hasContent() {
		return !items.isEmpty() || !itemBuffer.isEmpty() || !strandedFluids.isEmpty() || !arrivedFluids.isEmpty()
				|| (isRouted && getRoutedPipe().hasWorkToSave());
	}

	/* Fluids without a place to go */

	/**
	 * How much of {@code fluid} is waiting here for room in the tanks of this pipe.
	 */
	public int getWaitingAmount(FluidIdentifier fluid) {
		return arrivedFluids.amount(fluid);
	}

	/**
	 * How much of {@code fluid} this pipe holds because no pipe wants it.
	 */
	public int getStrandedAmount(FluidIdentifier fluid) {
		return strandedFluids.amount(fluid);
	}

	/**
	 * Keeps the content of a fluid container that cannot go on, instead of dropping the container.
	 *
	 * @return false for anything but a fluid container
	 */
	protected boolean holdFluid(LPTravelingItemServer item) {
		if (!item.getItemIdentifierStack().getItem().isFluidContainer()) {
			return false;
		}
		FluidIdentifierStack content = SimpleServiceLocator.logisticsFluidManager.getFluidFromContainer(item.getItemIdentifierStack(), LPRegistries.access());
		if (isRouted && item.getArrived() && getPipe() instanceof FluidRoutedPipe pipe && pipe.canInsertToTanks()) {
			pipe.notifyOfItemArival(item.getInfo());
			if (content != null) {
				arrivedFluids.add(content);
			}
			return true;
		}
		item.setContainer(container);
		item.itemWasLost();
		if (content != null) {
			strandedFluids.add(content);
		}
		return true;
	}

	private void releaseHeldFluids() {
		if (!arrivedFluids.isEmpty() && getPipe() instanceof FluidRoutedPipe pipe) {
			for (FluidIdentifierStack held : arrivedFluids.contents()) {
				int inserted = pipe.insertIntoTanks(held, null);
				arrivedFluids.remove(held.getFluid(), inserted);
				held.lowerAmount(inserted);
				int sent = sendHeldFluid(held);
				arrivedFluids.remove(held.getFluid(), sent);
				if (sent > 0 && pipe instanceof IRequireReliableFluidTransport requester) {
					requester.liquidNotInserted(held.getFluid(), sent);
				}
			}
		}
		for (FluidIdentifierStack held : strandedFluids.contents()) {
			if (isRouted) {
				if (getPipe() instanceof FluidRoutedPipe pipe) {
					int used = pipe.useHeldFluid(held);
					strandedFluids.remove(held.getFluid(), used);
					held.lowerAmount(used);
				}
				strandedFluids.remove(held.getFluid(), sendHeldFluid(held));
			} else {
				// It comes back here at once when there is no pipe to go to.
				strandedFluids.remove(held.getFluid(), held.getAmount());
				injectItem((LPTravelingItem) SimpleServiceLocator.routedItemHelper.createNewTravelItem(
						SimpleServiceLocator.logisticsFluidManager.getFluidContainer(held, LPRegistries.access())),
						Direction.getRandom(getWorld().getRandom()));
			}
		}
	}

	/**
	 * Sends as much of a held fluid as another pipe wants, and returns how much that is.
	 */
	private int sendHeldFluid(FluidIdentifierStack held) {
		if (held.getAmount() <= 0 || getRoutedPipe().stillNeedReplace() || getRoutedPipe().initialInit()) {
			return 0;
		}
		Pair<Integer, FluidSinkReply> reply = SimpleServiceLocator.logisticsFluidManager.getBestReply(held, getRoutedPipe().getRouter(), new ArrayList<>());
		if (reply == null) {
			return 0;
		}
		int amount = Math.min(held.getAmount(), reply.getValue2().getSinkAmountInt());
		if (amount <= 0) {
			return 0;
		}
		IRoutedItem routed = SimpleServiceLocator.routedItemHelper.createNewTravelItem(
				SimpleServiceLocator.logisticsFluidManager.getFluidContainer(held.getFluid().makeFluidIdentifierStack(amount), LPRegistries.access()));
		routed.setDestination(reply.getValue1());
		routed.setTransportMode(TransportMode.Passive);
		getRoutedPipe().queueRoutedItem(routed, Direction.UP);
		return amount;
	}

	/* A pipe that is taken away */

	/**
	 * Drops something that was inside the pipe. Fluids are collected first, to drop as one container each.
	 */
	public void dropOnRemoval(ItemIdentifierStack stack) {
		if (stack == null || stack.getStackSize() <= 0 || MainProxy.isClient(getWorld())) {
			return;
		}
		if (stack.getItem().isFluidContainer()) {
			FluidIdentifierStack content = SimpleServiceLocator.logisticsFluidManager.getFluidFromContainer(stack, LPRegistries.access());
			if (content != null) {
				fluidsToDrop.add(content);
			}
			return;
		}
		if (!isItemUnwanted(stack)) {
			dropStack(stack.makeNormalStack());
		}
	}

	/**
	 * Drops everything inside the pipe, which is about to be gone. Radioactive chemicals are let out as
	 * radiation instead, as when a tank or tube of Mekanism is broken.
	 */
	public void dropAll() {
		if (container == null || getWorld() == null || MainProxy.isClient(getWorld())) {
			return;
		}
		for (LPTravelingItem item : items.contents()) {
			if (item instanceof LPTravelingItemServer travelling) {
				dropOnRemoval(travelling.getItemIdentifierStack());
				if (travelling.getDestinationUUID() != null) {
					travelling.checkIDFromUUID();
				}
				travelling.itemWasLost();
			}
		}
		items.clear();
		for (Triplet<ItemIdentifierStack, Pair<Integer, Integer>, LPTravelingItemServer> buffered : itemBuffer) {
			dropOnRemoval(buffered.getValue1());
			if (buffered.getValue3() != null) {
				buffered.getValue3().itemWasLost();
			}
		}
		itemBuffer.clear();
		takeFluidsInside().forEach(fluidsToDrop::add);
		for (FluidIdentifierStack fluid : fluidsToDrop.contents()) {
			if (fluid.getFluid().isRadioactive()) {
				// Never into an item, which would be a way to carry it around without any shielding.
				SimpleServiceLocator.chemicals.releaseRadiation(getWorld(), container.getBlockPos(), fluid);
				continue;
			}
			dropStack(SimpleServiceLocator.logisticsFluidManager.getFluidContainer(fluid, LPRegistries.access()).makeNormalStack());
		}
		fluidsToDrop.clear();
	}

	private void dropStack(ItemStack stack) {
		ItemIdentifierInventory.dropItems(getWorld(), stack, container.getBlockPos());
	}

	/**
	 * Keeps what has arrived here and found no room, until there is some.
	 */
	public void holdArrived(FluidIdentifierStack fluid) {
		arrivedFluids.add(fluid);
	}

	/**
	 * Takes out all the fluids that are not travelling.
	 */
	protected List<FluidIdentifierStack> takeFluidsInside() {
		List<FluidIdentifierStack> fluids = new ArrayList<>(strandedFluids.contents());
		fluids.addAll(arrivedFluids.contents());
		strandedFluids.clear();
		arrivedFluids.clear();
		return fluids;
	}

	public int injectItem(LPTravelingItemServer item, Direction inputOrientation) {
		return injectItem((LPTravelingItem) item, inputOrientation);
	}

	public float getPipeLength() {
		return 1.0F;
	}

	public double getDistanceWeight() {
		return 1.0D;
	}

	public float getYawDiff(LPTravelingItem item) {
		return 0.0F;
	}

	public int injectItem(LPTravelingItem item, Direction inputOrientation) {
		if (item.isCorrupted()) {
			// Safe guard - if for any reason the item is corrupted at this
			// stage, avoid adding it to the pipe to avoid further exceptions.
			return 0;
		}
		getPipe().triggerDebug();

		int originalCount = item.getItemIdentifierStack().getStackSize();

		item.input = inputOrientation;

		if (MainProxy.isServer(getWorld())) {
			readjustSpeed((LPTravelingItemServer) item);
			ItemRoutingInformation info1 = ((LPTravelingItemServer) item).getInfo().clone();
			RoutingResult result = resolveDestination((LPTravelingItemServer) item);
			item.output = result.getFace();
			if (!result.hasRoute) {
				if (!isRouted) {
					// A pipe without a router keeps no buffer: there is no pipe to go to.
					dropItem((LPTravelingItemServer) item);
				}
				return 0;
			}
			getPipe().debug.log("Injected Item: [" + item.input + ", " + item.output + "] (" + info1);
		} else {
			item.output = null;
		}

		if (item.getPosition() >= getPipeLength()) {
			reachedEnd(item);
		} else {
			items.add(item);

			if (MainProxy.isServer(getWorld()) && !getPipe().isOpaque() && item.getItemIdentifierStack().getStackSize() > 0) {
				sendItemPacket((LPTravelingItemServer) item);
			}
		}
		return originalCount - item.getItemIdentifierStack().getStackSize();
	}

	public int injectItem(IRoutedItem item, Direction inputOrientation) {
		return injectItem((LPTravelingItem) SimpleServiceLocator.routedItemHelper.getServerTravelingItem(item), inputOrientation);
	}

	/**
	 * emit the supplied item. This function assumes ownership of the item, and
	 * you may assume that it is now either buffered by the pipe or moving
	 * through the pipe.
	 *
	 * @param item
	 *            the item that just bounced off an inventory. In the case of a
	 *            pipe with a buffer, this function will alter item.
	 */
	protected void reverseItem(LPTravelingItemServer item) {
		if (item.isCorrupted()) {
			// Safe guard - if for any reason the item is corrupted at this
			// stage, avoid adding it to the pipe to avoid further exceptions.
			return;
		}

		if (getPipe() instanceof IBufferItems) {
			item.getItemIdentifierStack().setStackSize(((IBufferItems) getPipe()).addToBuffer(item.getItemIdentifierStack(), item.getAdditionalTargetInformation()));
			if (item.getItemIdentifierStack().getStackSize() <= 0) {
				return;
			}
		}

		// Assign new ID to update ItemStack content
		item.id = item.getNextId();

		if (item.getPosition() >= getPipeLength()) {
			item.setPosition(item.getPosition() - getPipeLength());
		}

		item.input = item.output.getOpposite();

		readjustSpeed(item);
		RoutingResult result = resolveDestination(item);
		item.output = result.getFace();
		if (!result.hasRoute && isRouted) {
			return;
		} else if (item.output == null) {
			dropItem(item);
			return;
		}

		items.unscheduleRemoval(item);
		if (!getPipe().isOpaque()) {
			sendItemPacket(item);
		}
	}

	public RoutingResult resolveDestination(LPTravelingItemServer data) {
		if (isRouted) {
			return resolveRoutedDestination(data);
		} else {
			return resolveUnroutedDestination(data);
		}
	}

	public RoutingResult resolveUnroutedDestination(LPTravelingItemServer data) {
		List<Direction> dirs = new ArrayList<>(Arrays.asList(Direction.values()));
		dirs.remove(data.input.getOpposite());
		Iterator<Direction> iter = dirs.iterator();
		while (iter.hasNext()) {
			Direction dir = iter.next();
			DoubleCoordinates pos = CoordinateUtils.add(getPipe().getLPPosition(), dir);
			BlockEntity tile = pos.getTileEntity(getWorld());
			if (!SimpleServiceLocator.pipeInformationManager.isItemPipe(tile)) {
				iter.remove();
			} else if (!canPipeConnect(tile, dir)) {
				iter.remove();
			} else if (tile instanceof LogisticsTileGenericPipe && !((LogisticsTileGenericPipe) tile).canConnect(container, dir.getOpposite(), false)) {
				iter.remove();
			}
		}
		if (dirs.isEmpty()) {
			for (Direction side : Direction.values()) {
				if (side != data.input.getOpposite() && !isLoaded(side)) {
					// It waits at that end until what is there has loaded.
					return new RoutingResult(side, true);
				}
			}
			return new RoutingResult(null, false);
		}
		int num = new Random().nextInt(dirs.size());
		return new RoutingResult(dirs.get(num), true);
	}

	private void bufferWithDestination(LPTravelingItemServer data, int counter) {
		itemBuffer.add(new Triplet<>(data.getItemIdentifierStack(), new Pair<>(bufferTimeOut, counter), data));
	}

	/**
	 * Whether the pipe the item goes to is there, but not at work: nothing has been heard of it since the
	 * server started, or its chunk is not loaded. A pipe that was broken does not count.
	 */
	private static boolean isDestinationAway(LPTravelingItemServer item) {
		if (item.getDestinationUUID() == null) {
			return false;
		}
		if (item.getDestination() < 0) {
			return !SimpleServiceLocator.routerManager.hasSeen(item.getDestinationUUID());
		}
		IRouter router = SimpleServiceLocator.routerManager.getServerRouter(item.getDestination());
		return router != null && (router.getPipe() == null || router.getPipe().stillNeedReplace());
	}

	/**
	 * Whether the pipe was loaded a moment ago, or has a pipe beside it that is loaded but does not tick
	 * yet. The routes are not known then, and an item without one has to wait for them.
	 */
	private boolean isSettling() {
		if (MainProxy.isClient(getWorld())) {
			return false;
		}
		if (settlingTicks > 0) {
			return true;
		}
		for (Direction side : Direction.values()) {
			if (getNextPipe(side) instanceof CoreRoutedPipe next && next.stillNeedReplace()) {
				return true;
			}
		}
		return false;
	}

	private boolean isLoaded(Direction side) {
		BlockPos pos = container.getBlockPos().relative(side);
		return getWorld().getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ())) != null;
	}

	public RoutingResult resolveRoutedDestination(LPTravelingItemServer data) {

		Direction blocked = null;

		// Its destination is known by the UUID alone after a reload.
		data.checkIDFromUUID();

		if (data.getDestinationUUID() == null) {
			ItemIdentifierStack stack = data.getItemIdentifierStack();
			int arrived = stack.getStackSize();
			ItemRoutingInformation result = getRoutedPipe().getQueuedForItemStack(stack);
			if (result != null) {
				data.setInformation(result);
				data.getInfo().setItem(stack);
				blocked = data.input.getOpposite();
				if (arrived > stack.getStackSize()) {
					// The information was for part of the stack only, say two transfers that a link block
					// merged on the way: the rest goes round again on its own, to pick up the next one.
					itemBuffer.add(new Triplet<>(stack.getItem().makeStack(arrived - stack.getStackSize()), new Pair<>(0, 0), null));
				}
			}
		}

		if (data.getItemIdentifierStack() != null) {
			getRoutedPipe().relayedItem(data.getItemIdentifierStack().getStackSize());
		}

		boolean waitsForDestination = isDestinationAway(data);
		if (waitsForDestination && data.getBufferCounter() <= MAX_DESTINATION_UNREACHABLE_BUFFER) {
			bufferWithDestination(data, data.getBufferCounter());
			return new RoutingResult(null, false);
		}

		if (data.getDestination() >= 0 && !getRoutedPipe().getRouter().hasRoute(data.getDestination(), data.getTransportMode() == TransportMode.Active, data.getItemIdentifierStack().getItem()) && data.getBufferCounter() < MAX_DESTINATION_UNREACHABLE_BUFFER) {
			itemBuffer.add(new Triplet<>(data.getItemIdentifierStack(), new Pair<>(bufferTimeOut, data.getBufferCounter()), data));
			return new RoutingResult(null, false);
		}

		Direction value;
		if (getRoutedPipe().stillNeedReplace() || getRoutedPipe().initialInit()) {
			if (data.getDestinationUUID() != null && MainProxy.isServer(getWorld())) {
				// Not ready yet, after a reload for instance: it keeps its destination until this pipe is.
				bufferWithDestination(data, data.getBufferCounter());
				return new RoutingResult(null, false);
			}
			data.setDoNotBuffer(false);
			value = null;
		} else {
			ItemRoutingInformation original = waitsForDestination ? data.getInfo().clone() : null;
			value = getRoutedPipe().getRouteLayer().getOrientationForItem(data, blocked);
			if (value == null && original != null) {
				// Nobody else wants it either: it goes on waiting, rather than dropping out of the pipe.
				data.setInformation(original);
				bufferWithDestination(data, MAX_DESTINATION_UNREACHABLE_BUFFER);
				return new RoutingResult(null, false);
			}
		}
		if (value == null && MainProxy.isClient(getWorld())) {
			return new RoutingResult(null, true);
		}

		if (value == null && !data.getArrived() && isSettling()) {
			itemBuffer.add(new Triplet<>(data.getItemIdentifierStack(), new Pair<>(bufferTimeOut, 0), null));
			return new RoutingResult(null, false);
		}

		if (value == null && !data.getDoNotBuffer() && data.getBufferCounter() < 5) {
			itemBuffer.add(new Triplet<>(data.getItemIdentifierStack(), new Pair<>(bufferTimeOut, data.getBufferCounter()), null));
			return new RoutingResult(null, false);
		}

		if (value != null && !getRoutedPipe().getRouter().isRoutedExit(value)) {
			if (isItemUnwanted(data.getItemIdentifierStack())) {
				holdFluid(data);
				return new RoutingResult(null, false);
			}
		}

		data.resetDelay();

		return new RoutingResult(value, true);
	}

	public void readFromNBT(CompoundTag nbt, HolderLookup.Provider provider) {

		settlingTicks = SETTLING_TICKS;
		ListTag nbttaglist = nbt.getList("travelingEntities", Tag.TAG_COMPOUND);

		for (int j = 0; j < nbttaglist.size(); ++j) {
			try {
				CompoundTag dataTag = nbttaglist.getCompound(j);

				LPTravelingItem item = new LPTravelingItemServer(dataTag, provider);

				if (item.isCorrupted()) {
					continue;
				}

				items.scheduleLoad(item);
			} catch (Throwable t) {
				// It may be the case that entities cannot be reloaded between
				// two versions - go on with the others.
				LogisticsPipes.LOG.error("Could not load something that was travelling in a pipe", t);
			}
		}

		itemBuffer.clear();

		ListTag nbttaglist2 = nbt.getList("buffercontents", Tag.TAG_COMPOUND);
		for (int i = 0; i < nbttaglist2.size(); i++) {
			CompoundTag nbttagcompound1 = nbttaglist2.getCompound(i);
			SafeNbt.part(() -> "something waiting in the pipe at " + container.getBlockPos(), () -> {
				LPTravelingItemServer travelling = null;
				ItemIdentifierStack stack;
				if (nbttagcompound1.contains("travelling")) {
					travelling = new LPTravelingItemServer(nbttagcompound1.getCompound("travelling"), provider);
					stack = travelling.getItemIdentifierStack();
				} else {
					stack = ItemIdentifierStack.getFromStack(ItemStackLoader.loadAndFixItemStackFromNBT(nbttagcompound1, provider));
				}
				if (stack != null && stack.getStackSize() > 0) {
					itemBuffer.add(new Triplet<>(stack, new Pair<>(bufferTimeOut, 0), travelling));
				}
			});
		}

		SafeNbt.part(() -> "the fluids held by the pipe at " + container.getBlockPos(), () -> {
			strandedFluids.readFromNBT(nbt, "strandedFluids", provider);
			arrivedFluids.readFromNBT(nbt, "arrivedFluids", provider);
		});

	}

	public void writeToNBT(CompoundTag nbt, HolderLookup.Provider provider) {

		{
			ListTag nbttaglist = new ListTag();

			for (LPTravelingItem item : items.contents()) {
				if (item instanceof LPTravelingItemServer travelling && !item.isCorrupted()) {
					SafeNbt.part(() -> "something travelling in the pipe at " + container.getBlockPos(), () -> {
						CompoundTag dataTag = new CompoundTag();
						travelling.writeToNBT(dataTag, provider);
						nbttaglist.add(dataTag);
					});
				}
			}

			nbt.put("travelingEntities", nbttaglist);
		}

		ListTag nbttaglist2 = new ListTag();

		for (Triplet<ItemIdentifierStack, Pair<Integer, Integer>, LPTravelingItemServer> stack : itemBuffer) {
			SafeNbt.part(() -> "something waiting in the pipe at " + container.getBlockPos(), () -> {
				CompoundTag nbttagcompound1 = new CompoundTag();
				if (stack.getValue3() != null) {
					CompoundTag travelling = new CompoundTag();
					stack.getValue3().writeToNBT(travelling, provider);
					nbttagcompound1.put("travelling", travelling);
				}
				nbttaglist2.add(ItemStackLoader.save(stack.getValue1().makeNormalStack(), provider, nbttagcompound1));
			});
		}
		nbt.put("buffercontents", nbttaglist2);

		SafeNbt.part(() -> "the fluids held by the pipe at " + container.getBlockPos(), () -> {
			strandedFluids.writeToNBT(nbt, "strandedFluids", provider);
			arrivedFluids.writeToNBT(nbt, "arrivedFluids", provider);
		});

	}

	public void readjustSpeed(LPTravelingItemServer item) {
		float defaultBoost;

		switch (item.getTransportMode()) {
			case Default:
				defaultBoost = 20F;
				break;
			case Passive:
				defaultBoost = 25F;
				break;
			case Active:
				defaultBoost = 30F;
				break;
			case Unknown:
				defaultBoost = 20F;
				break;
			default:
				defaultBoost = 20F;
				break;

		}

		if (isRouted) {
			float multiplyerSpeed = 1.0F + (0.02F * getRoutedPipe().getUpgradeManager().getSpeedUpgradeCount());
			float multiplyerPower = 1.0F + (0.03F * getRoutedPipe().getUpgradeManager().getSpeedUpgradeCount());

			float add = Math.max(item.getSpeed(), LPConstants.PIPE_NORMAL_SPEED * defaultBoost * multiplyerPower) - item.getSpeed();
			if (getRoutedPipe().useEnergy((int) (add * 50 + 0.5))) {
				item.setSpeed(Math.min(Math.max(item.getSpeed(), LPConstants.PIPE_NORMAL_SPEED * defaultBoost * multiplyerSpeed), 1.0F));
			}
		}
	}

	protected void handleTileReachedServer(LPTravelingItemServer arrivingItem, BlockEntity tile, Direction dir) {
		handleTileReachedServer_internal(arrivingItem, tile, dir);
	}

	protected final void handleTileReachedServer_internal(LPTravelingItemServer arrivingItem, BlockEntity tile, Direction dir) {
		if (arrivingItem.getDestinationUUID() != null) {
			// Known by the UUID alone after a reload.
			arrivingItem.checkIDFromUUID();
			arrivingItem.announceAfterLoading(true);
		}
		if (getPipe() instanceof PipeItemsFluidSupplier) {
			((PipeItemsFluidSupplier) getPipe()).endReached(arrivingItem, tile);
			if (arrivingItem.getItemIdentifierStack().getStackSize() <= 0) {
				return;
			}
		}

		markChunkModified(tile);
		// The other supplier has been told by endReached, of all that came.
		if (arrivingItem.getInfo() != null && arrivingItem.getArrived() && isRouted
				&& !(getPipe() instanceof PipeItemsFluidSupplier)) {
			getRoutedPipe().notifyOfItemArival(arrivingItem.getInfo());
		}
		if (getPipe() instanceof FluidRoutedPipe) {
			if (((FluidRoutedPipe) getPipe()).endReached(arrivingItem, tile)) {
				return;
			}
		}
		boolean isSpecialConnectionInformationTransition = false;
		if (SimpleServiceLocator.specialtileconnection.needsInformationTransition(tile)) {
			isSpecialConnectionInformationTransition = true;
			SimpleServiceLocator.specialtileconnection.transmit(tile, arrivingItem);
		}
		if (SimpleServiceLocator.pipeInformationManager.isItemPipe(tile)) {
			if (passToNextPipe(arrivingItem, tile)) {
				return;
			}
		} else {
			IInventoryUtil util = SimpleServiceLocator.inventoryUtilFactory.getInventoryUtil(tile, dir.getOpposite());
			if (util != null && isRouted) {
				getRoutedPipe().getCacheHolder().trigger(CacheTypes.Inventory);

				// items.scheduleRemoval(arrivingItem);
				// destroy the item on exit if it isn't exitable
				if (!isSpecialConnectionInformationTransition && isItemUnwanted(arrivingItem.getItemIdentifierStack())) {
					holdFluid(arrivingItem);
					return;
				}
				// last chance for chassi to back out
				if (arrivingItem.getTransportMode() != TransportMode.Active && !getRoutedPipe().getTransportLayer().stillWantItem(arrivingItem)) {
					reverseItem(arrivingItem);
					return;
				}
				final ISlotUpgradeManager slotManager;
				{
					ModulePositionType slot = null;
					int positionInt = -1;
					if (arrivingItem.getInfo().targetInfo instanceof ChassiTargetInformation) {
						positionInt = ((ChassiTargetInformation) arrivingItem.getInfo().targetInfo).getModuleSlot();
						slot = ModulePositionType.SLOT;
					} else if (LogisticsPipes.isDEBUG() && container.pipe instanceof PipeLogisticsChassis) {
						LogisticsPipes.LOG.warn("[ItemInsertion] info not for chassis pipe: {}", arrivingItem, new RuntimeException("stack trace"));
					}
					slotManager = getRoutedPipe().getUpgradeManager(slot, positionInt);
				}
				if (arrivingItem.getAdditionalTargetInformation() instanceof ITargetSlotInformation) {

					ITargetSlotInformation information = (ITargetSlotInformation) arrivingItem.getAdditionalTargetInformation();
					if (util instanceof ISpecialInsertion) {
						int slot = information.getTargetSlot();
						int amount = information.getAmount();
						if (util.getContainerSize() > slot) {
							ItemStack content = util.getItem(slot);
							ItemStack toAdd = arrivingItem.getItemIdentifierStack().makeNormalStack();
							final int amountLeft = Math.max(0, amount - content.getCount());
							toAdd.setCount(Math.min(toAdd.getCount(), amountLeft));
							if (toAdd.getCount() > 0) {
								if (util.getContainerSize() > slot) {
									int added = ((ISpecialInsertion) util).addToSlot(toAdd, slot);
									arrivingItem.getItemIdentifierStack().lowerStackSize(added);
								}
							}
						}
						if (information.isLimited()) {
							if (arrivingItem.getItemIdentifierStack().getStackSize() > 0) {
								reverseItem(arrivingItem);
							}
							return;
						}
					}
				}
				// sneaky insertion
				if (!getRoutedPipe().getUpgradeManager().hasCombinedSneakyUpgrade() || slotManager.hasOwnSneakyUpgrade()) {
					Direction insertion = arrivingItem.output.getOpposite();
					if (slotManager.hasSneakyUpgrade()) {
						insertion = slotManager.getSneakyOrientation();
					}
					if (insertArrivingItem(arrivingItem, tile, insertion)) return;
				} else {
					Direction[] dirs = getRoutedPipe().getUpgradeManager().getCombinedSneakyOrientation();
					for (Direction insertion : dirs) {
						if (insertion == null) {
							continue;
						}
						if (insertArrivingItem(arrivingItem, tile, insertion)) return;
					}
				}

				if (arrivingItem.getItemIdentifierStack().getStackSize() > 0) {
					reverseItem(arrivingItem);
				}
				return;// the item is handled
			}// end of insert into AbstractContainerMenu
		}
		dropItem(arrivingItem);
	}

	/**
	 * @return true, if every item has been inserted and otherwise false.
	 */
	private boolean insertArrivingItem(LPTravelingItemServer arrivingItem, BlockEntity tile, Direction insertion) {
		ItemStack added = InventoryHelper.getTransactorFor(tile, insertion).add(arrivingItem.getItemIdentifierStack().makeNormalStack(), insertion, true);

		if (!added.isEmpty()) {
			arrivingItem.getItemIdentifierStack().lowerStackSize(added.getCount());
			arrivingItem.setBufferCounter(0);
		}

		ItemRoutingInformation info = arrivingItem.getInfo();
		final boolean isSplitStack = arrivingItem.getItemIdentifierStack().getStackSize() > 0;
		if (isSplitStack) {
			// we have some leftovers, we are splitting the stack, we need to clone the info
			info = info.clone();
		}
		if(added.isEmpty()){
			info.getItem().setStackSize(0);
		} else {
			info.getItem().setStackSize(added.getCount());
		}

		inventorySystemConnectorHook(info, tile);

		// back to normal code, break if we've inserted everything, all items disposed of.
		return !isSplitStack;
	}

	protected void handleTileReachedClient(LPTravelingItemClient arrivingItem, BlockEntity tile, Direction dir) {
		if (SimpleServiceLocator.pipeInformationManager.isItemPipe(tile)) {
			passToNextPipe(arrivingItem, tile);
		}
		// Just ignore any other case
	}

	protected boolean isItemUnwanted(ItemIdentifierStack itemIdentifierStack) {
		if (itemIdentifierStack != null && itemIdentifierStack.makeNormalStack().getItem() instanceof IItemAdvancedExistance) {
			return !((IItemAdvancedExistance) itemIdentifierStack.makeNormalStack().getItem()).canExistInNormalInventory(itemIdentifierStack.makeNormalStack());
		}
		return false;
	}

	protected void inventorySystemConnectorHook(ItemRoutingInformation info, BlockEntity tile) {}

	public boolean canPipeConnect(BlockEntity tile, Direction side) {
		return canPipeConnect_internal(tile, side);
	}

	public final boolean canPipeConnect_internal(BlockEntity tile, Direction side) {
		if (tile instanceof LogisticsTileGenericPipe) {
			if (((LogisticsTileGenericPipe) tile).pipe != null && ((LogisticsTileGenericPipe) tile).pipe.isHSTube() && !((LogisticsTileGenericPipe) tile).pipe.actAsNormalPipe()) {
				return false;
			}
		}
		if (isRouted) {
			if (tile instanceof ILogisticsPowerProvider || tile instanceof ISubSystemPowerProvider) {
				Direction ori = OrientationsUtil.getOrientationOfTilewithTile(container, tile);
				if (ori != null) {
					return !((tile instanceof LogisticsPowerJunctionBlockEntity || tile instanceof ISubSystemPowerProvider) && ori.getAxis() == Direction.Axis.Y);
				}
			}
			IInventoryUtil util = SimpleServiceLocator.inventoryUtilFactory.getInventoryUtil(tile, side.getOpposite());
			if (util != null) {
				return util.getContainerSize() > 0;
			}
			return isPipeCheck(tile);
		} else {
			return isPipeCheck(tile);
		}
	}

	protected boolean isPipeCheck(BlockEntity tile) {
		return SimpleServiceLocator.pipeInformationManager.isItemPipe(tile);
	}

	protected void reachedEnd(LPTravelingItem item) {
		BlockEntity tile = container.getTile(item.output);
		if (tile == null && MainProxy.isServer(getWorld())) {
			// Looked up a moment ago, maybe before the block beside this one had loaded.
			tile = container.getTile(item.output, true);
			if (tile == null && !isLoaded(item.output)) {
				item.setPosition(getPipeLength());
				if (items.get(item.getId()) == null) {
					items.add(item);
				}
				return;
			}
		}
		if (items.scheduleRemoval(item)) {
			if (MainProxy.isServer(getWorld())) {
				handleTileReachedServer((LPTravelingItemServer) item, tile, item.output);
			} else {
				handleTileReachedClient((LPTravelingItemClient) item, tile, item.output);
			}
		}
	}

	private void moveSolids() {
		items.flush();
		items.scheduleAdd();
		for (LPTravelingItem item : items) {
			if (item.lastTicked >= MainProxy.getGlobalTick()) {
				continue;
			}
			item.lastTicked = MainProxy.getGlobalTick();
			item.addAge();
			item.setPosition(item.getPosition() + item.getSpeed());
			if (hasReachedEnd(item)) {
				if (item.output == null) {
					if (MainProxy.isServer(getWorld())) {
						dropItem((LPTravelingItemServer) item);
					}
					items.scheduleRemoval(item);
					continue;
				}
				reachedEnd(item);
			}
		}
		items.removeScheduledItems();
		items.addScheduledItems();
	}

	protected boolean passToNextPipe(LPTravelingItem item, BlockEntity tile) {
		IPipeInformationProvider information = SimpleServiceLocator.pipeInformationManager.getInformationProviderFor(tile);
		if (information != null) {
			item.setPosition(item.getPosition() - getPipeLength());
			item.setYaw(item.getYaw() + (getYawDiff(item)));
			return information.acceptItem(item, container);
		}
		return false;
	}

	private void dropItem(LPTravelingItemServer item) {
		if (MainProxy.isClient(getWorld())) {
			return;
		}
		if (holdFluid(item)) {
			return;
		}
		item.setSpeed(0.05F);
		item.setContainer(container);
		ItemEntity entity = item.toEntityItem();
		if (entity != null) {
			getWorld().addFreshEntity(entity);
		}
	}

	protected boolean hasReachedEnd(LPTravelingItem item) {
		return item.getPosition() >= ((item.output == null) ? 0.75F : getPipeLength());
	}

	protected void neighborChange() {}

	public NonNullList<ItemStack> dropContents() {
		NonNullList<ItemStack> list = NonNullList.create();
		if (MainProxy.isServer(getWorld())) {
			for (LPTravelingItem item : items) {
				list.add(item.getItemIdentifierStack().makeNormalStack());
			}
		}
		return list;
	}

	public boolean delveIntoUnloadedChunks() {
		return true;
	}

	private void sendItemPacket(LPTravelingItemServer item) {
		if (MainProxy.isAnyoneWatching(container.getBlockPos(), getWorld().dimension().location().hashCode())) {
			if (!LPTravelingItem.clientSideKnownIDs.get(item.getId())) {
				MainProxy.sendPacketToAllWatchingChunk(container, (PacketHandler.getPacket(PipeContentPacket.class).setItem(item.getItemIdentifierStack()).setTravelId(item.getId())));
				LPTravelingItem.clientSideKnownIDs.set(item.getId());
			}
			MainProxy.sendPacketToAllWatchingChunk(container, (PacketHandler.getPacket(PipePositionPacket.class).setSpeed(item.getSpeed()).setPosition(item.getPosition()).setInput(item.input).setOutput(item.output).setTravelId(item.getId()).setYaw(item.getYaw()).setTilePos(container)));
		}
	}

	public void handleItemPositionPacket(int travelId, Direction input, Direction output, float speed, float position, float yaw) {
		WeakReference<LPTravelingItemClient> ref = LPTravelingItem.clientList.get(travelId);
		LPTravelingItemClient item = null;
		if (ref != null) {
			item = ref.get();
		}
		if (item == null) {
			sendItemContentRequest(travelId);
			item = new LPTravelingItemClient(travelId, position, input, output, yaw);
			item.setSpeed(speed);
			LPTravelingItem.clientList.put(travelId, new WeakReference<>(item));
			// Prevent double-move only for newly created items (they haven't been ticked yet).
			item.lastTicked = MainProxy.getGlobalTick();
		} else {
			if (item.getContainer() instanceof LogisticsTileGenericPipe oldPipe) {
				oldPipe.pipe.transport.items.scheduleRemoval(item);
				oldPipe.pipe.transport.items.removeScheduledItems();
				// Compute a continuous position rather than snapping to the server's stale value.
				// In 1.20.1 the integrated server runs on a separate thread, so packets arrive
				// ~1 tick late.  Hard-snapping causes a backward jump + 1-tick pause at every
				// pipe boundary.
				float adjustedPosition;
				if (!oldPipe.getBlockPos().equals(container.getBlockPos())) {
					// Item is crossing into this pipe on the client side.
					// Derive position from old-pipe offset for visual continuity.
					adjustedPosition = Math.max(0.0F, item.getPosition() - oldPipe.pipe.transport.getPipeLength());
				} else {
					// Already in the correct pipe — never go backward.
					adjustedPosition = Math.max(position, item.getPosition());
				}
				item.updateInformation(input, output, speed, adjustedPosition, yaw);
			} else {
				item.updateInformation(input, output, speed, position, yaw);
			}
			// Do NOT set lastTicked for existing mid-flight items.
			// Setting it causes a 1-tick advancement pause at every pipe boundary,
			// which is the root cause of the visible hiccup.
		}
		if (items.get(travelId) == null) {
			items.add(item);
		}
		//getPipe().spawnParticle(Particles.OrangeParticle, 1);
	}

	private void sendItemContentRequest(int travelId) {
		MainProxy.sendPacketToServer(PacketHandler.getPacket(PipeContentRequest.class).setInteger(travelId));
	}

	public void sendItem(ItemStack stackToSend) {
		this.injectItem((LPTravelingItem) SimpleServiceLocator.routedItemHelper.createNewTravelItem(stackToSend), Direction.UP);
	}

    @Nullable
	public Level getWorld() {
		return container.getLevel();
	}

	public void onNeighborBlockChange() {}

	public void onBlockPlaced() {}

	public void setTile(LogisticsTileGenericPipe tile) {
		container = tile;
	}

    @Nullable
	public CoreUnroutedPipe getNextPipe(Direction output) {
		BlockEntity tile = container.getTile(output);
		if (tile instanceof LogisticsTileGenericPipe) {
			return ((LogisticsTileGenericPipe) tile).pipe;
		}
		return null;
	}
}
