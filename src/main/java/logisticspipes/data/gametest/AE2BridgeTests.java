package logisticspipes.data.gametest;

import java.util.concurrent.Future;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;

import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.security.IActionSource;
import appeng.api.parts.PartHelper;
import appeng.api.stacks.AEItemKey;
import appeng.api.util.AEColor;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import appeng.core.definitions.AEParts;

import logisticspipes.LPConstants;
import logisticspipes.integrations.ae2.AE2Networks;
import logisticspipes.pipes.PipeItemsBasicLogistics;
import logisticspipes.pipes.PipeItemsCraftingLogistics;
import logisticspipes.pipes.PipeItemsProviderLogistics;
import logisticspipes.pipes.PipeItemsRequestLogistics;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.utils.item.ItemIdentifier;
import logisticspipes.world.item.LPItems;
import logisticspipes.world.level.block.LPBlocks;
import logisticspipes.world.level.block.entity.LogisticsCraftingTableBlockEntity;

/**
 * Logistics Pipes and Applied Energistics 2 asking each other for items: a request pipe on an ME
 * Interface lets the AE2 network order what the Logistics Pipes network can supply, a provider pipe on
 * one lets the Logistics Pipes network take from the AE2 network, and neither hands a request back to
 * the one that asked or counts a store twice.
 *
 * <p>This class touches AE2, so it carries no {@code @GameTestHolder}, which would have NeoForge load
 * it whether AE2 is there or not: {@link LPGameTests} registers it only when AE2 is loaded. The same
 * seven scenarios as the 26.1 line's {@code AE2BridgeTests}.</p>
 */
@PrefixGameTestTemplate(false)
public final class AE2BridgeTests {

    private static final int TIMEOUT = 1200;

    private AE2BridgeTests() {
    }

