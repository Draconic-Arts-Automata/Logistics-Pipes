package logisticspipes.integrations.ae2;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import javax.annotation.Nullable;

import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;

import logisticspipes.interfaces.routing.IRequestFluid;
import logisticspipes.interfaces.routing.IRequestItems;
import logisticspipes.inventory.ExternalBridges;
import logisticspipes.inventory.SharedStorage;
import logisticspipes.pipes.basic.CoreRoutedPipe;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.request.RequestTree;
import logisticspipes.routing.ExitRoute;
import logisticspipes.routing.IRouter;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.item.ItemIdentifier;
import logisticspipes.utils.item.ItemIdentifierStack;

/**
 * Lets an AE2 network ask a Logistics Pipes network for items, through a Request Logistics Pipe on
 * one of its ME Interfaces, and for fluids and chemicals through a Fluid Request Pipe. Below, "item" is
 * either: a fluid is named by its container.
 *
 * <p>Everything the Logistics Pipes network can supply - what its providers hold and what it can
 * craft - is offered to the AE2 network as an emitable item, the way a level emitter with a crafting
 * card offers what a machine behind it makes: AE2 shows it as craftable and plans jobs with it. When
 * a job needs some, AE2 says it is requesting it; the bridge then requests that many from the
 * Logistics Pipes network with the pipe as the destination, and the pipe puts them into the ME
 * Interface, which hands them to the waiting job.</p>
 *
 * <p>What the Logistics Pipes network has only from this same AE2 network - its stock, through a
 * provider pipe on another of its interfaces, or its own crafting - is left out, so the AE2 network is
 * never offered back what it has, and a request for an item never goes back to the network asking for
 * it. Crafting in the other direction keeps clear of what a network offers itself, see
 * {@link AECrafter}.</p>
 */
final class AEBridge implements ExternalBridges.Bridge, ICraftingProvider {

    static final ExternalBridges.Factory FACTORY = (pipe, neighbor, side) ->
        (pipe instanceof IRequestItems || pipe instanceof IRequestFluid)
            && AE2Networks.findStorage(neighbor, side) != null ? new AEBridge(pipe, neighbor, side) : null;

    /**
     * How often the offer is worked out again. Working it out walks the whole network, so not too
     * often; AE2 only hears of it when it changed.
     */
    private static final long REFRESH_TICKS = 100;

    /**
     * How long a request may go without anything arriving before it is made again, in case what was
     * sent went missing.
     */
    private static final long STALL_TICKS = 1200;

    /** The bridges on each AE2 network, in the order they joined it. */
    private static final Map<IGrid, Set<AEBridge>> BRIDGES = new WeakHashMap<>();

    private final CoreRoutedPipe pipe;
    private final BlockEntity neighbor;
    private final Direction side;

    /** The AE2 network items are offered to, or null while there is none behind the interface. */
    @Nullable
    private IGrid grid;
    private Set<AEKey> offered = Set.of();
    /** Game time of the next refresh; 0 to refresh at the next tick. */
    private long nextRefresh;
    /** What has been requested for the AE2 network and not arrived yet, by item. */
    private final Map<AEKey, InFlight> inFlight = new HashMap<>();
    private boolean disposed;

    private AEBridge(CoreRoutedPipe pipe, BlockEntity neighbor, Direction side) {
        this.pipe = pipe;
        this.neighbor = neighbor;
        this.side = side;
    }

    /* Who offers what */

    /**
     * The routers of the bridges that offer {@code key} to {@code grid}.
     */
    static synchronized Set<Integer> offeringRouters(IGrid grid, AEKey key) {
        Set<Integer> routers = new HashSet<>();
        for (AEBridge bridge : BRIDGES.getOrDefault(grid, Set.of())) {
            if (bridge.offered.contains(key)) {
                routers.add(bridge.pipe.getRouter().getSimpleID());
            }
        }
        return routers;
    }

    /**
     * Everything the bridges on {@code grid} offer it.
     */
    static synchronized Set<AEKey> offeredTo(IGrid grid) {
        Set<AEKey> keys = new HashSet<>();
        for (AEBridge bridge : BRIDGES.getOrDefault(grid, Set.of())) {
            keys.addAll(bridge.offered);
        }
        return keys;
    }

    /**
     * Whether this bridge is the one that answers the AE2 network's requests for {@code key}: the
     * first on the network that offers it, so that two bridges never both send what was asked once.
     */
    private synchronized boolean answers(IGrid grid, AEKey key) {
        for (AEBridge bridge : BRIDGES.getOrDefault(grid, Set.of())) {
            if (bridge.offered.contains(key)) {
                return bridge == this;
            }
        }
        return false;
    }

    private static synchronized void join(IGrid grid, AEBridge bridge) {
        BRIDGES.computeIfAbsent(grid, g -> new LinkedHashSet<>()).add(bridge);
    }

    private static synchronized void leave(IGrid grid, AEBridge bridge) {
        Set<AEBridge> bridges = BRIDGES.get(grid);
        if (bridges != null) {
            bridges.remove(bridge);
            if (bridges.isEmpty()) {
                BRIDGES.remove(grid);
            }
        }
    }

    /* Bridge */

    @Override
    public boolean leadsInto(BlockEntity neighbor) {
        return neighbor == this.neighbor;
    }

