package logisticspipes.data.gametest;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import logisticspipes.LPConstants;
import logisticspipes.modules.ModuleCrafter;
import logisticspipes.pipes.PipeFluidRequestLogistics;
import logisticspipes.pipes.PipeItemsCraftingLogistics;
import logisticspipes.pipes.PipeItemsProviderLogistics;
import logisticspipes.pipes.PipeItemsRequestLogistics;
import logisticspipes.pipes.PipeLogisticsChassis;
import logisticspipes.pipes.PipeLogisticsChassisMk1;
import logisticspipes.pipes.basic.CoreRoutedPipe;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.request.RequestLog;
import logisticspipes.request.RequestTree;
import logisticspipes.request.resources.IResource;
import logisticspipes.routing.order.IOrderInfoProvider.ResourceType;
import logisticspipes.routing.order.LinkedLogisticsOrderList;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.world.item.LPItems;

/**
 * Crafting pipes whose recipe makes a fluid. The machine is a barrel for the ingredients and a tank for what
 * comes out, both beside the pipe, and the test does its work: it turns each log into a bucket of water.
 */
@GameTestHolder(LPConstants.ID)
@PrefixGameTestTemplate(false)
public final class FluidProductTests {

    private static final int TIMEOUT = 600;
    private static final int BUCKET = 1000;
    private static final FluidIdentifier WATER = FluidIdentifier.get(Fluids.WATER);
    private static final BlockPos LOGS = new BlockPos(1, 1, 1);
    private static final BlockPos CRAFTER = new BlockPos(2, 1, 1);
    private static final BlockPos REQUESTER = new BlockPos(3, 1, 1);
    private static final BlockPos ITEMS = new BlockPos(4, 1, 1);
    private static final BlockPos SINK = new BlockPos(5, 1, 1);

    private FluidProductTests() {
    }

