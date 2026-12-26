package logisticspipes.data.gametest;

import java.util.List;
import java.util.concurrent.Future;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;

import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import appeng.api.config.Actionable;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.blockentity.crafting.PatternProviderBlockEntity;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;

import logisticspipes.LPConstants;
import logisticspipes.modules.ModuleCrafter;
import logisticspipes.pipes.PipeFluidProvider;
import logisticspipes.pipes.PipeFluidRequestLogistics;
import logisticspipes.pipes.PipeItemsCraftingLogistics;
import logisticspipes.pipes.PipeItemsProviderLogistics;
import logisticspipes.pipes.PipeItemsRequestLogistics;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.request.RequestTree;
import logisticspipes.request.resources.FluidResource;
import logisticspipes.request.resources.IResource;
import logisticspipes.routing.order.IOrderInfoProvider.ResourceType;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.FluidIdentifierStack;
import logisticspipes.utils.item.ItemIdentifierStack;
import logisticspipes.world.item.LPItems;

/**
 * Logistics Pipes and Applied Energistics 2 asking each other for fluids, as {@link AE2BridgeTests} for
 * items. Each scenario takes the {@link Kind} it is about, so that {@link AE2ChemicalTests} can run the same
 * ones with a chemical.
 */
@PrefixGameTestTemplate(false)
public final class AE2FluidTests {

    static final int TIMEOUT = 1200;
    /** Ticks after which a provider would have given up on an order it took for abandoned. */
    private static final int LONGER_THAN_PATIENCE = 160;

    private static final BlockPos ITEM_PROVIDER = new BlockPos(1, 1, 1);
    static final BlockPos PROVIDER = new BlockPos(2, 1, 1);
    static final BlockPos INTERFACE = new BlockPos(2, 1, 2);
    static final BlockPos REQUESTER = new BlockPos(3, 1, 1);
    private static final BlockPos ITEM_REQUESTER = new BlockPos(4, 1, 1);
    private static final BlockPos TARGET = REQUESTER.north();
    private static final BlockPos ENERGY_CELL = new BlockPos(2, 1, 3);

    private static final Kind LAVA = new Kind(FluidIdentifier.get(Fluids.LAVA), AEFluidKey.of(Fluids.LAVA),
        AEItems.FLUID_CELL_1K.stack(),
        (helper, pos, amount) -> LPTestHelper.placeTank(helper, pos, Fluids.LAVA, amount),
        (helper, pos) -> LPTestHelper.blockEntity(helper, pos, LPTestBlocks.TankBlockEntity.class).tank.getFluidAmount());

    private AE2FluidTests() {
    }

    /**
     * What a scenario is about, and how the test sets up and reads a tank of it.
     */
    record Kind(FluidIdentifier fluid, AEKey key, ItemStack cell, Placer placer, Reader reader) {

        interface Placer {

            void place(GameTestHelper helper, BlockPos pos, int amount);
        }

        interface Reader {

            int amount(GameTestHelper helper, BlockPos pos);
        }

        void assertTank(GameTestHelper helper, BlockPos pos, int expected, String where) {
            helper.assertValueEqual(reader.amount(helper, pos), expected, "mB in the " + where);
        }
    }

