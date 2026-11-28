package logisticspipes.integrations.mekanism;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.EnumMap;
import java.util.Map;
import javax.annotation.Nullable;

import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import com.google.common.collect.Table;
import mekanism.api.RelativeSide;
import mekanism.common.content.entangloporter.InventoryFrequency;
import mekanism.common.lib.transmitter.TransmissionType;
import mekanism.common.tile.TileEntityQuantumEntangloporter;
import mekanism.common.tile.component.config.ConfigInfo;
import mekanism.common.tile.component.config.DataType;

import logisticspipes.LogisticsPipes;
import logisticspipes.integrations.mekanism.EntangloporterSides.Mode;
import logisticspipes.logisticspipes.IRoutedItem;
import logisticspipes.pipes.PipeItemsBasicLogistics;
import logisticspipes.proxy.specialconnection.LinkDoorConnection;

/**
 * Joins two routing pipes through Mekanism's Quantum Entangloporters, so they route to each other as
 * if they were neighbors, across any distance and between dimensions.
 *
 * <p>All the Entangloporters on a frequency share one item slot, and an item in it can come out of any
 * of them. So a frequency only makes a door when an item put in can come out at one place alone, and
 * only one way. A door is a frequency with:</p>
 *
 * <ul>
 *   <li>exactly two loaded Entangloporters, neither switched off by redstone;</li>
 *   <li>an entrance next to a Basic Logistics Pipe, the only pipe connected to it, with its item side
 *   towards that pipe on input and no item side on output, so nothing ever leaves through it;</li>
 *   <li>an exit next to another Basic Logistics Pipe, the only pipe connected to it, ejecting items,
 *   with its item side towards that pipe on output (not input and output) and no other item side on
 *   output.</li>
 * </ul>
 *
 * <p>Two pipes are linked when each has a door to the other: two frequencies, with an entrance and an
 * exit next to each pipe. Basic Logistics Pipes because they take nothing out of an inventory on their
 * own: a provider pipe next to the exit would offer the items waiting in the slot, an extractor would
 * pull them out ahead of the ejection.</p>
 *
 * <p>The item waits in the slot until the exit ejects it, together with any others of its kind; the
 * far pipe splits what it receives back into the items it was told about.</p>
 */
public class EntangloporterConnection extends LinkDoorConnection {

    @Nullable
    private static final Field ACTIVE_ENTANGLOPORTERS = findActiveEntangloporters();

    @Override
    public boolean isType(BlockEntity tile) {
        return tile instanceof TileEntityQuantumEntangloporter;
    }

    @Nullable
    @Override
    protected Door findDoor(BlockEntity linkBlock) {
        if (!(linkBlock instanceof TileEntityQuantumEntangloporter entrance) || !entrance.canFunction()) {
            return null;
        }
        NearEnd near = nearEnd(entrance);
        if (near == null || !(near.pipe().pipe instanceof PipeItemsBasicLogistics)
            || !EntangloporterSides.isEntrance(itemSides(entrance), near.face())) {
            return null;
        }
        TileEntityQuantumEntangloporter exit = otherEnd(entrance);
        if (exit == null || !exit.canFunction() || exit.getLevel() == null
            || !exit.getLevel().shouldTickBlocksAt(exit.getBlockPos())) {
            return null;
        }
        NearEnd far = nearEnd(exit);
        if (far == null || far.pipe() == near.pipe() || !(far.pipe().pipe instanceof PipeItemsBasicLogistics)
            || !EntangloporterSides.isExit(itemSides(exit), far.face(), isEjectingItems(exit))
            || routingPipeAt(exit.getLevel(), far.pipe().getBlockPos()) == null
            // The exit ejects into the pipe through the pipe's face towards it
            || !far.pipe().isPipeConnectedCached(far.face().getOpposite())) {
            return null;
        }
        return new Door(near.pipe(), far.pipe());
    }

    /**
     * Whether the shared slot has room for all of the item now. It holds one kind of item at a time, so
     * an item of another kind waiting there turns this one away, and it bounces back in its pipe.
     */
    @Override
    protected boolean takesAll(BlockEntity linkBlock, Door door, IRoutedItem item) {
        Level level = linkBlock.getLevel();
        NearEnd near = nearEnd(linkBlock);
        if (level == null || near == null) {
            return false;
        }
        IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, linkBlock.getBlockPos(),
            near.face());
        return handler != null && ItemHandlerHelper.insertItemStacked(handler,
            item.getItemIdentifierStack().makeNormalStack(), true).isEmpty();
    }

    /**
     * The other Entangloporter on the frequency of {@code entrance}, when there are exactly two loaded.
     */
    @Nullable
    private static TileEntityQuantumEntangloporter otherEnd(TileEntityQuantumEntangloporter entrance) {
        InventoryFrequency frequency = entrance.getFreq();
        if (frequency == null || !frequency.isValid() || frequency.isRemoved() || ACTIVE_ENTANGLOPORTERS == null) {
            return null;
        }
        Collection<?> active;
        try {
            active = ((Table<?, ?, ?>) ACTIVE_ENTANGLOPORTERS.get(frequency)).values();
        } catch (ReflectiveOperationException | ClassCastException e) {
            return null;
        }
        if (active.size() != 2 || !active.contains(entrance)) {
            return null;
        }
        for (Object other : active) {
            if (other != entrance && other instanceof TileEntityQuantumEntangloporter exit && !exit.isRemoved()) {
                return exit;
            }
        }
        return null;
    }

    private static Map<Direction, Mode> itemSides(TileEntityQuantumEntangloporter entangloporter) {
        Map<Direction, Mode> sides = new EnumMap<>(Direction.class);
        for (Direction direction : Direction.values()) {
            DataType type = entangloporter.getConfig().getDataType(TransmissionType.ITEM,
                RelativeSide.fromDirections(entangloporter.getDirection(), direction));
            sides.put(direction, mode(type));
        }
        return sides;
    }

    private static Mode mode(@Nullable DataType type) {
        if (type == null) {
            return Mode.NONE;
        }
        return switch (type) {
            case NONE -> Mode.NONE;
            case INPUT, INPUT_1, INPUT_2 -> Mode.INPUT;
            case OUTPUT, OUTPUT_1, OUTPUT_2 -> Mode.OUTPUT;
            default -> Mode.INPUT_OUTPUT;
        };
    }

    private static boolean isEjectingItems(TileEntityQuantumEntangloporter entangloporter) {
        ConfigInfo info = entangloporter.getConfig().getConfig(TransmissionType.ITEM);
        return info != null && entangloporter.getEjector().isEjecting(info, TransmissionType.ITEM);
    }

    /**
     * The table of loaded Entangloporters each frequency keeps, which Mekanism has no getter for; null,
     * and no door anywhere, when it cannot be read.
     */
    @Nullable
    private static Field findActiveEntangloporters() {
        try {
            Field field = InventoryFrequency.class.getDeclaredField("activeQEs");
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException e) {
            LogisticsPipes.LOG.warn("Cannot read Mekanism's Entangloporter frequencies, they will not link pipes", e);
            return null;
        }
    }
}
