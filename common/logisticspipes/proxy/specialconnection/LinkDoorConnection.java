package logisticspipes.proxy.specialconnection;

import java.util.Collection;
import java.util.List;
import javax.annotation.Nullable;

import logisticspipes.interfaces.routing.ISpecialTileConnection;
import logisticspipes.logisticspipes.IRoutedItem;
import logisticspipes.pipes.basic.CoreRoutedPipe;
import logisticspipes.pipes.basic.LogisticsTileGenericPipe;
import logisticspipes.proxy.specialconnection.LinkWatcher.Link;
import logisticspipes.utils.item.ItemIdentifierStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Joins two routing pipes through link blocks from another mod, so they route to each other as if they
 * were neighbors, across any distance and between dimensions.
 *
 * <p>The building block is a door: a link block next to a routing pipe that sends everything that pipe
 * puts into it on to one other routing pipe, and nowhere else. A door only goes one way, so two pipes
 * are linked when each has a door to the other; the rules hold for both ends alike, and the link
 * always works both ways, as a pipe connection does.</p>
 *
 * <p>An item leaves the near pipe into its door like into any other inventory and comes out of the far
 * pipe as a fresh, unrouted item. {@link #transmit} hands its routing information ahead to the far
 * pipe, which gives it back to the item when it arrives.</p>
 *
 * <p>The far end can change without the near pipe noticing; the {@link LinkWatcher} has both pipes
 * recheck within half a second when it does. An item already on its way into a link that is gone takes
 * whatever way the block still leads: through a door that still holds it keeps its routing information,
 * otherwise LP handles it as for any broken route.</p>
 */
public abstract class LinkDoorConnection implements ISpecialTileConnection {

	private final LinkWatcher watcher = LinkWatcher.start(this::findLink);

	/**
	 * The door through {@code linkBlock}, or null when it is none right now.
	 */
	@Nullable
	protected abstract Door findDoor(BlockEntity linkBlock);

	/**
	 * Whether {@code door} takes all of {@code item} in now, so that all of it comes out at the far
	 * pipe. Doors that take whatever they are given need not check.
	 */
	protected boolean takesAll(BlockEntity linkBlock, Door door, IRoutedItem item) {
		return true;
	}

	@Override
	public boolean init() {
		return true;
	}

	@Override
	public Collection<BlockEntity> getConnections(BlockEntity tile) {
		if (tile.getLevel() == null || tile.getLevel().isClientSide()) {
			return List.of();
		}
		Link link = watcher.resolve(tile);
		return link == null ? List.of() : List.of(link.far());
	}

	@Override
	public boolean needsInformationTransition() {
		return true;
	}

	/**
	 * Queues the item's routing information at the pipe it is about to come out at. Only the door counts
	 * here, not whether the link still holds both ways: an item that will land in a routing pipe is
	 * better off there with its destination than without. One delivered to the pipe next to the door
	 * keeps nothing, or the far pipe would send it straight back.
	 */
	@Override
	public void transmit(BlockEntity tile, IRoutedItem arrivingItem) {
		if (arrivingItem.getArrived() || tile.getLevel() == null || tile.getLevel().isClientSide()) {
			return;
		}
		Door door = findDoor(tile);
		if (door != null && door.far().pipe instanceof CoreRoutedPipe routedPipe && takesAll(tile, door, arrivingItem)) {
			routedPipe.queueUnroutedItemInformation(new ItemIdentifierStack(arrivingItem.getItemIdentifierStack()), arrivingItem.getInfo());
		}
	}

	/**
	 * The link through {@code linkBlock}: its door, when the far pipe has a door back to the near one.
	 */
	@Nullable
	private Link findLink(BlockEntity linkBlock) {
		Door door = linkBlock.isRemoved() ? null : findDoor(linkBlock);
		if (door == null) {
			return null;
		}
		Level farLevel = door.far().getLevel();
		if (farLevel == null) {
			return null;
		}
		for (Direction direction : Direction.values()) {
			BlockPos pos = door.far().getBlockPos().relative(direction);
			if (!farLevel.isLoaded(pos)) {
				continue;
			}
			BlockEntity back = farLevel.getBlockEntity(pos);
			if (back != null && back != linkBlock && !back.isRemoved() && isType(back)) {
				Door backDoor = findDoor(back);
				if (backDoor != null && backDoor.near() == door.far() && backDoor.far() == door.near()) {
					return new Link(door.near(), door.far());
				}
			}
		}
		return null;
	}

	/**
	 * The one pipe next to {@code linkBlock} and connected to it, with the face of {@code linkBlock} it
	 * touches; null when there is no such pipe, more than one, or one that is not a plain routing pipe
	 * or would put items in through another face because of a sneaky upgrade. Never loads a chunk.
	 */
	@Nullable
	protected static NearEnd nearEnd(BlockEntity linkBlock) {
		Level level = linkBlock.getLevel();
		if (level == null) {
			return null;
		}
		NearEnd found = null;
		for (Direction direction : Direction.values()) {
			BlockPos pos = linkBlock.getBlockPos().relative(direction);
			if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof LogisticsTileGenericPipe pipe
					&& pipe.canConnect(linkBlock, direction.getOpposite(), false)) {
				if (found != null) {
					return null;
				}
				found = new NearEnd(pipe, direction);
			}
		}
		if (found == null || !isPlainRoutingPipe(found.pipe())) {
			return null;
		}
		CoreRoutedPipe routedPipe = (CoreRoutedPipe) found.pipe().pipe;
		if (routedPipe.getOriginalUpgradeManager().hasSneakyUpgrade() || routedPipe.getUpgradeManager().hasCombinedSneakyUpgrade()) {
			return null;
		}
		return found;
	}

	/**
	 * The routing pipe at {@code pos}, when it is loaded and ticking; null otherwise. Never loads a chunk.
	 */
	@Nullable
	protected static LogisticsTileGenericPipe routingPipeAt(@Nullable Level level, BlockPos pos) {
		if (level == null || !level.isLoaded(pos) || !level.shouldTickBlocksAt(pos)) {
			return null;
		}
		if (level.getBlockEntity(pos) instanceof LogisticsTileGenericPipe pipe && !pipe.isRemoved() && isPlainRoutingPipe(pipe)) {
			return pipe;
		}
		return null;
	}

	private static boolean isPlainRoutingPipe(LogisticsTileGenericPipe pipe) {
		return pipe.pipe instanceof CoreRoutedPipe && !pipe.isFluidPipe();
	}

	/**
	 * A one-way door: what {@code near} puts into the link block comes out at {@code far}, and only there.
	 */
	public record Door(LogisticsTileGenericPipe near, LogisticsTileGenericPipe far) {
	}

	/**
	 * A pipe next to a link block, and the face of the block it touches, which is the face the pipe puts
	 * items in at.
	 */
	public record NearEnd(LogisticsTileGenericPipe pipe, Direction face) {
	}
}
