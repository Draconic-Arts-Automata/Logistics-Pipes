package logisticspipes.integrations.mekanism

import logisticspipes.integrations.mekanism.EntangloporterSides.Mode
import net.minecraft.core.Direction
import java.util.EnumMap
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pins the side rules that keep an item put into an Entangloporter door coming out at one place only.
 */
class EntangloporterSidesTest {

    private fun sides(vararg modes: Pair<Direction, Mode>): Map<Direction, Mode> {
        val map = EnumMap<Direction, Mode>(Direction::class.java)
        Direction.entries.forEach { map[it] = Mode.NONE }
        modes.forEach { (direction, mode) -> map[direction] = mode }
        return map
    }

    @Test
    fun `an entrance takes items in towards its pipe`() {
        assertTrue(EntangloporterSides.isEntrance(sides(Direction.WEST to Mode.INPUT), Direction.WEST))
        assertTrue(EntangloporterSides.isEntrance(sides(Direction.WEST to Mode.INPUT, Direction.UP to Mode.INPUT), Direction.WEST))
    }

    @Test
    fun `an entrance gives nothing out anywhere`() {
        assertFalse(EntangloporterSides.isEntrance(sides(Direction.WEST to Mode.INPUT_OUTPUT), Direction.WEST))
        assertFalse(EntangloporterSides.isEntrance(sides(Direction.WEST to Mode.INPUT, Direction.UP to Mode.OUTPUT), Direction.WEST))
        assertFalse(EntangloporterSides.isEntrance(sides(Direction.WEST to Mode.INPUT, Direction.UP to Mode.INPUT_OUTPUT), Direction.WEST))
    }

    @Test
    fun `an entrance must take items in from its pipe`() {
        assertFalse(EntangloporterSides.isEntrance(sides(Direction.UP to Mode.INPUT), Direction.WEST))
        assertFalse(EntangloporterSides.isEntrance(sides(), Direction.WEST))
        assertFalse(EntangloporterSides.isEntrance(emptyMap(), Direction.WEST))
    }

    @Test
    fun `an exit ejects to its pipe alone`() {
        assertTrue(EntangloporterSides.isExit(sides(Direction.EAST to Mode.OUTPUT), Direction.EAST, true))
        assertTrue(EntangloporterSides.isExit(sides(Direction.EAST to Mode.OUTPUT, Direction.UP to Mode.INPUT), Direction.EAST, true))
        assertFalse(EntangloporterSides.isExit(sides(Direction.EAST to Mode.OUTPUT, Direction.UP to Mode.OUTPUT), Direction.EAST, true))
        assertFalse(EntangloporterSides.isExit(sides(Direction.EAST to Mode.OUTPUT, Direction.UP to Mode.INPUT_OUTPUT), Direction.EAST, true))
    }

    @Test
    fun `an exit must eject and take nothing back from its pipe`() {
        assertFalse(EntangloporterSides.isExit(sides(Direction.EAST to Mode.OUTPUT), Direction.EAST, false))
        assertFalse(EntangloporterSides.isExit(sides(Direction.EAST to Mode.INPUT_OUTPUT), Direction.EAST, true))
        assertFalse(EntangloporterSides.isExit(sides(Direction.EAST to Mode.INPUT), Direction.EAST, true))
        assertFalse(EntangloporterSides.isExit(sides(Direction.WEST to Mode.OUTPUT), Direction.EAST, true))
    }
}