    /**
     * Two and a half buckets take three logs. The half that is left over goes to the next order, which needs
     * no log for it.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidProduct(GameTestHelper helper) {
        Network network = placeNetwork(helper, 4);
        helper.onEachTick(network::work);
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper))
            .thenExecute(() -> {
                helper.assertTrue(SimpleServiceLocator.logisticsFluidManager
                    .getCraftableFluids(requester(helper).getRouter().getIRoutersByCost()).contains(WATER),
                    "The screen has to list the water");
                request(helper, 2500, true);
            })
            .thenWaitUntil(() -> LPTestHelper.assertTank(network.target(), Fluids.WATER, 2500, "Requester"))
            .thenIdle(60)
            .thenExecute(() -> {
                LPTestHelper.assertTank(network.machine(), Fluids.WATER, 500, "Machine");
                LPTestHelper.assertCount(network.logs(), Items.OAK_LOG, 1, "Provider");
                request(helper, 500, true);
            })
            .thenWaitUntil(() -> LPTestHelper.assertTank(network.target(), Fluids.WATER, 3000, "Requester"))
            .thenIdle(60)
            .thenExecute(() -> {
                LPTestHelper.assertTank(network.machine(), Fluids.WATER, 0, "Machine");
                LPTestHelper.assertCount(network.logs(), Items.OAK_LOG, 1, "Provider");
                helper.assertValueEqual(crafter(helper).getFluidOrderManager().size(), 0, "orders left");
            })
            .thenSucceed();
    }

    /**
     * What is left over goes to a pipe that takes the fluid in.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidLeftoverToSink(GameTestHelper helper) {
        Network network = placeNetwork(helper, 4);
        var sunk = LPTestHelper.placeTank(helper, SINK.south(), Fluids.EMPTY, 0);
        FluidTests.placeSink(helper, SINK, Fluids.WATER);
        helper.onEachTick(network::work);
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper))
            .thenExecute(() -> request(helper, 1300, true))
            .thenWaitUntil(() -> {
                LPTestHelper.assertTank(network.target(), Fluids.WATER, 1300, "Requester");
                LPTestHelper.assertTank(sunk, Fluids.WATER, 700, "Sink");
            })
            .thenExecute(() -> helper.assertValueEqual(crafter(helper).getFluidOrderManager().size(), 0, "orders left"))
            .thenSucceed();
    }

    /**
     * Too few logs: the order is refused, and the logs are what is missing.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidProductNotEnough(GameTestHelper helper) {
        Network network = placeNetwork(helper, 2);
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper))
            .thenExecute(() -> {
                List<IResource> missing = request(helper, 5000, false);
                helper.assertTrue(missing.stream().anyMatch(resource ->
                    resource.getAsItem().item == Items.OAK_LOG && resource.getRequestedAmount() == 3),
                    "Reported missing: " + describe(missing));
                helper.assertValueEqual(RequestTree.requestFluidPartial(WATER, 5000, requester(helper), null), 2000,
                    "mB granted");
            })
            .thenExecute(() -> helper.onEachTick(network::work))
            .thenWaitUntil(() -> LPTestHelper.assertTank(network.target(), Fluids.WATER, 2000, "Requester"))
            .thenSucceed();
    }

    /**
     * A recipe that makes a stick and a bucket of water: whichever is ordered, the other one is left over.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidAndItemProduct(GameTestHelper helper) {
        Network network = placeNetwork(helper, 4);
        crafter(helper).getLogisticsModule().dummyInventory.setItem(9, new ItemStack(Items.STICK));
        var sticks = LPTestHelper.placeBarrel(helper, ITEMS.south());
        helper.setBlock(ITEMS, Blocks.AIR);
        var requester = LPTestHelper.placePipe(helper, ITEMS,
            new PipeItemsRequestLogistics(LPItems.PIPE_REQUEST.get()));
        helper.onEachTick(() -> {
            int worked = network.work();
            for (int i = 0; i < worked; i++) {
                network.ingredients().setItem(20 + i, new ItemStack(Items.STICK,
                    network.ingredients().getItem(20 + i).getCount() + 1));
            }
        });
        helper.startSequence()
            .thenWaitUntil(() -> {
                assertReady(helper);
                LPTestHelper.assertInterestedIn(crafter(helper), Items.STICK);
                LPTestHelper.assertRouted(requester, crafter(helper));
                LPTestHelper.assertPowered(requester);
            })
            .thenExecute(() -> helper.assertTrue(LPTestHelper.request(requester, new ItemStack(Items.STICK, 2)),
                "The sticks were refused"))
            .thenWaitUntil(() -> {
                LPTestHelper.assertCount(sticks, Items.STICK, 2, "Item requester");
                LPTestHelper.assertTank(network.machine(), Fluids.WATER, 2000, "Machine");
            })
            // Two buckets are left over from the sticks, so this takes a single log.
            .thenExecute(() -> request(helper, 3000, true))
            .thenWaitUntil(() -> LPTestHelper.assertTank(network.target(), Fluids.WATER, 3000, "Requester"))
            .thenExecute(() -> LPTestHelper.assertCount(network.logs(), Items.OAK_LOG, 1, "Provider"))
            .thenSucceed();
    }

    /**
     * A fluid in the byproduct slot is not what the network can order, only what is left over.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidByproduct(GameTestHelper helper) {
        Network network = placeNetwork(helper, 4);
        LPTestHelper.addUpgrade(crafter(helper), LPItems.UPGRADE_CRAFTING_BYPRODUCT);
        setFluid(crafter(helper).getLogisticsModule(), ModuleCrafter.FLUID_BYPRODUCT_SLOT, Fluids.LAVA, 250);
        var lava = LPTestHelper.placeTank(helper, CRAFTER.above(), Fluids.EMPTY, 0);
        var sunk = LPTestHelper.placeTank(helper, SINK.south(), Fluids.EMPTY, 0);
        FluidTests.placeSink(helper, SINK, Fluids.LAVA);
        helper.onEachTick(() -> lava.tank.fill(new FluidStack(Fluids.LAVA, 250 * network.work()),
            IFluidHandler.FluidAction.EXECUTE));
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper))
            .thenExecute(() -> {
                helper.assertFalse(RequestTree.requestFluid(FluidIdentifier.get(Fluids.LAVA), 250, requester(helper), null),
                    "A byproduct cannot be ordered");
                request(helper, 2000, true);
            })
            .thenWaitUntil(() -> {
                LPTestHelper.assertTank(network.target(), Fluids.WATER, 2000, "Requester");
                LPTestHelper.assertTank(sunk, Fluids.LAVA, 500, "Sink");
            })
            .thenSucceed();
    }

    /**
     * An order, and what is left over, are kept while the pipe is away.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidProductReload(GameTestHelper helper) {
        Network network = placeNetwork(helper, 4);
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper))
            .thenExecute(() -> request(helper, 1500, true))
            .thenWaitUntil(() -> LPTestHelper.assertCount(network.ingredients(), Items.OAK_LOG, 2, "Machine"))
            .thenExecute(() -> {
                assertOrders(helper, 1500, 500);
                LPTestHelper.reload(helper, CRAFTER);
                assertOrders(helper, 0, 0);
            })
            .thenWaitUntil(() -> assertOrders(helper, 1500, 500))
            .thenIdle(60)
            .thenExecute(() -> {
                assertOrders(helper, 1500, 500);
                helper.onEachTick(network::work);
            })
            .thenWaitUntil(() -> LPTestHelper.assertTank(network.target(), Fluids.WATER, 1500, "Requester"))
            .thenIdle(60)
            .thenExecute(() -> {
                LPTestHelper.assertTank(network.target(), Fluids.WATER, 1500, "Requester");
                assertOrders(helper, 0, 500);
            })
            .thenSucceed();
    }

    /**
     * The pipe connects to a tank only while its recipe makes a fluid, and gives up its orders when it no
     * longer does.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidProductConnection(GameTestHelper helper) {
        placeNetwork(helper, 4);
        ModuleCrafter module = crafter(helper).getLogisticsModule();
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper))
            .thenExecute(() -> {
                request(helper, 1000, true);
                module.liquidAmounts.set(ModuleCrafter.FLUID_PRODUCT_SLOT, 0);
            })
            .thenWaitUntil(() -> {
                helper.assertTrue(crafter(helper).getAvailableAdjacent().fluidTanks().isEmpty(), "Still connected");
                helper.assertValueEqual(crafter(helper).getFluidOrderManager().size(), 0, "orders left");
            })
            .thenExecute(() -> module.liquidAmounts.set(ModuleCrafter.FLUID_PRODUCT_SLOT, BUCKET))
            .thenWaitUntil(() -> assertReady(helper))
            .thenSucceed();
    }

    /**
     * A crafter module in a chassis that points at a tank.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidProductChassis(GameTestHelper helper) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        FluidTests.placeBasicPipe(helper, LOGS);
        var machine = LPTestHelper.placeTank(helper, CRAFTER.north(), Fluids.EMPTY, 0);
        var chassis = LPTestHelper.placePipe(helper, CRAFTER, new PipeLogisticsChassisMk1(LPItems.PIPE_CHASSIS_MK1.get()));
        var modules = chassis.getModuleInventory(helper.getLevel().registryAccess());
        modules.setItem(0, new ItemStack(LPItems.MODULE_CRAFTER.get()));
        modules.setChanged();
        var upgrades = chassis.getModuleUpgradeManager(0).getInv();
        upgrades.setItem(0, new ItemStack(LPItems.UPGRADE_FLUID_CRAFTING.get()));
        upgrades.setChanged();
        ModuleCrafter module = (ModuleCrafter) chassis.getSubModule(0);
        setFluid(module, ModuleCrafter.FLUID_PRODUCT_SLOT, Fluids.WATER, BUCKET);
        var target = LPTestHelper.placeTank(helper, REQUESTER.south(), Fluids.EMPTY, 0);
        FluidTests.placeRequester(helper, REQUESTER);
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper, chassis))
            .thenExecute(() -> {
                request(helper, 1500, true);
                LPTestHelper.reload(helper, CRAFTER);
            })
            .thenWaitUntil(() -> assertReady(helper, LPTestHelper.pipeAt(helper, CRAFTER, PipeLogisticsChassis.class)))
            .thenExecute(() -> machine.tank.fill(new FluidStack(Fluids.WATER, 2000), IFluidHandler.FluidAction.EXECUTE))
            .thenWaitUntil(() -> LPTestHelper.assertTank(target, Fluids.WATER, 1500, "Requester"))
            .thenIdle(60)
            .thenExecute(() -> LPTestHelper.assertTank(machine, Fluids.WATER, 500, "Machine"))
            .thenSucceed();
    }

    /* Helpers */