    /**
     * An AE2 crafting job for cobblestone the AE2 network does not have is filled from a Logistics
     * Pipes provider, through the request pipe on its interface.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void ae2OrdersFromLp(GameTestHelper helper) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        LPTestHelper.placePipe(helper, new BlockPos(1, 1, 1), new PipeItemsBasicLogistics(LPItems.PIPE_BASIC.get()));
        var lpBarrel = LPTestHelper.placeBarrel(helper, new BlockPos(2, 1, 2), new ItemStack(Items.COBBLESTONE, 64));
        LPTestHelper.placePipe(helper, new BlockPos(2, 1, 1),
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        LPTestHelper.placePipe(helper, new BlockPos(3, 1, 1),
            new PipeItemsRequestLogistics(LPItems.PIPE_REQUEST.get()));
        BlockPos meInterface = new BlockPos(4, 1, 1);
        placeMeNetwork(helper, meInterface, new BlockPos(5, 1, 1), new BlockPos(6, 1, 1));

        Future<ICraftingPlan>[] plan = newPlanHolder();
        helper.startSequence()
            .thenWaitUntil(() -> assertCraftable(helper, meInterface, Items.COBBLESTONE, true))
            .thenExecute(() -> plan[0] = beginCrafting(helper, meInterface, Items.COBBLESTONE, 16))
            .thenWaitUntil(() -> helper.assertTrue(plan[0].isDone(), "AE2 is still calculating"))
            .thenExecute(() -> submit(helper, meInterface, plan[0]))
            .thenWaitUntil(() -> assertAeCount(helper, meInterface, Items.COBBLESTONE, 16))
            .thenExecute(() -> LPTestHelper.assertCount(lpBarrel, Items.COBBLESTONE, 48, "LP provider"))
            .thenSucceed();
    }

    /**
     * What the AE2 network holds itself is not offered back to it as craftable, and two provider
     * pipes on two interfaces of the same AE2 network count its stock once.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void noEchoCountedOnce(GameTestHelper helper) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        LPTestHelper.placePipe(helper, new BlockPos(1, 1, 1), new PipeItemsBasicLogistics(LPItems.PIPE_BASIC.get()));
        LPTestHelper.placePipe(helper, new BlockPos(2, 1, 1),
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        var requester = LPTestHelper.placePipe(helper, new BlockPos(3, 1, 1),
            new PipeItemsRequestLogistics(LPItems.PIPE_REQUEST.get()));
        LPTestHelper.placePipe(helper, new BlockPos(4, 1, 1),
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        LPTestHelper.placeBarrel(helper, new BlockPos(5, 1, 0), new ItemStack(Items.COBBLESTONE, 64));
        LPTestHelper.placePipe(helper, new BlockPos(5, 1, 1),
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        // Three interfaces of one AE2 network, under the two providers and the requester.
        BlockPos meInterface = new BlockPos(3, 1, 2);
        placeMeNetwork(helper, meInterface, new BlockPos(3, 1, 3), new BlockPos(2, 1, 3));
        helper.setBlock(new BlockPos(2, 1, 2), AEBlocks.INTERFACE.block());
        helper.setBlock(new BlockPos(4, 1, 2), AEBlocks.INTERFACE.block());

        helper.startSequence()
            .thenWaitUntil(() -> assertGridReady(helper, meInterface))
            .thenExecute(() -> insert(helper, meInterface, Items.DIRT, 64))
            .thenWaitUntil(() -> assertCraftable(helper, meInterface, Items.COBBLESTONE, true))
            .thenExecute(() -> assertCraftable(helper, meInterface, Items.DIRT, false))
            .thenWaitUntil(() -> {
                int dirt = SimpleServiceLocator.logisticsManager
                    .getAvailableItems(requester.getRouter().getIRoutersByCost())
                    .getOrDefault(ItemIdentifier.get(Items.DIRT), 0);
                helper.assertValueEqual(dirt, 64, "dirt the network can request");
            })
            .thenSucceed();
    }

    /**
     * The Logistics Pipes network does not ask the AE2 network for what only it can supply the AE2
     * network: a request for more cobblestone than it has stops at what it has.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void lpDoesNotAskBack(GameTestHelper helper) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        LPTestHelper.placePipe(helper, new BlockPos(1, 1, 1), new PipeItemsBasicLogistics(LPItems.PIPE_BASIC.get()));
        LPTestHelper.placeBarrel(helper, new BlockPos(2, 1, 2), new ItemStack(Items.COBBLESTONE, 64));
        LPTestHelper.placePipe(helper, new BlockPos(2, 1, 1),
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        LPTestHelper.placePipe(helper, new BlockPos(3, 1, 1),
            new PipeItemsRequestLogistics(LPItems.PIPE_REQUEST.get()));
        LPTestHelper.placePipe(helper, new BlockPos(4, 1, 1),
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        var targetBarrel = LPTestHelper.placeBarrel(helper, new BlockPos(5, 1, 0));
        var target = LPTestHelper.placePipe(helper, new BlockPos(5, 1, 1),
            new PipeItemsRequestLogistics(LPItems.PIPE_REQUEST.get()));
        BlockPos meInterface = new BlockPos(3, 1, 2);
        placeMeNetwork(helper, meInterface, new BlockPos(5, 1, 2), new BlockPos(6, 1, 2));
        helper.setBlock(new BlockPos(4, 1, 2), AEBlocks.INTERFACE.block());

        int[] got = {0};
        helper.startSequence()
            .thenWaitUntil(() -> assertCraftable(helper, meInterface, Items.COBBLESTONE, true))
            .thenExecute(() -> got[0] = LPTestHelper.requestPartial(target, new ItemStack(Items.COBBLESTONE, 100)))
            .thenExecute(() -> helper.assertValueEqual(got[0], 64, "cobblestone promised"))
            .thenWaitUntil(() -> LPTestHelper.assertCount(targetBarrel, Items.COBBLESTONE, 64, "Target"))
            .thenExecute(() -> helper.assertFalse(grid(meInterface, helper).getCraftingService().isRequestingAny(),
                "AE2 should not be crafting anything for the Logistics Pipes network"))
            .thenSucceed();
    }

    /**
     * Two separate Logistics Pipes networks on one AE2 network: the second gets cobblestone that only
     * the first has, ordered from AE2, which orders it from the first.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void twoLpNetworks(GameTestHelper helper) {
        // First network: holds the cobblestone, offers it to AE2.
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        var firstBarrel = LPTestHelper.placeBarrel(helper, new BlockPos(1, 1, 0),
            new ItemStack(Items.COBBLESTONE, 64));
        LPTestHelper.placePipe(helper, new BlockPos(1, 1, 1),
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        LPTestHelper.placePipe(helper, new BlockPos(2, 1, 1),
            new PipeItemsRequestLogistics(LPItems.PIPE_REQUEST.get()));
        // The AE2 network between them.
        BlockPos meInterface = new BlockPos(2, 1, 2);
        placeMeNetwork(helper, meInterface, new BlockPos(3, 1, 2), new BlockPos(4, 1, 2));
        helper.setBlock(new BlockPos(5, 1, 2), AEBlocks.INTERFACE.block());
        // Second network: takes from AE2.
        LPTestHelper.placePipe(helper, new BlockPos(5, 1, 1),
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        var secondBarrel = LPTestHelper.placeBarrel(helper, new BlockPos(6, 1, 0));
        var second = LPTestHelper.placePipe(helper, new BlockPos(6, 1, 1),
            new PipeItemsRequestLogistics(LPItems.PIPE_REQUEST.get()));
        LPTestHelper.placePowerJunction(helper, new BlockPos(7, 1, 1));

        helper.startSequence()
            .thenWaitUntil(() -> assertCraftable(helper, meInterface, Items.COBBLESTONE, true))
            .thenWaitUntil(() -> helper.assertTrue(
                LPTestHelper.request(second, new ItemStack(Items.COBBLESTONE, 16)),
                "The second network's request should have been accepted"))
            .thenWaitUntil(() -> LPTestHelper.assertCount(secondBarrel, Items.COBBLESTONE, 16, "Second"))
            .thenExecute(() -> LPTestHelper.assertCount(firstBarrel, Items.COBBLESTONE, 48, "First"))
            .thenSucceed();
    }

    /**
     * Two separate AE2 networks joined by one Logistics Pipes network: a crafting job in the first
     * for iron that only the second holds is filled from the second.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void ae2ToAe2ThroughLp(GameTestHelper helper) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        LPTestHelper.placePipe(helper, new BlockPos(1, 1, 1), new PipeItemsBasicLogistics(LPItems.PIPE_BASIC.get()));
        LPTestHelper.placePipe(helper, new BlockPos(2, 1, 1),
            new PipeItemsRequestLogistics(LPItems.PIPE_REQUEST.get()));
        LPTestHelper.placePipe(helper, new BlockPos(3, 1, 1), new PipeItemsBasicLogistics(LPItems.PIPE_BASIC.get()));
        LPTestHelper.placePipe(helper, new BlockPos(4, 1, 1), new PipeItemsBasicLogistics(LPItems.PIPE_BASIC.get()));
        LPTestHelper.placePipe(helper, new BlockPos(5, 1, 1),
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        BlockPos first = new BlockPos(2, 1, 2);
        placeMeNetwork(helper, first, new BlockPos(2, 1, 3), new BlockPos(2, 1, 4));
        BlockPos second = new BlockPos(5, 1, 2);
        placeMeNetwork(helper, second, new BlockPos(5, 1, 3), new BlockPos(5, 1, 4));

        Future<ICraftingPlan>[] plan = newPlanHolder();
        helper.startSequence()
            .thenWaitUntil(() -> assertGridReady(helper, second))
            .thenExecute(() -> insert(helper, second, Items.IRON_INGOT, 64))
            .thenWaitUntil(() -> assertCraftable(helper, first, Items.IRON_INGOT, true))
            .thenExecute(() -> plan[0] = beginCrafting(helper, first, Items.IRON_INGOT, 16))
            .thenWaitUntil(() -> helper.assertTrue(plan[0].isDone(), "AE2 is still calculating"))
            .thenExecute(() -> submit(helper, first, plan[0]))
            .thenWaitUntil(() -> assertAeCount(helper, first, Items.IRON_INGOT, 16))
            .thenExecute(() -> assertAeCount(helper, second, Items.IRON_INGOT, 48))
            .thenSucceed();
    }

    /**
     * An AE2 job for planks, which only a Logistics Pipes crafting pipe makes, from logs that only the
     * AE2 network holds: the request for planks leaves the AE2 network out for planks only, so the logs
     * still come from it.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void mixedChain(GameTestHelper helper) {
        helper.setBlock(new BlockPos(1, 1, 0), LPBlocks.CRAFTER.get());
        var table = LPTestHelper.blockEntity(helper, new BlockPos(1, 1, 0), LogisticsCraftingTableBlockEntity.class);
        table.matrix.setItem(0, new ItemStack(Items.OAK_LOG));
        table.cacheRecipe();
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        var crafter = LPTestHelper.placePipe(helper, new BlockPos(1, 1, 1),
            new PipeItemsCraftingLogistics(LPItems.PIPE_CRAFTING.get()));
        LPTestHelper.placePipe(helper, new BlockPos(2, 1, 1),
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        LPTestHelper.placePipe(helper, new BlockPos(3, 1, 1),
            new PipeItemsRequestLogistics(LPItems.PIPE_REQUEST.get()));
        BlockPos meInterface = new BlockPos(3, 1, 2);
        placeMeNetwork(helper, meInterface, new BlockPos(4, 1, 2), new BlockPos(5, 1, 2));
        helper.setBlock(new BlockPos(2, 1, 2), AEBlocks.INTERFACE.block());

        Future<ICraftingPlan>[] plan = newPlanHolder();
        helper.startSequence()
            .thenWaitUntil(() -> {
                LPTestHelper.assertPowered(crafter);
                assertGridReady(helper, meInterface);
            })
            .thenExecute(() -> {
                crafter.getLogisticsModule().importFromCraftingTable(null);
                insert(helper, meInterface, Items.OAK_LOG, 4);
            })
            .thenWaitUntil(() -> assertCraftable(helper, meInterface, Items.OAK_PLANKS, true))
            .thenExecute(() -> plan[0] = beginCrafting(helper, meInterface, Items.OAK_PLANKS, 16))
            .thenWaitUntil(() -> helper.assertTrue(plan[0].isDone(), "AE2 is still calculating"))
            .thenExecute(() -> submit(helper, meInterface, plan[0]))
            .thenWaitUntil(() -> assertAeCount(helper, meInterface, Items.OAK_PLANKS, 16))
            .thenExecute(() -> assertAeCount(helper, meInterface, Items.OAK_LOG, 0))
            .thenSucceed();
    }

    /**
     * One AE2 network reads another through a storage bus on one of its interfaces, and the Logistics
     * Pipes network reads both directly: what the second holds is counted once, not again through the
     * first.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void storageBusCountedOnce(GameTestHelper helper) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        LPTestHelper.placePipe(helper, new BlockPos(1, 1, 1), new PipeItemsBasicLogistics(LPItems.PIPE_BASIC.get()));
        LPTestHelper.placePipe(helper, new BlockPos(2, 1, 1),
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        var requester = LPTestHelper.placePipe(helper, new BlockPos(3, 1, 1),
            new PipeItemsRequestLogistics(LPItems.PIPE_REQUEST.get()));
        LPTestHelper.placePipe(helper, new BlockPos(4, 1, 1), new PipeItemsBasicLogistics(LPItems.PIPE_BASIC.get()));
        LPTestHelper.placePipe(helper, new BlockPos(5, 1, 1),
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        BlockPos first = new BlockPos(2, 1, 2);
        placeMeNetwork(helper, first, new BlockPos(2, 1, 3), new BlockPos(1, 1, 3));
        BlockPos second = new BlockPos(5, 1, 2);
        placeMeNetwork(helper, second, new BlockPos(5, 1, 3), new BlockPos(6, 1, 3));
        // The first network's storage bus, on a cable next to its energy cell, faces an interface of
        // the second network.
        helper.setBlock(new BlockPos(4, 1, 3), AEBlocks.INTERFACE.block());
        BlockPos cable = helper.absolutePos(new BlockPos(3, 1, 3));
        PartHelper.setPart(helper.getLevel(), cable, null, null, AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT));
        PartHelper.setPart(helper.getLevel(), cable, helper.getTestRotation().rotate(Direction.EAST), null,
            AEParts.STORAGE_BUS.asItem());

        helper.startSequence()
            .thenWaitUntil(() -> assertGridReady(helper, second))
            .thenExecute(() -> insert(helper, second, Items.IRON_INGOT, 64))
            .thenWaitUntil(() -> {
                assertGridReady(helper, first);
                assertAeCount(helper, first, Items.IRON_INGOT, 64);
            })
            .thenIdle(60)
            .thenExecute(() -> {
                int iron = SimpleServiceLocator.logisticsManager
                    .getAvailableItems(requester.getRouter().getIRoutersByCost())
                    .getOrDefault(ItemIdentifier.get(Items.IRON_INGOT), 0);
                helper.assertValueEqual(iron, 64, "iron the network can request");
            })
            .thenSucceed();
    }

    /* AE2 helpers */

