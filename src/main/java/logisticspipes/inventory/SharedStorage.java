package logisticspipes.inventory;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import javax.annotation.Nullable;

import logisticspipes.routing.ExitRoute;
import logisticspipes.routing.IRouter;
import logisticspipes.utils.item.ItemIdentifier;

/**
 * Rules for inventories that are views of one shared store (see
 * {@link IInventoryUtil#getSharedStorageKey()}), such as the ME Interfaces of one AE2 network.
 *
 * <p>Two things go wrong with such a store unless they are ruled out:</p>
 * <ul>
 *   <li><b>Counted twice.</b> Two providers of one network facing two interfaces of the same AE2
 *   network would each offer everything in it. Only one of them, the reader, offers the store: of
 *   the providers of one network facing it, the one whose router has the lowest id.</li>
 *   <li><b>Fed back into itself.</b> When an external system asks the network for something, the
 *   network must not hand the request straight back to that system - ask it for the very item it
 *   lacks, or offer it its own stock. {@link #withExcluded} marks the store the request comes from
 *   while the request is worked out.</li>
 * </ul>
 */
public final class SharedStorage {

    /**
     * How long a provider counts as facing a store after it last said so. Providers say so every
     * tick, so this only has to outlast a missed tick or two.
     */
    private static final long STALE_TICKS = 40;

    /**
     * What a provider reads from a store. One store can hold several kinds, each read by providers of
     * its own: a fluid provider must not keep the item providers from offering the items.
     */
    public enum Kind {
        ITEMS,
        FLUIDS
    }

    /**
     * For each kind: store -> router simple id -> game time the router last faced it. Weak, so a store
     * that is gone (an AE2 grid that was split or unloaded) drops out by itself.
     */
    private static final Map<Kind, Map<Object, Map<Integer, Long>>> FACING = new EnumMap<>(Kind.class);

    static {
        for (Kind kind : Kind.values()) {
            FACING.put(kind, new WeakHashMap<>());
        }
    }

    private static final ThreadLocal<Exclusion> EXCLUDED = new ThreadLocal<>();

    private SharedStorage() {
    }

    /**
     * Records that the item provider with {@code router} faces {@code key} now.
     */
    public static void touch(Object key, IRouter router, long gameTime) {
        touch(Kind.ITEMS, key, router, gameTime);
    }

    /**
     * Records that the provider of {@code kind} with {@code router} faces {@code key} now.
     */
    public static synchronized void touch(Kind kind, Object key, IRouter router, long gameTime) {
        FACING.get(kind).computeIfAbsent(key, k -> new HashMap<>()).put(router.getSimpleID(), gameTime);
    }

    /**
     * Whether the item provider with {@code router} is the one of its network that offers {@code key}.
     */
    public static boolean isReader(Object key, IRouter router, long gameTime) {
        return isReader(Kind.ITEMS, key, router, gameTime);
    }

    /**
     * Whether the provider of {@code kind} with {@code router} is the one of its network that offers
     * {@code key}: no such provider with a lower router id that faces the same store is reachable from
     * it.
     */
    public static synchronized boolean isReader(Kind kind, Object key, IRouter router, long gameTime) {
        Map<Integer, Long> facing = FACING.get(kind).computeIfAbsent(key, k -> new HashMap<>());
        int self = router.getSimpleID();
        facing.put(self, gameTime);
        List<List<ExitRoute>> routes = router.getRouteTable();
        for (Iterator<Map.Entry<Integer, Long>> it = facing.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Integer, Long> entry = it.next();
            long age = gameTime - entry.getValue();
            if (age > STALE_TICKS || age < 0) {
                it.remove();
                continue;
            }
            int other = entry.getKey();
            if (other < self && reaches(routes, other)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether an item provider of the network of {@code router} faces {@code key} now, so that the network
     * reads that store directly.
     */
    public static synchronized boolean isFacedInNetwork(Object key, IRouter router, long gameTime) {
        Map<Integer, Long> facing = FACING.get(Kind.ITEMS).get(key);
        if (facing == null) {
            return false;
        }
        for (Map.Entry<Integer, Long> entry : facing.entrySet()) {
            long age = gameTime - entry.getValue();
            if (age >= 0 && age <= STALE_TICKS && reaches(router, entry.getKey())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the router with simple id {@code routerId} is {@code router} itself or in its network.
     */
    public static boolean reaches(IRouter router, int routerId) {
        return routerId == router.getSimpleID() || reaches(router.getRouteTable(), routerId);
    }

    private static boolean reaches(List<List<ExitRoute>> routes, int routerId) {
        if (routerId < 0 || routerId >= routes.size()) {
            return false;
        }
        List<ExitRoute> exits = routes.get(routerId);
        return exits != null && !exits.isEmpty();
    }

    /**
     * Works out {@code action} with the store {@code key} left out: for {@code item} only, or for
     * everything when {@code item} is null.
     */
    public static <T> T withExcluded(Object key, @Nullable ItemIdentifier item, Supplier<T> action) {
        Exclusion previous = EXCLUDED.get();
        EXCLUDED.set(new Exclusion(key, item));
        try {
            return action.get();
        } finally {
            EXCLUDED.set(previous);
        }
    }

    /**
     * Whether the store {@code key} is left out for {@code item} by the request being worked out
     * on this thread. With {@code item} null, whether it is left out for everything.
     */
    public static boolean isExcluded(@Nullable Object key, @Nullable ItemIdentifier item) {
        Exclusion exclusion = EXCLUDED.get();
        if (exclusion == null || key == null || !exclusion.key().equals(key)) {
            return false;
        }
        if (exclusion.item() == null) {
            return true;
        }
        return item != null && exclusion.item().equals(item);
    }

    /**
     * The store an external system's request comes from, while that request is worked out.
     */
    private record Exclusion(Object key, @Nullable ItemIdentifier item) {
    }
}
