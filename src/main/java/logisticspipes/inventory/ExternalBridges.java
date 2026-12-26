package logisticspipes.inventory;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.annotation.Nullable;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;

import logisticspipes.pipes.basic.CoreRoutedPipe;
import network.rs485.logisticspipes.connection.Adjacent;
import network.rs485.logisticspipes.connection.NeighborTileEntity;

/**
 * Lets an external storage system ask a Logistics Pipes network for items, or fluids. A requesting pipe next
 * to such a system's access point - a Request Logistics Pipe on an ME Interface - holds a bridge, through
 * which the system sees what the network can supply and makes requests that the pipe then receives
 * and puts into the system.
 *
 * <p>Integrations register a {@link Factory} once their mod is known to be loaded.</p>
 */
public final class ExternalBridges {

    private static final List<Factory> FACTORIES = new CopyOnWriteArrayList<>();

    /**
     * How often a holder looks again at its neighbours and lets its bridges catch up.
     */
    private static final int TICK_INTERVAL = 20;

    private ExternalBridges() {
    }

    public static void register(Factory factory) {
        FACTORIES.add(factory);
    }

    public interface Factory {

        /**
         * A bridge from {@code pipe} into the system behind {@code neighbor}, seen from its side
         * {@code side}, or null when there is no such system there.
         */
        @Nullable
        Bridge create(CoreRoutedPipe pipe, BlockEntity neighbor, Direction side);
    }

    public interface Bridge {

        /**
         * Whether this bridge still leads into {@code neighbor}, the block entity now next to the pipe.
         */
        boolean leadsInto(BlockEntity neighbor);

        /**
         * Catches up with the system and the network. Called on the server thread every
         * {@value #TICK_INTERVAL} ticks.
         */
        void tick();

        /**
         * Withdraws everything the bridge offered the system. The bridge is not used afterwards.
         */
        void dispose();
    }

    /**
     * The bridges of one pipe, one per side at most.
     */
    public static final class Holder {

        private final Map<Direction, Bridge> bridges = new EnumMap<>(Direction.class);

        /**
         * Called every tick by the pipe on the server.
         */
        public void tick(CoreRoutedPipe pipe) {
            if (FACTORIES.isEmpty() || !pipe.isNthTick(TICK_INTERVAL)) {
                return;
            }
            Map<Direction, BlockEntity> neighbors = new EnumMap<>(Direction.class);
            Adjacent adjacent = pipe.getAvailableAdjacent();
            for (NeighborTileEntity<BlockEntity> neighbor : pipe.isFluidPipe() ? adjacent.fluidTanks()
                : adjacent.inventories()) {
                neighbors.put(neighbor.getDirection(), neighbor.getTileEntity());
            }
            for (Direction direction : Direction.values()) {
                BlockEntity neighbor = neighbors.get(direction);
                Bridge bridge = bridges.get(direction);
                if (bridge != null && (neighbor == null || neighbor.isRemoved() || !bridge.leadsInto(neighbor))) {
                    bridge.dispose();
                    bridges.remove(direction);
                    bridge = null;
                }
                if (bridge == null && neighbor != null && !neighbor.isRemoved()) {
                    bridge = create(pipe, neighbor, direction.getOpposite());
                    if (bridge != null) {
                        bridges.put(direction, bridge);
                    }
                }
                if (bridge != null) {
                    bridge.tick();
                }
            }
        }

        @Nullable
        private static Bridge create(CoreRoutedPipe pipe, BlockEntity neighbor, Direction side) {
            for (Factory factory : FACTORIES) {
                Bridge bridge = factory.create(pipe, neighbor, side);
                if (bridge != null) {
                    return bridge;
                }
            }
            return null;
        }

        /**
         * Withdraws every bridge; called when the pipe goes away or its chunk unloads.
         */
        public void dispose() {
            bridges.values().forEach(Bridge::dispose);
            bridges.clear();
        }
    }
}