    /**
     * A small AE2 network: the interface, a creative energy cell next to it, a drive with a 1k item cell
     * on the cell, and a 1k crafting storage, which is a crafting CPU by itself. The blocks have to
     * touch each other in a chain, as AE2 devices connect to the devices they touch.
     */
    private static void placeMeNetwork(GameTestHelper helper, BlockPos meInterface, BlockPos energyCell,
        BlockPos cpu) {
        // On top of the cell: a drive does not connect through its front, which faces north.
        BlockPos drive = energyCell.above();
        helper.setBlock(meInterface, AEBlocks.INTERFACE.block());
        helper.setBlock(energyCell, AEBlocks.CREATIVE_ENERGY_CELL.block());
        helper.setBlock(drive, AEBlocks.DRIVE.block());
        helper.setBlock(cpu, AEBlocks.CRAFTING_STORAGE_1K.block());
        LPTestHelper.blockEntity(helper, drive, DriveBlockEntity.class).getInternalInventory()
            .setItemDirect(0, AEItems.ITEM_CELL_1K.stack());
    }

    private static IGrid grid(BlockPos meInterface, GameTestHelper helper) {
        IGrid grid = AE2Networks.findActiveGrid(LPTestHelper.blockEntity(helper, meInterface, BlockEntity.class), null);
        if (grid == null) {
            throw LPTestHelper.failure("No active AE2 network behind the interface at %s", meInterface);
        }
        return grid;
    }