    private record Network(BarrelBlockEntity logs, BarrelBlockEntity ingredients, LPTestBlocks.TankBlockEntity machine,
        LPTestBlocks.TankBlockEntity target) {

        /**
         * Turns the logs that have arrived into water, and returns how many there were.
         */
        int work() {
            int worked = LPTestHelper.count(ingredients, Items.OAK_LOG);
            for (int i = 0; i < ingredients.getContainerSize(); i++) {
                if (ingredients.getItem(i).is(Items.OAK_LOG)) {
                    ingredients.setItem(i, ItemStack.EMPTY);
                }
            }
            if (worked > 0) {
                machine.tank.fill(new FluidStack(Fluids.WATER, worked * BUCKET), IFluidHandler.FluidAction.EXECUTE);
            }
            return worked;
        }
    }

    private static Network placeNetwork(GameTestHelper helper, int logs) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        var stock = LPTestHelper.placeBarrel(helper, LOGS.south(), new ItemStack(Items.OAK_LOG, logs));
        LPTestHelper.placePipe(helper, LOGS, new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        var ingredients = LPTestHelper.placeBarrel(helper, CRAFTER.north());
        var machine = LPTestHelper.placeTank(helper, CRAFTER.south(), Fluids.EMPTY, 0);
        var crafter = LPTestHelper.placePipe(helper, CRAFTER,
            new PipeItemsCraftingLogistics(LPItems.PIPE_CRAFTING.get()));
        LPTestHelper.addUpgrade(crafter, LPItems.UPGRADE_FLUID_CRAFTING);
        var module = crafter.getLogisticsModule();
        module.dummyInventory.setItem(0, new ItemStack(Items.OAK_LOG));
        setFluid(module, ModuleCrafter.FLUID_PRODUCT_SLOT, Fluids.WATER, BUCKET);
        var target = LPTestHelper.placeTank(helper, REQUESTER.south(), Fluids.EMPTY, 0);
        FluidTests.placeRequester(helper, REQUESTER);
        FluidTests.placeBasicPipe(helper, ITEMS);
        return new Network(stock, ingredients, machine, target);
    }

