package logisticspipes.proxy.specialconnection;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import javax.annotation.Nullable;

import logisticspipes.pipes.basic.CoreRoutedPipe;
import logisticspipes.pipes.basic.LogisticsTileGenericPipe;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Remembers the links a special tile connection has handed to the path finder, and has the pipes at
 * both ends look at their neighbors again as soon as a link changes.
 *
 * <p>A router only asks for its special connections when it rechecks its neighbors. A change next to
 * it makes it recheck, but a change at the far end of a link does not: the far block breaking, its
 * chunk unloading or a binding changing over there would go unnoticed until the next full refresh,
 * half a minute later by default, and the router would keep sending items into a link that no longer
 * leads anywhere. So every link found is checked again every {@value #CHECK_INTERVAL} ticks, and both
 * of its ends recheck when it no longer holds.</p>
 *
 * <p>A link that appears tells its far pipe too, so the far router picks up its half of the link right
 * away instead of at its next refresh.</p>
 */
public final class LinkWatcher {

	private static final int CHECK_INTERVAL = 10;

	private final Function<BlockEntity, Link> resolver;
	/** The link through each block, as last found; server thread only, but cheap to keep safe. */
	private final Map<BlockEntity, Link> links = new ConcurrentHashMap<>();
	private int ticks;

	private LinkWatcher(Function<BlockEntity, Link> resolver) {
		this.resolver = resolver;
	}

	/**
	 * A watcher that finds the link through a block with {@code resolver}, registered for the server
	 * ticks it checks its links on.
	 *
	 * @param resolver the link through a block, or null when that block makes none right now
	 */
	public static LinkWatcher start(Function<BlockEntity, Link> resolver) {
		LinkWatcher watcher = new LinkWatcher(resolver);
		NeoForge.EVENT_BUS.register(watcher);
		return watcher;
	}

	/**
	 * The link through {@code linkBlock} now, or null when there is none. Meant to be called when the
	 * path finder asks for the connections of {@code linkBlock}: the link found is the one watched
	 * from here on.
	 */
	@Nullable
	public Link resolve(BlockEntity linkBlock) {
		Link link = resolver.apply(linkBlock);
		Link previous = link == null ? links.remove(linkBlock) : links.put(linkBlock, link);
		if (!Objects.equals(link, previous)) {
			if (previous != null) {
				recheck(previous);
			}
			if (link != null) {
				recheck(link.far());
			}
		}
		return link;
	}

	@SubscribeEvent
	public void onServerTick(ServerTickEvent.Post event) {
		if (++ticks < CHECK_INTERVAL || links.isEmpty()) {
			return;
		}
		ticks = 0;
		links.forEach((linkBlock, link) -> {
			if (linkBlock.isRemoved() || !link.equals(resolver.apply(linkBlock))) {
				// Dropped rather than updated: the near pipe asks again, which records what is there now.
				links.remove(linkBlock, link);
				recheck(link);
			}
		});
	}

	@SubscribeEvent
	public void onServerStopping(ServerStoppingEvent event) {
		links.clear();
	}

	private static void recheck(Link link) {
		recheck(link.near());
		recheck(link.far());
	}

	private static void recheck(LogisticsTileGenericPipe pipe) {
		if (!pipe.isRemoved() && pipe.pipe instanceof CoreRoutedPipe) {
			pipe.scheduleNeighborChange();
		}
	}

	/**
	 * Two routing pipes joined through a link block: the one next to it, and the one items put into it
	 * come out at. Pipes compare by identity, so a pipe that is reloaded makes a new link.
	 */
	public record Link(LogisticsTileGenericPipe near, LogisticsTileGenericPipe far) {
	}
}
