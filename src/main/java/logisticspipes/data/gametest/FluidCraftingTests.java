package logisticspipes.data.gametest;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;

import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import logisticspipes.LPConstants;
import logisticspipes.pipes.PipeFluidProvider;
import logisticspipes.pipes.PipeFluidSatellite;
import logisticspipes.pipes.PipeItemsCraftingLogistics;
import logisticspipes.pipes.PipeItemsProviderLogistics;
import logisticspipes.pipes.PipeItemsRequestLogistics;
import logisticspipes.pipes.PipeItemsSupplierLogistics;
import logisticspipes.pipes.basic.LogisticsTileGenericPipe;
import logisticspipes.request.RequestLog;
import logisticspipes.request.RequestTree;
import logisticspipes.request.resources.FluidResource;
import logisticspipes.request.resources.IResource;
import logisticspipes.request.resources.IResource.ColorCode;
import logisticspipes.routing.order.LinkedLogisticsOrderList;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.item.ItemIdentifierStack;
import logisticspipes.world.item.LPItems;
import logisticspipes.world.level.block.LPBlocks;
import logisticspipes.world.level.block.entity.LogisticsCraftingTableBlockEntity;

/**
 * Crafting pipes whose recipe needs a fluid: planks from a log in a Logistics Crafting Table, with a
 * bucket's worth of water that goes to a Fluid Satellite Pipe. Without a satellite the water has
 * nowhere to go, and the order is refused rather than made without it.
 */
@GameTestHolder(LPConstants.ID)
@PrefixGameTestTemplate(false)
public final class FluidCraftingTests {

    private static final int TIMEOUT = 600;
    private static final int BUCKET = 1000;
    private static final BlockPos CRAFTER = new BlockPos(3, 1, 1);
    private static final BlockPos SATELLITE = new BlockPos(4, 1, 1);
    private static final BlockPos REQUESTER = new BlockPos(5, 1, 1);

    private FluidCraftingTests() {
    }