    /* Ordering what AE2 can craft */

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidFromAe2(GameTestHelper helper) {
        fromAe2(helper, LAVA);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidFromAe2NotEnough(GameTestHelper helper) {
        fromAe2NotEnough(helper, LAVA);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidFromAe2Cancelled(GameTestHelper helper) {
        fromAe2Cancelled(helper, LAVA);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidFromAe2Reload(GameTestHelper helper) {
        fromAe2Reload(helper, LAVA);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void itemFromAe2LacksFluid(GameTestHelper helper) {
        itemFromAe2Lacks(helper, LAVA);
    }

    /**
     * An order for two and a half buckets, one bucket of which is there already, starts a job for the rest,
     * and is delivered as the machine hands it back. What the machine makes beyond that stays in the AE2
     * network.
     */
    static void fromAe2(GameTestHelper helper, Kind kind) {
        placeCraftingNetwork(helper, kind);
        helper.startSequence()
            .thenWaitUntil(() -> assertCrafterReady(helper, kind))
            .thenExecute(() -> {
                insert(helper, AEItemKey.of(Items.IRON_INGOT), 16);
                insert(helper, kind.key(), 1000);
            })
            .thenIdle(5)
            .thenExecute(() -> {
                request(helper, kind, 2500, true);
                helper.assertValueEqual(busyCpus(helper).size(), 1, "AE2 jobs");
            })
            .thenWaitUntil(() -> kind.assertTank(helper, TARGET, 1000, "target"))
            .thenIdle(LONGER_THAN_PATIENCE)
            .thenExecute(() -> {
                assertCraftingOrder(helper, kind, 1500);
                insert(helper, kind.key(), 1000);
            })
            .thenWaitUntil(() -> kind.assertTank(helper, TARGET, 2000, "target"))
            .thenExecute(() -> insert(helper, kind.key(), 1000))
            .thenWaitUntil(() -> {
                kind.assertTank(helper, TARGET, 2500, "target");
                assertCraftingOrder(helper, kind, 0);
            })
            .thenIdle(60)
            .thenExecute(() -> {
                kind.assertTank(helper, TARGET, 2500, "target");
                assertStored(helper, INTERFACE, kind.key(), 500);
                helper.assertTrue(busyCpus(helper).isEmpty(), "The job should be done");
            })
            .thenSucceed();
    }

    /**
     * Too little iron for the order: it is refused with what is missing, and a part of it can be had.
     */
    static void fromAe2NotEnough(GameTestHelper helper, Kind kind) {
        placeCraftingNetwork(helper, kind);
        helper.startSequence()
            .thenWaitUntil(() -> assertCrafterReady(helper, kind))
            .thenExecute(() -> insert(helper, AEItemKey.of(Items.IRON_INGOT), 2))
            .thenIdle(5)
            .thenExecute(() -> {
                List<IResource> missing = request(helper, kind, 5000, false);
                helper.assertTrue(missing.stream().anyMatch(resource ->
                    resource.getAsItem().item == Items.IRON_INGOT && resource.getRequestedAmount() == 3),
                    "Reported missing: " + FluidProductTests.describe(missing));
                helper.assertTrue(busyCpus(helper).isEmpty(), "Nothing should have been started");
                helper.assertValueEqual(RequestTree.requestFluidPartial(kind.fluid(), 5000, requester(helper), null),
                    2000, "mB granted");
                insert(helper, kind.key(), 2000);
            })
            .thenWaitUntil(() -> kind.assertTank(helper, TARGET, 2000, "target"))
            .thenSucceed();
    }

    /**
     * An order is given up once its job is cancelled in AE2.
     */
    static void fromAe2Cancelled(GameTestHelper helper, Kind kind) {
        placeCraftingNetwork(helper, kind);
        helper.startSequence()
            .thenWaitUntil(() -> assertCrafterReady(helper, kind))
            .thenExecute(() -> insert(helper, AEItemKey.of(Items.IRON_INGOT), 16))
            .thenIdle(5)
            .thenExecute(() -> request(helper, kind, 3000, true))
            .thenIdle(LONGER_THAN_PATIENCE)
            .thenExecute(() -> {
                assertCraftingOrder(helper, kind, 3000);
                busyCpus(helper).getFirst().cancelJob();
            })
            .thenWaitUntil(() -> assertCraftingOrder(helper, kind, 0))
            .thenExecute(() -> kind.assertTank(helper, TARGET, 0, "target"))
            .thenSucceed();
    }

    /**
     * An order finds its job back after a reload, waits for it, and is delivered.
     */
    static void fromAe2Reload(GameTestHelper helper, Kind kind) {
        placeCraftingNetwork(helper, kind);
        helper.startSequence()
            .thenWaitUntil(() -> assertCrafterReady(helper, kind))
            .thenExecute(() -> insert(helper, AEItemKey.of(Items.IRON_INGOT), 16))
            .thenIdle(5)
            .thenExecute(() -> {
                request(helper, kind, 2000, true);
                LPTestHelper.reload(helper, PROVIDER);
                assertCraftingOrder(helper, kind, 0);
            })
            .thenWaitUntil(() -> assertCraftingOrder(helper, kind, 2000))
            .thenIdle(LONGER_THAN_PATIENCE)
            .thenExecute(() -> {
                assertCraftingOrder(helper, kind, 2000);
                helper.assertValueEqual(busyCpus(helper).size(), 1, "AE2 jobs");
                insert(helper, kind.key(), 2000);
            })
            .thenWaitUntil(() -> {
                kind.assertTank(helper, TARGET, 2000, "target");
                assertCraftingOrder(helper, kind, 0);
            })
            .thenSucceed();
    }

    /**
     * Gold takes iron and a bucket each: with no iron for the bucket, an order for gold lists what is
     * missing, and with a bucket too little it lists that.
     */
    static void itemFromAe2Lacks(GameTestHelper helper, Kind kind) {
        placeCraftingNetwork(helper, kind);
        // Only the pattern for gold, so that the fluid is what is missing.
        patterns(helper).setItemDirect(0, ItemStack.EMPTY);
        helper.setBlock(ITEM_PROVIDER.south(), AEBlocks.INTERFACE.block());
        LPTestHelper.placeBarrel(helper, ITEM_REQUESTER.north());
        helper.startSequence()
            .thenWaitUntil(() -> {
                AE2BridgeTests.assertGridReady(helper, INTERFACE);
                var provider = LPTestHelper.pipeAt(helper, ITEM_PROVIDER, PipeItemsProviderLogistics.class);
                LPTestHelper.assertRouted(itemRequester(helper), provider);
                LPTestHelper.assertPowered(itemRequester(helper));
                LPTestHelper.assertPowered(provider);
                LPTestHelper.assertInterestedIn(provider, Items.GOLD_INGOT);
            })
            .thenExecute(() -> {
                insert(helper, AEItemKey.of(Items.IRON_INGOT), 16);
                insert(helper, kind.key(), 1000);
            })
            .thenIdle(5)
            .thenExecute(() -> {
                var log = new FluidProductTests.MissingLog();
                helper.assertFalse(RequestTree.request(ItemIdentifierStack.getFromStack(new ItemStack(Items.GOLD_INGOT, 3)),
                    itemRequester(helper), log, null), "The gold should have been refused");
                helper.assertTrue(log.missing.stream().anyMatch(resource -> resource instanceof FluidResource fluid
                    && fluid.getFluid().equals(kind.fluid()) && fluid.getRequestedAmount() == 2000),
                    "Reported missing: " + FluidProductTests.describe(log.missing));
            })
            .thenSucceed();
    }

    /* AE2 ordering from Logistics Pipes */

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidForAe2(GameTestHelper helper) {
        forAe2(helper, LAVA);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidForAe2Crafted(GameTestHelper helper) {
        forAe2Crafted(helper, LAVA);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidNotAskedBack(GameTestHelper helper) {
        notAskedBack(helper, LAVA);
    }

    /**
     * An AE2 job for what only a Logistics Pipes provider has is filled from there, and what the AE2 network
     * has itself is not offered back to it.
     */
    static void forAe2(GameTestHelper helper, Kind kind) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        FluidTests.placeBasicPipe(helper, new BlockPos(1, 1, 1));
        kind.placer().place(helper, PROVIDER.north(), 8000);
        var provider = FluidTests.placeProvider(helper, PROVIDER);
        var requester = FluidTests.placeRequester(helper, REQUESTER);
        BlockPos meInterface = REQUESTER.south();
        placeNetwork(helper, kind, meInterface, meInterface.south(), meInterface.south().east());
        Future<ICraftingPlan>[] plan = AE2BridgeTests.newPlanHolder();
        helper.startSequence()
            .thenWaitUntil(() -> {
                LPTestHelper.assertRouted(requester, provider);
                LPTestHelper.assertPowered(provider);
                LPTestHelper.assertPowered(requester);
                assertOffered(helper, meInterface, kind.key(), true);
            })
            .thenExecute(() -> plan[0] = beginCrafting(helper, meInterface, kind.key(), 6500))
            .thenWaitUntil(() -> helper.assertTrue(plan[0].isDone(), "AE2 is still calculating"))
            .thenExecute(() -> AE2BridgeTests.submit(helper, meInterface, plan[0]))
            .thenWaitUntil(() -> assertStored(helper, meInterface, kind.key(), 6500))
            .thenIdle(100)
            .thenExecute(() -> {
                assertStored(helper, meInterface, kind.key(), 6500);
                kind.assertTank(helper, PROVIDER.north(), 1500, "provider's tank");
                helper.assertFalse(AE2BridgeTests.grid(meInterface, helper).getCraftingService().isRequestingAny(),
                    "The job should be done");
            })
            .thenSucceed();
    }

    /**
     * An AE2 job for what a crafting pipe makes, from logs that only the AE2 network holds.
     */
    static void forAe2Crafted(GameTestHelper helper, Kind kind) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        BlockPos crafterPos = new BlockPos(1, 1, 1);
        var ingredients = LPTestHelper.placeBarrel(helper, crafterPos.north());
        BlockPos machine = crafterPos.above();
        kind.placer().place(helper, machine, 0);
        var crafter = LPTestHelper.placePipe(helper, crafterPos,
            new PipeItemsCraftingLogistics(LPItems.PIPE_CRAFTING.get()));
        LPTestHelper.addUpgrade(crafter, LPItems.UPGRADE_FLUID_CRAFTING);
        ModuleCrafter module = crafter.getLogisticsModule();
        module.dummyInventory.setItem(0, new ItemStack(Items.OAK_LOG));
        module.liquidInventory.setItem(ModuleCrafter.FLUID_PRODUCT_SLOT,
            kind.fluid().getItemIdentifier().makeNormalStack(1));
        module.liquidAmounts.set(ModuleCrafter.FLUID_PRODUCT_SLOT, 1000);
        var provider = LPTestHelper.placePipe(helper, PROVIDER,
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        var requester = FluidTests.placeRequester(helper, REQUESTER);
        BlockPos meInterface = REQUESTER.south();
        placeNetwork(helper, kind, meInterface, meInterface.south(), meInterface.south().east());
        helper.setBlock(PROVIDER.south(), AEBlocks.INTERFACE.block());
        Future<ICraftingPlan>[] plan = AE2BridgeTests.newPlanHolder();
        helper.startSequence()
            .thenWaitUntil(() -> {
                LPTestHelper.assertRouted(requester, crafter);
                LPTestHelper.assertRouted(crafter, provider);
                LPTestHelper.assertPowered(crafter);
                LPTestHelper.assertPowered(provider);
                AE2BridgeTests.assertGridReady(helper, meInterface);
            })
            .thenExecute(() -> insert(helper, meInterface, AEItemKey.of(Items.OAK_LOG), 4))
            .thenWaitUntil(() -> assertOffered(helper, meInterface, kind.key(), true))
            .thenExecute(() -> plan[0] = beginCrafting(helper, meInterface, kind.key(), 3000))
            .thenWaitUntil(() -> helper.assertTrue(plan[0].isDone(), "AE2 is still calculating"))
            .thenExecute(() -> AE2BridgeTests.submit(helper, meInterface, plan[0]))
            .thenWaitUntil(() -> LPTestHelper.assertCount(ingredients, Items.OAK_LOG, 3, "Machine"))
            .thenExecute(() -> {
                ingredients.clearContent();
                kind.placer().place(helper, machine, 3000);
            })
            .thenWaitUntil(() -> assertStored(helper, meInterface, kind.key(), 3000))
            .thenExecute(() -> assertStored(helper, meInterface, AEItemKey.of(Items.OAK_LOG), 1))
            .thenSucceed();
    }

    /**
     * The Logistics Pipes network does not ask the AE2 network for what only it can supply that network, and
     * offers it nothing of its own.
     */
    static void notAskedBack(GameTestHelper helper, Kind kind) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        BlockPos sourcePos = new BlockPos(1, 1, 1);
        kind.placer().place(helper, sourcePos.north(), 4000);
        var source = FluidTests.placeProvider(helper, sourcePos);
        FluidTests.placeRequester(helper, PROVIDER);
        BlockPos fromAePos = REQUESTER;
        var fromAe = FluidTests.placeProvider(helper, fromAePos);
        BlockPos targetPos = new BlockPos(4, 1, 1);
        kind.placer().place(helper, targetPos.north(), 0);
        var target = FluidTests.placeRequester(helper, targetPos);
        placeNetwork(helper, kind, INTERFACE, ENERGY_CELL, ENERGY_CELL.west());
        helper.setBlock(fromAePos.south(), AEBlocks.INTERFACE.block());
        AEKey water = AEFluidKey.of(Fluids.WATER);
        helper.startSequence()
            .thenWaitUntil(() -> {
                LPTestHelper.assertRouted(target, source);
                LPTestHelper.assertRouted(target, fromAe);
                LPTestHelper.assertPowered(target);
                LPTestHelper.assertPowered(source);
                assertOffered(helper, INTERFACE, kind.key(), true);
            })
            .thenExecute(() -> {
                LPTestHelper.blockEntity(helper, ENERGY_CELL.above(), DriveBlockEntity.class).getInternalInventory()
                    .setItemDirect(2, AEItems.FLUID_CELL_1K.stack());
                insert(helper, INTERFACE, water, 1000);
            })
            // Longer than the bridge takes to look again.
            .thenIdle(150)
            .thenExecute(() -> {
                assertOffered(helper, INTERFACE, water, false);
                assertOffered(helper, INTERFACE, kind.key(), true);
                helper.assertValueEqual(RequestTree.requestFluidPartial(kind.fluid(), 10_000, target, null), 4000,
                    "mB granted");
            })
            .thenWaitUntil(() -> kind.assertTank(helper, targetPos.north(), 4000, "target"))
            .thenExecute(() -> helper.assertFalse(
                AE2BridgeTests.grid(INTERFACE, helper).getCraftingService().isRequestingAny(),
                "AE2 should not be crafting anything for the Logistics Pipes network"))
            .thenSucceed();
    }

    /* Helpers */

    /**
     * An AE2 network with two crafting CPUs and patterns for a bucket out of iron and for gold out of iron and
     * a bucket, in a machine that never finishes, a barrel. A fluid provider pipe takes from it, and an item
     * provider pipe stands ready to.
     */
    static void placeCraftingNetwork(GameTestHelper helper, Kind kind) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        LPTestHelper.placePipe(helper, ITEM_PROVIDER, new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        FluidTests.placeProvider(helper, PROVIDER);
        kind.placer().place(helper, TARGET, 0);
        FluidTests.placeRequester(helper, REQUESTER);
        LPTestHelper.placePipe(helper, ITEM_REQUESTER, new PipeItemsRequestLogistics(LPItems.PIPE_REQUEST.get()));
        placeNetwork(helper, kind, INTERFACE, ENERGY_CELL, ENERGY_CELL.west());
        helper.setBlock(ENERGY_CELL.east(), AEBlocks.CRAFTING_STORAGE_1K.block());
        LPTestHelper.placeBarrel(helper, ENERGY_CELL.south().south());
        helper.setBlock(ENERGY_CELL.south(), AEBlocks.PATTERN_PROVIDER.block());
        GenericStack iron = new GenericStack(AEItemKey.of(Items.IRON_INGOT), 1);
        GenericStack bucket = new GenericStack(kind.key(), 1000);
        patterns(helper).setItemDirect(0,
            PatternDetailsHelper.encodeProcessingPattern(List.of(iron), List.of(bucket)));
        patterns(helper).setItemDirect(1, PatternDetailsHelper.encodeProcessingPattern(List.of(iron, bucket),
            List.of(new GenericStack(AEItemKey.of(Items.GOLD_INGOT), 1))));
    }

    private static appeng.api.inventories.InternalInventory patterns(GameTestHelper helper) {
        return LPTestHelper.blockEntity(helper, ENERGY_CELL.south(), PatternProviderBlockEntity.class).getLogic()
            .getPatternInv();
    }

    static void placeNetwork(GameTestHelper helper, Kind kind, BlockPos meInterface, BlockPos energyCell, BlockPos cpu) {
        AE2BridgeTests.placeMeNetwork(helper, meInterface, energyCell, cpu);
        LPTestHelper.blockEntity(helper, energyCell.above(), DriveBlockEntity.class).getInternalInventory()
            .setItemDirect(1, kind.cell().copy());
    }

    private static void assertCrafterReady(GameTestHelper helper, Kind kind) {
        AE2BridgeTests.assertGridReady(helper, INTERFACE);
        helper.assertValueEqual(AE2BridgeTests.grid(INTERFACE, helper).getCraftingService().getCpus().size(), 2,
            "crafting CPUs");
        var provider = LPTestHelper.pipeAt(helper, PROVIDER, PipeFluidProvider.class);
        LPTestHelper.assertRouted(requester(helper), provider);
        LPTestHelper.assertPowered(requester(helper));
        LPTestHelper.assertPowered(provider);
        LPTestHelper.assertInterestedIn(provider, kind.fluid().getItemIdentifier());
        helper.assertTrue(SimpleServiceLocator.logisticsFluidManager
            .getCraftableFluids(requester(helper).getRouter().getIRoutersByCost()).contains(kind.fluid()),
            "The screen has to list " + kind.fluid());
    }

    static PipeFluidRequestLogistics requester(GameTestHelper helper) {
        return LPTestHelper.pipeAt(helper, REQUESTER, PipeFluidRequestLogistics.class);
    }

    private static PipeItemsRequestLogistics itemRequester(GameTestHelper helper) {
        return LPTestHelper.pipeAt(helper, ITEM_REQUESTER, PipeItemsRequestLogistics.class);
    }

    private static List<IResource> request(GameTestHelper helper, Kind kind, int amount, boolean expected) {
        var log = new FluidProductTests.MissingLog();
        boolean accepted = RequestTree.requestFluid(kind.fluid(), amount, requester(helper), log);
        helper.assertValueEqual(accepted, expected,
            "request accepted (missing " + FluidProductTests.describe(log.missing) + ")");
        return log.missing;
    }

    private static void assertCraftingOrder(GameTestHelper helper, Kind kind, int amount) {
        helper.assertValueEqual(LPTestHelper.pipeAt(helper, PROVIDER, PipeFluidProvider.class).getFluidOrderManager()
            .countOrdered(kind.fluid(), ResourceType.CRAFTING), amount, "mB waiting for AE2");
    }

    private static List<ICraftingCPU> busyCpus(GameTestHelper helper) {
        return AE2BridgeTests.grid(INTERFACE, helper).getCraftingService().getCpus().stream()
            .filter(ICraftingCPU::isBusy).toList();
    }

    private static void insert(GameTestHelper helper, AEKey key, int amount) {
        insert(helper, INTERFACE, key, amount);
    }

    static void insert(GameTestHelper helper, BlockPos meInterface, AEKey key, int amount) {
        long inserted = AE2BridgeTests.grid(meInterface, helper).getStorageService().getInventory()
            .insert(key, amount, Actionable.MODULATE, IActionSource.empty());
        helper.assertValueEqual(inserted, (long) amount, key + " put into the AE2 network");
    }

    static void assertStored(GameTestHelper helper, BlockPos meInterface, AEKey key, long expected) {
        helper.assertValueEqual(AE2BridgeTests.grid(meInterface, helper).getStorageService().getInventory()
            .getAvailableStacks().get(key), expected, key + " in the AE2 network");
    }

    static void assertOffered(GameTestHelper helper, BlockPos meInterface, AEKey key, boolean expected) {
        AE2BridgeTests.assertGridReady(helper, meInterface);
        helper.assertValueEqual(AE2BridgeTests.grid(meInterface, helper).getCraftingService().canEmitFor(key), expected,
            "AE2 can order " + key);
    }

    private static Future<ICraftingPlan> beginCrafting(GameTestHelper helper, BlockPos meInterface, AEKey key,
        int amount) {
        return AE2BridgeTests.grid(meInterface, helper).getCraftingService().beginCraftingCalculation(helper.getLevel(),
            IActionSource::empty, key, amount, CalculationStrategy.REPORT_MISSING_ITEMS);
    }

    /**
     * How much {@code fluid} the network of {@code pipe} can have without making any.
     */
    static int available(PipeFluidRequestLogistics pipe, FluidIdentifier fluid) {
        return SimpleServiceLocator.logisticsFluidManager.getAvailableFluid(pipe.getRouter().getIRoutersByCost())
            .stream().filter(stack -> fluid.equals(stack.getFluid())).mapToInt(FluidIdentifierStack::getAmount).sum();
    }
}