    @Override
    public void tick() {
        if (disposed) {
            return;
        }
        IGrid current = AE2Networks.findActiveGrid(neighbor, side);
        if (current != grid) {
            detach();
            if (current != null) {
                grid = current;
                join(current, this);
                current.getCraftingService().addGlobalCraftingProvider(this);
            }
        }
        Level level = pipe.getWorld();
        IGrid grid = this.grid;
        if (grid == null || level == null) {
            return;
        }
        long now = level.getGameTime();
        if (now >= nextRefresh || nextRefresh - now > REFRESH_TICKS) {
            nextRefresh = now + REFRESH_TICKS;
            refresh(grid);
        }
        answerRequests(grid, now);
    }

    /**
     * Works out what the network can supply now, and tells the AE2 network when that changed.
     */
    private void refresh(IGrid grid) {
        IRouter router = pipe.getRouter();
        Set<ItemIdentifier> supplied = SharedStorage.withExcluded(grid, null, () -> {
            List<ExitRoute> routes = router.getIRoutersByCost();
            Set<ItemIdentifier> items = new HashSet<>();
            if (pipe instanceof IRequestFluid) {
                SimpleServiceLocator.logisticsFluidManager.getAvailableFluid(routes)
                    .forEach(fluid -> items.add(fluid.getFluid().getItemIdentifier()));
                SimpleServiceLocator.logisticsFluidManager.getCraftableFluids(routes)
                    .forEach(fluid -> items.add(fluid.getItemIdentifier()));
            } else {
                items.addAll(SimpleServiceLocator.logisticsManager.getAvailableItems(routes).keySet());
                items.addAll(SimpleServiceLocator.logisticsManager.getCraftableItems(routes));
                // A container stands for the fluid in it, which is for a fluid request pipe to offer.
                items.removeIf(ItemIdentifier::isFluidContainer);
            }
            return items;
        });
        Set<AEKey> keys = new HashSet<>();
        for (ItemIdentifier item : supplied) {
            AEKey key = AEKeys.craftable(item);
            if (key != null) {
                keys.add(key);
            }
        }
        if (keys.equals(offered)) {
            return;
        }
        synchronized (AEBridge.class) {
            offered = Set.copyOf(keys);
        }
        grid.getCraftingService().refreshGlobalCraftingProvider(this);
    }

    /**
     * Requests from the Logistics Pipes network what the AE2 network's jobs are waiting for and has
     * not been requested yet.
     */
    private void answerRequests(IGrid grid, long now) {
        ICraftingService crafting = grid.getCraftingService();
        inFlight.keySet().removeIf(key -> crafting.getRequestedAmount(key) <= 0);
        for (AEKey key : offered) {
            long requested = crafting.getRequestedAmount(key);
            ItemIdentifier item = requested <= 0 ? null : AEKeys.itemOf(key);
            if (item == null || !answers(grid, key)) {
                continue;
            }
            InFlight sent = inFlight.computeIfAbsent(key, k -> new InFlight());
            // What arrived is no longer requested.
            if (requested != sent.lastRequested) {
                sent.lastRequested = requested;
                sent.since = now;
            } else if (sent.amount > 0 && now - sent.since > STALL_TICKS) {
                sent.amount = 0; // nothing arrived for a long while: ask again
                sent.since = now;
            }
            sent.amount = Math.min(sent.amount, requested);
            long missing = requested - sent.amount;
            if (missing <= 0) {
                continue;
            }
            int amount = (int) Math.min(missing, Integer.MAX_VALUE);
            // The AE2 network asks because it has none and cannot make it: leave it out for this
            // item, or the request would go straight back to it.
            sent.amount += SharedStorage.withExcluded(grid, item, () -> request(item, amount));
        }
    }

    /**
     * Requests as much of {@code amount} as there is, and returns how much that is.
     */
    private int request(ItemIdentifier item, int amount) {
        if (pipe instanceof IRequestFluid destination) {
            return RequestTree.requestFluidPartial(FluidIdentifier.get(item), amount, destination, null);
        }
        return RequestTree.request(new ItemIdentifierStack(item, amount), (IRequestItems) pipe, null, true,
            false, false, false, RequestTree.defaultRequestFlags, null);
    }

    private void detach() {
        IGrid previous = grid;
        grid = null;
        synchronized (AEBridge.class) {
            offered = Set.of();
        }
        inFlight.clear();
        nextRefresh = 0;
        if (previous != null) {
            leave(previous, this);
            previous.getCraftingService().removeGlobalCraftingProvider(this);
        }
    }

    @Override
    public void dispose() {
        disposed = true;
        detach();
    }

    /* ICraftingProvider */

    @Override
    public Set<AEKey> getEmitableItems() {
        return offered;
    }

    @Override
    public List<IPatternDetails> getAvailablePatterns() {
        return List.of();
    }

    @Override
    public boolean pushPattern(IPatternDetails patternDetails, KeyCounter[] inputHolder) {
        return false;
    }

    @Override
    public boolean isBusy() {
        return disposed;
    }

    /** Requested for the AE2 network and not arrived yet. */
    private static final class InFlight {

        long amount;
        long lastRequested;
        long since;
    }
}
