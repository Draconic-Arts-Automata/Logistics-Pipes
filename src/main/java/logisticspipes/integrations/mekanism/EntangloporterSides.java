package logisticspipes.integrations.mekanism;

import java.util.Map;

import net.minecraft.core.Direction;

/**
 * The item side configuration a Quantum Entangloporter needs to be one end of a door, kept apart from
 * Mekanism's types so the rules can be tested on their own.
 *
 * <p>All the Entangloporters on a frequency share one item slot, and each of them ejects from it on
 * its own. A door therefore needs an entrance that never gives an item out and an exit that gives
 * items out to its pipe alone: otherwise an item could come back out where it went in, or anywhere
 * else.</p>
 */
public final class EntangloporterSides {

    private EntangloporterSides() {
    }

    /**
     * Whether an Entangloporter with these item sides is the entrance of a door: it takes items in on
     * {@code pipeFace}, the face towards its pipe, and gives items out on no face at all.
     *
     * @param sides the item mode of each face; a face left out is off
     */
    public static boolean isEntrance(Map<Direction, Mode> sides, Direction pipeFace) {
        if (!sides.getOrDefault(pipeFace, Mode.NONE).canInput()) {
            return false;
        }
        return sides.values().stream().noneMatch(Mode::canOutput);
    }

    /**
     * Whether an Entangloporter with these item sides is the exit of a door: it ejects items, its one
     * face that gives items out is {@code pipeFace}, the face towards its pipe, and that face takes
     * nothing in, so the pipe cannot put items back.
     *
     * @param sides the item mode of each face; a face left out is off
     */
    public static boolean isExit(Map<Direction, Mode> sides, Direction pipeFace, boolean ejecting) {
        if (!ejecting || sides.getOrDefault(pipeFace, Mode.NONE) != Mode.OUTPUT) {
            return false;
        }
        for (Map.Entry<Direction, Mode> side : sides.entrySet()) {
            if (side.getKey() != pipeFace && side.getValue().canOutput()) {
                return false;
            }
        }
        return true;
    }

    /**
     * What a face does with items. Anything Mekanism has that is not plainly one of the first three
     * counts as {@link #INPUT_OUTPUT}, which no rule accepts where it matters.
     */
    public enum Mode {
        NONE,
        INPUT,
        OUTPUT,
        INPUT_OUTPUT;

        public boolean canInput() {
            return this == INPUT || this == INPUT_OUTPUT;
        }

        public boolean canOutput() {
            return this == OUTPUT || this == INPUT_OUTPUT;
        }
    }
}