    private static void assertGridReady(GameTestHelper helper, BlockPos meInterface) {
        IGrid grid = grid(meInterface, helper);
        helper.assertTrue(grid.getEnergyService().isNetworkPowered(), "AE2 network unpowered");
        helper.assertFalse(grid.getCraftingService().getCpus().isEmpty(), "No crafting CPU yet");
        long room = grid.getStorageService().getInventory()
            .insert(key(Items.COBBLESTONE), 1, Actionable.SIMULATE, IActionSource.empty());
        helper.assertTrue(room > 0, "No storage in the AE2 network yet");
    }

    private static void assertCraftable(GameTestHelper helper, BlockPos meInterface, Item item, boolean expected) {
        assertGridReady(helper, meInterface);
        var crafting = grid(meInterface, helper).getCraftingService();
        boolean craftable = crafting.isCraftable(key(item)) || crafting.canEmitFor(key(item));
        helper.assertValueEqual(craftable, expected, "AE2 can craft " + item);
    }

    private static void assertAeCount(GameTestHelper helper, BlockPos meInterface, Item item, long expected) {
        long count = grid(meInterface, helper).getStorageService().getInventory().getAvailableStacks()
            .get(key(item));
        helper.assertValueEqual(count, expected, item + " in the AE2 network");
    }