    /**
     * The water goes to the satellite, the log to the crafting table, the planks to the requester.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidIngredient(GameTestHelper helper) {
        Network network = placeNetwork(helper, 4000);
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper))
            .thenExecute(() -> setSatellite(helper, false))
            .thenExecute(() -> requestPlanks(helper, 8, true))
            .thenWaitUntil(() -> {
                LPTestHelper.assertCount(network.planks(), Items.OAK_PLANKS, 8, "Requester");
                LPTestHelper.assertTank(network.satelliteTank(), Fluids.WATER, 2 * BUCKET, "Satellite");
            })
            .thenExecute(() -> LPTestHelper.assertTank(network.waterTank(), Fluids.WATER, 4000 - 2 * BUCKET,
                "Provider"))
            .thenSucceed();
    }

    /**
     * The same with a satellite of its own for the fluid slot, set through the advanced satellite
     * upgrade.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidIngredientAdvancedSatellite(GameTestHelper helper) {
        Network network = placeNetwork(helper, 4000);
        LPTestHelper.addUpgrade(crafter(helper), LPItems.UPGRADE_SATELLITE_ADVANCED);
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper))
            .thenExecute(() -> setSatellite(helper, true))
            .thenExecute(() -> requestPlanks(helper, 4, true))
            .thenWaitUntil(() -> {
                LPTestHelper.assertCount(network.planks(), Items.OAK_PLANKS, 4, "Requester");
                LPTestHelper.assertTank(network.satelliteTank(), Fluids.WATER, BUCKET, "Satellite");
            })
            .thenSucceed();
    }

    /**
     * The recipe's fluid, its amount and its satellite are kept over a reload.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidIngredientReload(GameTestHelper helper) {
        Network network = placeNetwork(helper, 4000);
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper))
            .thenExecute(() -> {
                setSatellite(helper, false);
                LPTestHelper.reload(helper, CRAFTER);
                LPTestHelper.reload(helper, SATELLITE);
            })
            .thenWaitUntil(() -> assertReady(helper))
            .thenExecute(() -> requestPlanks(helper, 4, true))
            .thenWaitUntil(() -> {
                LPTestHelper.assertCount(network.planks(), Items.OAK_PLANKS, 4, "Requester");
                LPTestHelper.assertTank(network.satelliteTank(), Fluids.WATER, BUCKET, "Satellite");
            })
            .thenSucceed();
    }

    /**
     * A supplier keeps asking for planks that cannot be made, until {@code /data merge} sets the
     * satellite of the crafting pipe. That puts a new pipe in the block, which the network has to
     * ask from then on: the old one still refuses.
     */
    // The supplier asks again up to 600 ticks later.
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = 3 * TIMEOUT)
    public static void satelliteSetByCommand(GameTestHelper helper) {
        Network network = placeNetwork(helper, 4000);
        helper.setBlock(REQUESTER, Blocks.AIR);
        var supplier = LPTestHelper.placePipe(helper, REQUESTER,
            new PipeItemsSupplierLogistics(LPItems.PIPE_SUPPLIER.get()));
        supplier.getLogisticsModule().inventory.setItem(0, new ItemStack(Items.OAK_PLANKS, 8));
        // Held here, as the garbage collector decides when it is really gone.
        var replaced = crafter(helper);
        helper.startSequence()
            .thenIdle(200)
            .thenExecute(() -> {
                helper.assertTrue(supplier.getLogisticsModule().isRequestFailed(), "The supplier has to ask in vain");
                var table = LPTestHelper.blockEntity(helper, CRAFTER, LogisticsTileGenericPipe.class);
                var registries = helper.getLevel().registryAccess();
                var tag = table.saveWithoutMetadata(registries);
                tag.putString("liquidSatelliteId",
                    LPTestHelper.pipeAt(helper, SATELLITE, PipeFluidSatellite.class).getRouter().getId().toString());
                table.loadWithComponents(tag, registries);
                table.setChanged();
                helper.assertTrue(crafter(helper) != replaced, "The pipe has to be a new one");
            })
            .thenIdle(20)
            .thenExecute(() -> helper.assertTrue(crafter(helper).getRouter().getPipe() == crafter(helper),
                "The network still knows the old pipe"))
            .thenWaitUntil(() -> {
                LPTestHelper.assertCount(network.planks(), Items.OAK_PLANKS, 8, "Supplier");
                LPTestHelper.assertTank(network.satelliteTank(), Fluids.WATER, 2 * BUCKET, "Satellite");
            })
            .thenSucceed();
    }

    /**
     * Without a fluid satellite the order is refused, nothing moves, and the player is told which fluid
     * has nowhere to go.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidIngredientWithoutSatellite(GameTestHelper helper) {
        refusedWithoutSatellite(helper, false);
    }

    /**
     * The same with the advanced satellite upgrade, where each fluid slot has a satellite of its own.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidIngredientWithoutAdvancedSatellite(GameTestHelper helper) {
        refusedWithoutSatellite(helper, true);
    }

    private static void refusedWithoutSatellite(GameTestHelper helper, boolean advanced) {
        Network network = placeNetwork(helper, 4000);
        if (advanced) {
            LPTestHelper.addUpgrade(crafter(helper), LPItems.UPGRADE_SATELLITE_ADVANCED);
        }
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper))
            .thenExecute(() -> {
                List<IResource> missing = requestPlanks(helper, 8, false);
                FluidResource water = missingWater(missing);
                helper.assertValueEqual(water.getRequestedAmount(), 2 * BUCKET, "mB reported missing");
                String text = water.getDisplayText(ColorCode.NONE);
                helper.assertTrue(text.contains("satellite"), "The message does not say what is wrong: " + text);
            })
            .thenIdle(60)
            .thenExecute(() -> {
                LPTestHelper.assertCount(network.planks(), Items.OAK_PLANKS, 0, "Requester");
                LPTestHelper.assertTank(network.waterTank(), Fluids.WATER, 4000, "Provider");
            })
            .thenSucceed();
    }

    /**
     * With a satellite but too little water, the order is refused for the water as for any ingredient.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidIngredientNotEnough(GameTestHelper helper) {
        placeNetwork(helper, 500);
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper))
            .thenExecute(() -> setSatellite(helper, false))
            .thenExecute(() -> {
                FluidResource water = missingWater(requestPlanks(helper, 4, false));
                helper.assertValueEqual(water.getRequestedAmount(), 500, "mB reported missing");
                String text = water.getDisplayText(ColorCode.NONE);
                helper.assertFalse(text.contains("satellite"), "The satellite is not the problem here: " + text);
            })
            .thenSucceed();
    }

    /* Helpers */

    private record Network(net.minecraft.world.level.block.entity.BarrelBlockEntity planks,
        LPTestBlocks.TankBlockEntity waterTank, LPTestBlocks.TankBlockEntity satelliteTank) {
    }

    /**
     * Logs and water to take, a crafting pipe that makes planks from a log and a bucket's worth of
     * water, a fluid satellite it does not know of yet, and a request pipe.
     */
    private static Network placeNetwork(GameTestHelper helper, int water) {
        helper.setBlock(CRAFTER.north(), LPBlocks.CRAFTER.get());
        var table = LPTestHelper.blockEntity(helper, CRAFTER.north(), LogisticsCraftingTableBlockEntity.class);
        table.matrix.setItem(0, new ItemStack(Items.OAK_LOG));
        table.cacheRecipe();
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        BlockPos logs = new BlockPos(1, 1, 1);
        LPTestHelper.placeBarrel(helper, logs.south(), new ItemStack(Items.OAK_LOG, 4));
        LPTestHelper.placePipe(helper, logs, new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        BlockPos fluids = new BlockPos(2, 1, 1);
        var waterTank = LPTestHelper.placeTank(helper, fluids.south(), Fluids.WATER, water);
        LPTestHelper.placePipe(helper, fluids, new PipeFluidProvider(LPItems.PIPE_FLUID_PROVIDER.get()));
        var crafter = LPTestHelper.placePipe(helper, CRAFTER,
            new PipeItemsCraftingLogistics(LPItems.PIPE_CRAFTING.get()));
        LPTestHelper.addUpgrade(crafter, LPItems.UPGRADE_FLUID_CRAFTING);
        var satelliteTank = LPTestHelper.placeTank(helper, SATELLITE.south(), Fluids.EMPTY, 0);
        var satellite = LPTestHelper.placePipe(helper, SATELLITE,
            new PipeFluidSatellite(LPItems.PIPE_FLUID_SATELLITE.get()));
        satellite.setSatellitePipeName("water");
        satellite.ensureAllSatelliteStatus();
        var planks = LPTestHelper.placeBarrel(helper, REQUESTER.south());
        LPTestHelper.placePipe(helper, REQUESTER, new PipeItemsRequestLogistics(LPItems.PIPE_REQUEST.get()));

        var module = crafter.getLogisticsModule();
        module.dummyInventory.setItem(0, new ItemStack(Items.OAK_LOG));
        module.dummyInventory.setItem(9, new ItemStack(Items.OAK_PLANKS, 4));
        module.liquidInventory.setItem(0, LPTestHelper.fluidItem(Fluids.WATER));
        module.liquidAmounts.set(0, BUCKET);
        return new Network(planks, waterTank, satelliteTank);
    }

    private static PipeItemsCraftingLogistics crafter(GameTestHelper helper) {
        return LPTestHelper.pipeAt(helper, CRAFTER, PipeItemsCraftingLogistics.class);
    }

    private static void setSatellite(GameTestHelper helper, boolean advanced) {
        var satellite = LPTestHelper.pipeAt(helper, SATELLITE, PipeFluidSatellite.class).getRouter().getId();
        var module = crafter(helper).getLogisticsModule();
        if (advanced) {
            module.setAdvancedFluidSatelliteUUID(0, satellite);
        } else {
            module.setFluidSatelliteUUID(satellite);
        }
    }

    private static void assertReady(GameTestHelper helper) {
        var requester = LPTestHelper.pipeAt(helper, REQUESTER, PipeItemsRequestLogistics.class);
        var crafter = crafter(helper);
        var satellite = LPTestHelper.pipeAt(helper, SATELLITE, PipeFluidSatellite.class);
        var logs = LPTestHelper.pipeAt(helper, new BlockPos(1, 1, 1), PipeItemsProviderLogistics.class);
        var fluids = LPTestHelper.pipeAt(helper, new BlockPos(2, 1, 1), PipeFluidProvider.class);
        LPTestHelper.assertRouted(requester, crafter);
        LPTestHelper.assertRouted(crafter, satellite);
        LPTestHelper.assertRouted(crafter, logs);
        LPTestHelper.assertRouted(satellite, fluids);
        LPTestHelper.assertPowered(requester);
        LPTestHelper.assertPowered(crafter);
        LPTestHelper.assertPowered(satellite);
        LPTestHelper.assertPowered(logs);
        LPTestHelper.assertPowered(fluids);
        LPTestHelper.assertInterestedIn(crafter, Items.OAK_PLANKS);
        LPTestHelper.assertInterestedIn(logs, Items.OAK_LOG);
        LPTestHelper.assertInterestedIn(fluids, FluidIdentifier.get(Fluids.WATER).getItemIdentifier());
    }

    /**
     * Requests planks as a player does, checks that the request is accepted or refused as
     * {@code expected}, and returns what was reported missing.
     */
    private static List<IResource> requestPlanks(GameTestHelper helper, int amount, boolean expected) {
        List<IResource> missing = new ArrayList<>();
        boolean accepted = RequestTree.request(
            ItemIdentifierStack.getFromStack(new ItemStack(Items.OAK_PLANKS, amount)),
            LPTestHelper.pipeAt(helper, REQUESTER, PipeItemsRequestLogistics.class), new RequestLog() {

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
            }, null);
        helper.assertValueEqual(accepted, expected, "request accepted (missing " + describe(missing) + ")");
        return missing;
    }

    private static FluidResource missingWater(List<IResource> missing) {
        for (IResource resource : missing) {
            if (resource instanceof FluidResource fluid
                && fluid.getFluid().equals(FluidIdentifier.get(Fluids.WATER))) {
                return fluid;
            }
        }
        throw LPTestHelper.failure("The water was not reported missing, only %s", describe(missing));
    }

    private static String describe(List<IResource> resources) {
        return resources.stream()
            .map(resource -> resource.getRequestedAmount() + " " + resource.getAsItem()).toList().toString();
    }
}
