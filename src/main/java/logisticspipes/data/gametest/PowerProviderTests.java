package logisticspipes.data.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import logisticspipes.LPConstants;
import logisticspipes.blocks.powertile.LogisticsRFPowerProviderTileEntity;
import logisticspipes.data.gametest.LPTestBlocks.BatteryBlockEntity;
import logisticspipes.pipes.PipeItemsBasicLogistics;
import logisticspipes.world.item.LPItems;
import logisticspipes.world.level.block.LPBlocks;
import logisticspipes.world.level.block.entity.LogisticsPowerJunctionBlockEntity;

/**
 * An RF Power Provider on one pipe, and a pipe with an RF power supplier upgrade beside a machine. The
 * FE reaches the machine only through pipes that let power pass, and only a machine the pipe connects
 * to, one with an inventory. The scenarios of the 26.1 line's {@code FEPowerSupplierTestInstance}.
 */
@GameTestHolder(LPConstants.ID)
@PrefixGameTestTemplate(false)
public final class PowerProviderTests {

    private static final int TIMEOUT = 600;
    private static final BlockPos FIRST = new BlockPos(1, 1, 1);
    /**
     * Beside the pipe: a pipe does not connect to a power provider above or below it.
     */
    private static final BlockPos PROVIDER = FIRST.north();
    private static final BlockPos SECOND = new BlockPos(2, 1, 1);
    private static final int STORED = 100_000;
    /**
     * More than the supplier's buffer holds, so the machine has had a refill from the provider too.
     */
    private static final int DELIVERED = 20_000;

    private PowerProviderTests() {
    }

    /**
     * The pipe with the upgrade is the one on the provider.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void powerToMachine(GameTestHelper helper) {
        supply(helper, true, false, true, true);
    }

    /**
     * The pipe on the provider has a power transportation upgrade, and passes the FE on.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void powerThroughPowerPass(GameTestHelper helper) {
        supply(helper, false, true, true, true);
    }

    /**
     * The pipe on the provider has no upgrade, and the FE stops there.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void powerWithoutPowerPass(GameTestHelper helper) {
        supply(helper, false, false, true, false);
    }

    /**
     * The pipe with the upgrade is on the provider, but beside it is a block with no inventory, which
     * the pipe does not connect to.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void powerNotToBattery(GameTestHelper helper) {
        supply(helper, true, false, false, false);
    }

    private static void supply(GameTestHelper helper, boolean onTheProvider, boolean powerPass, boolean machine,
        boolean reaches) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        helper.setBlock(PROVIDER, LPBlocks.POWER_PROVIDER_RF.get());
        BlockPos supplierPos = onTheProvider ? FIRST : SECOND;
        helper.setBlock(supplierPos.south(), machine ? LPTestBlocks.MACHINE.get() : LPTestBlocks.BATTERY.get());
        var receiver = LPTestHelper.blockEntity(helper, supplierPos.south(), BatteryBlockEntity.class);
        var first = LPTestHelper.placePipe(helper, FIRST, new PipeItemsBasicLogistics(LPItems.PIPE_BASIC.get()));
        var second = LPTestHelper.placePipe(helper, SECOND, new PipeItemsBasicLogistics(LPItems.PIPE_BASIC.get()));
        LPTestHelper.addUpgrade(onTheProvider ? first : second, LPItems.UPGRADE_POWER_RF);
        if (powerPass) {
            LPTestHelper.addUpgrade(first, LPItems.UPGRADE_POWER_TRANSPORTATION);
        }

        int[] charged = {0};
        helper.startSequence()
            .thenWaitUntil(() -> charge(helper, charged))
            .thenWaitUntil(() -> {
                LPTestHelper.assertRouted(first, second);
                LPTestHelper.assertPowered(onTheProvider ? first : second);
            })
            .thenIdle(reaches ? 1 : 100)
            .thenWaitUntil(() -> {
                int got = receiver.energy.getEnergyStored();
                helper.assertTrue(reaches ? got >= DELIVERED : got == 0,
                    "The block beside the supplier has " + got + " FE");
            })
            .thenSucceed();
    }

    /**
     * What a provider holds, taken in through its FE port, is still there after a reload; so is what a
     * power junction holds.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void powerKeptOverReload(GameTestHelper helper) {
        helper.setBlock(PROVIDER, LPBlocks.POWER_PROVIDER_RF.get());
        BlockPos junctionPos = new BlockPos(4, 1, 1);
        helper.setBlock(junctionPos, LPBlocks.POWER_JUNCTION.get());
        var junction = LPTestHelper.blockEntity(helper, junctionPos, LogisticsPowerJunctionBlockEntity.class);
        // Neither empty nor full, so neither a lost value nor a clamped one looks right by accident.
        junction.addEnergy(junction.getMaxStorage() / 3);
        int junctionLevel = junction.getPowerLevel();

        int[] charged = {0};
        helper.startSequence()
            .thenWaitUntil(() -> charge(helper, charged))
            .thenExecuteAfter(2, () -> {
                int before = provider(helper).getDisplayPowerLevel();
                helper.assertTrue(before >= STORED * 0.9 && before <= STORED, "The provider took in " + before);
                LPTestHelper.reload(helper, PROVIDER);
                LPTestHelper.reload(helper, junctionPos);
                helper.assertValueEqual(provider(helper).getDisplayPowerLevel(), before, "FE in the provider");
                helper.assertValueEqual(LPTestHelper.blockEntity(helper, junctionPos,
                    LogisticsPowerJunctionBlockEntity.class).getPowerLevel(), junctionLevel, "power in the junction");
            })
            .thenSucceed();
    }

    private static LogisticsRFPowerProviderTileEntity provider(GameTestHelper helper) {
        return LPTestHelper.blockEntity(helper, PROVIDER, LogisticsRFPowerProviderTileEntity.class);
    }

    /**
     * Puts FE into the provider through its port, a tick's worth at a time as a cable would, and fails
     * until it has had {@link #STORED}.
     */
    private static void charge(GameTestHelper helper, int[] charged) {
        IEnergyStorage port = helper.getLevel().getCapability(Capabilities.EnergyStorage.BLOCK,
            helper.absolutePos(PROVIDER), Direction.UP);
        if (port == null) {
            throw LPTestHelper.failure("The RF Power Provider has no FE port");
        }
        charged[0] += port.receiveEnergy(STORED - charged[0], false);
        if (charged[0] < STORED) {
            throw LPTestHelper.failure("The RF Power Provider has taken %d FE so far", charged[0]);
        }
    }
}