    private static void insert(GameTestHelper helper, BlockPos meInterface, Item item, int amount) {
        long inserted = grid(meInterface, helper).getStorageService().getInventory()
            .insert(key(item), amount, Actionable.MODULATE, IActionSource.empty());
        helper.assertValueEqual(inserted, (long) amount, item + " put into the AE2 network");
    }

    private static Future<ICraftingPlan> beginCrafting(GameTestHelper helper, BlockPos meInterface, Item item,
        int amount) {
        return grid(meInterface, helper).getCraftingService().beginCraftingCalculation(helper.getLevel(),
            IActionSource::empty, key(item), amount, CalculationStrategy.REPORT_MISSING_ITEMS);
    }

    private static void submit(GameTestHelper helper, BlockPos meInterface, Future<ICraftingPlan> future) {
        ICraftingPlan plan;
        try {
            plan = future.get();
        } catch (Exception e) {
            throw LPTestHelper.failure("AE2's calculation failed: %s", e);
        }
        if (plan.simulation()) {
            StringBuilder missing = new StringBuilder();
            plan.missingItems().forEach(e -> missing.append(e.getLongValue()).append(' ').append(e.getKey()).append("; "));
            throw LPTestHelper.failure("AE2 is missing %s (patterns used: %s, output %s)",
                missing, plan.patternTimes(), plan.finalOutput());
        }
        var result = grid(meInterface, helper).getCraftingService()
            .submitJob(plan, null, null, false, IActionSource.empty());
        helper.assertTrue(result.successful(), "AE2 refused the job: " + result.errorCode());
    }

    private static AEItemKey key(Item item) {
        AEItemKey key = AEItemKey.of(item);
        if (key == null) {
            throw new IllegalArgumentException("No AE2 key for " + item);
        }
        return key;
    }

    @SuppressWarnings("unchecked")
    private static Future<ICraftingPlan>[] newPlanHolder() {
        return (Future<ICraftingPlan>[]) new Future<?>[1];
    }
}