    private static void setFluid(ModuleCrafter module, int slot, Fluid fluid, int amount) {
        module.liquidInventory.setItem(slot, LPTestHelper.fluidItem(fluid));
        module.liquidAmounts.set(slot, amount);
    }

    private static PipeItemsCraftingLogistics crafter(GameTestHelper helper) {
        return LPTestHelper.pipeAt(helper, CRAFTER, PipeItemsCraftingLogistics.class);
    }

    private static PipeFluidRequestLogistics requester(GameTestHelper helper) {
        return LPTestHelper.pipeAt(helper, REQUESTER, PipeFluidRequestLogistics.class);
    }

    private static void assertReady(GameTestHelper helper) {
        var logs = LPTestHelper.pipeAt(helper, LOGS, PipeItemsProviderLogistics.class);
        LPTestHelper.assertRouted(crafter(helper), logs);
        LPTestHelper.assertPowered(logs);
        LPTestHelper.assertInterestedIn(logs, Items.OAK_LOG);
        assertReady(helper, crafter(helper));
    }

    private static void assertReady(GameTestHelper helper, CoreRoutedPipe crafter) {
        LPTestHelper.assertRouted(requester(helper), crafter);
        LPTestHelper.assertPowered(requester(helper));
        LPTestHelper.assertPowered(crafter);
        LPTestHelper.assertInterestedIn(crafter, WATER.getItemIdentifier());
        if (crafter.getAvailableAdjacent().fluidTanks().isEmpty()) {
            throw LPTestHelper.failure("The crafting pipe is not connected to its tank");
        }
    }

    private static void assertOrders(GameTestHelper helper, int ordered, int extra) {
        var orders = crafter(helper).getFluidOrderManager();
        helper.assertValueEqual(orders.countOrdered(WATER, ResourceType.CRAFTING), ordered, "mB ordered");
        helper.assertValueEqual(orders.countOrdered(WATER, ResourceType.EXTRA), extra, "mB left over");
    }

    /**
     * Requests water as a player does, checks that the request is accepted or refused as {@code expected}, and
     * returns what was reported missing.
     */
    private static List<IResource> request(GameTestHelper helper, int amount, boolean expected) {
        MissingLog log = new MissingLog();
        boolean accepted = RequestTree.requestFluid(WATER, amount, requester(helper), log);
        helper.assertValueEqual(accepted, expected, "request accepted (missing " + describe(log.missing) + ")");
        return log.missing;
    }

    static String describe(List<IResource> resources) {
        return resources.stream()
            .map(resource -> resource.getRequestedAmount() + " " + resource.getAsItem()).toList().toString();
    }

    /**
     * Notes what a request says is missing.
     */
    static final class MissingLog implements RequestLog {

        final List<IResource> missing = new ArrayList<>();

        @Override
        public void handleMissingItems(List<IResource> resources) {
            missing.addAll(resources);
        }

        @Override
        public void handleSucessfullRequestOf(IResource item, LinkedLogisticsOrderList parts) {
        }

        @Override
        public void handleSucessfullRequestOfList(List<IResource> resources, LinkedLogisticsOrderList parts) {
        }
    }
}
