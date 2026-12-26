package logisticspipes.data.gametest;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.function.Predicate;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;

import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import mekanism.api.MekanismAPI;
import mekanism.api.RelativeSide;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.radiation.IRadiationManager;
import mekanism.common.lib.transmitter.TransmissionType;
import mekanism.common.registries.MekanismBlocks;
import mekanism.common.registries.MekanismFluids;
import mekanism.common.tile.TileEntityChemicalTank;
import mekanism.common.tile.TileEntityRadioactiveWasteBarrel;
import mekanism.common.tile.component.config.DataType;
import mekanism.common.tile.machine.TileEntityElectrolyticSeparator;

import logisticspipes.LPConstants;
import logisticspipes.interfaces.ITankUtil;
import logisticspipes.modules.ModuleCrafter;
import logisticspipes.network.NewGuiHandler;
import logisticspipes.network.guis.pipe.FluidBasicGui;
import logisticspipes.pipes.PipeFluidBasic;
import logisticspipes.pipes.PipeFluidExtractor;
import logisticspipes.pipes.PipeFluidInsertion;
import logisticspipes.pipes.PipeFluidRequestLogistics;
import logisticspipes.pipes.PipeFluidSatellite;
import logisticspipes.pipes.PipeFluidSupplierMk2;
import logisticspipes.pipes.PipeFluidSupplierMk2.MinMode;
import logisticspipes.pipes.PipeFluidTerminus;
import logisticspipes.pipes.PipeFluidUtil;
import logisticspipes.pipes.PipeItemsCraftingLogistics;
import logisticspipes.pipes.PipeItemsProviderLogistics;
import logisticspipes.pipes.PipeItemsRequestLogistics;
import logisticspipes.pipes.basic.CoreRoutedPipe;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.request.RequestTree;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.FluidIdentifierStack;
import logisticspipes.world.item.LPItems;
import logisticspipes.world.level.block.LPBlocks;
import logisticspipes.world.level.block.entity.LogisticsCraftingTableBlockEntity;
import network.rs485.logisticspipes.FluidSinkPipe;

/**
 * Mekanism's chemicals in the fluid pipes, with Mekanism's own blocks at the ends. Not marked
 * {@code @GameTestHolder}, as it can only be loaded with Mekanism; see {@link LPGameTests}.
 */
@PrefixGameTestTemplate(false)
public final class ChemicalTests {

    private static final int TIMEOUT = 600;
    private static final int LONG_TIMEOUT = 4000;
    private static final int BUCKET = 1000;
    private static final int TANK = 64_000;
    private static final int BARREL = 512_000;

    private static final FluidIdentifier HYDROGEN = chemical("hydrogen");
    private static final FluidIdentifier OXYGEN = chemical("oxygen");
    private static final FluidIdentifier WASTE = chemical("nuclear_waste");

    private static final BlockPos PROVIDER = new BlockPos(1, 1, 1);
    private static final BlockPos REQUESTER = new BlockPos(5, 1, 1);

    private ChemicalTests() {
    }

    /* Requests */

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void chemicalRequestGas(GameTestHelper helper) {
        request(helper, HYDROGEN);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void chemicalRequestInfusion(GameTestHelper helper) {
        request(helper, chemical("redstone"));
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void chemicalRequestPigment(GameTestHelper helper) {
        request(helper, chemical("red"));
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void chemicalRequestSlurry(GameTestHelper helper) {
        request(helper, chemical("dirty_iron"));
    }

    private static void request(GameTestHelper helper, FluidIdentifier wanted) {
        helper.assertTrue(SimpleServiceLocator.chemicals.getAllChemicals().contains(wanted.chemical),
            wanted + " is not in the game");
        placeLine(helper, wanted, 16_000, wanted, 0);
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper, wanted))
            .thenExecute(() -> {
                var requester = requester(helper);
                helper.assertValueEqual(available(requester, wanted), 16_000, "mB offered");
                helper.assertFalse(RequestTree.requestFluid(wanted, 17_000, requester, null),
                    "More than there is was promised");
                helper.assertTrue(RequestTree.requestFluid(wanted, 12_000, requester, null), "The request was refused");
                helper.assertFalse(RequestTree.requestFluid(wanted, 5000, requester, null),
                    "The same content was promised twice");
            })
            .thenWaitUntil(() -> assertTank(helper, REQUESTER.south(), wanted, 12_000))
            .thenIdle(60)
            .thenExecute(() -> {
                assertTank(helper, REQUESTER.south(), wanted, 12_000);
                assertTank(helper, PROVIDER.south(), wanted, 4000);
            })
            .thenSucceed();
    }

    /**
     * Mekanism has a fluid and a chemical of the name mekanism:hydrogen. Each goes where it belongs.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void chemicalIsNotTheFluidOfThatName(GameTestHelper helper) {
        var liquid = FluidIdentifier.get(MekanismFluids.HYDROGEN.get());
        helper.assertValueEqual(liquid.getFluidID(), HYDROGEN.getFluidID(), "id");
        helper.assertFalse(liquid.equals(HYDROGEN) || HYDROGEN.equals(liquid) || liquid.compareTo(HYDROGEN) == 0,
            "The fluid counts as the chemical");
        placeLine(helper, HYDROGEN, 4000, HYDROGEN, 0);
        BlockPos liquidPos = new BlockPos(6, 1, 1);
        var liquidTank = LPTestHelper.placeTank(helper, liquidPos.south(), MekanismFluids.HYDROGEN.get(), 4000);
        FluidTests.placeProvider(helper, liquidPos);
        var target = LPTestHelper.placeTank(helper, REQUESTER.north(), Fluids.EMPTY, 0);
        helper.startSequence()
            .thenWaitUntil(() -> {
                assertReady(helper, HYDROGEN);
                FluidTests.assertProvides(requester(helper), pipe(helper, liquidPos),
                    MekanismFluids.HYDROGEN.get());
            })
            .thenExecute(() -> {
                helper.assertTrue(RequestTree.requestFluid(HYDROGEN, 3000, requester(helper), null), "Gas refused");
                helper.assertTrue(RequestTree.requestFluid(liquid, 2000, requester(helper), null), "Liquid refused");
                helper.assertFalse(RequestTree.requestFluid(HYDROGEN, 2000, requester(helper), null),
                    "Liquid was promised as gas");
            })
            .thenWaitUntil(() -> {
                assertTank(helper, REQUESTER.south(), HYDROGEN, 3000);
                LPTestHelper.assertTank(target, MekanismFluids.HYDROGEN.get(), 2000, "Fluid tank");
            })
            .thenExecute(() -> {
                assertTank(helper, PROVIDER.south(), HYDROGEN, 1000);
                LPTestHelper.assertTank(liquidTank, MekanismFluids.HYDROGEN.get(), 2000, "Liquid provider");
            })
            .thenSucceed();
    }

    /**
     * The provider goes while the order is not finished. What was not sent stays in the tank, what was
     * arrives.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void chemicalOrderCancelled(GameTestHelper helper) {
        placeLine(helper, HYDROGEN, 60_000, HYDROGEN, 0);
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper, HYDROGEN))
            .thenExecute(() -> request(helper, HYDROGEN, 50_000))
            .thenWaitUntil(() -> assertTravelling(helper, 3))
            .thenExecute(() -> {
                var orders = ((logisticspipes.pipes.basic.fluid.FluidRoutedPipe) pipe(helper, PROVIDER))
                    .getFluidOrderManager();
                while (orders.hasOrders(logisticspipes.routing.order.IOrderInfoProvider.ResourceType.PROVIDER)) {
                    orders.sendFailed();
                }
            })
            .thenIdle(200)
            .thenExecute(() -> helper.assertValueEqual(
                amount(helper, PROVIDER.south(), HYDROGEN) + amount(helper, REQUESTER.south(), HYDROGEN), 60_000,
                "mB in the two tanks"))
            .thenSucceed();
    }

    /* Extracting, sinking, inserting */

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void chemicalToMatchingSink(GameTestHelper helper) {
        sink(helper, true, true);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void chemicalToTerminus(GameTestHelper helper) {
        sink(helper, false, true);
    }

    /**
     * Nobody wants it: it stays in the tank and in the extractor.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void chemicalNoMatchingSink(GameTestHelper helper) {
        sink(helper, false, false);
    }

    private static void sink(GameTestHelper helper, boolean withSink, boolean withTerminus) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        placeTank(helper, PROVIDER.south(), HYDROGEN, 4000);
        var extractor = LPTestHelper.placePipe(helper, PROVIDER,
            new PipeFluidExtractor(LPItems.PIPE_FLUID_EXTRACTOR.get()));
        BlockPos terminusPos = new BlockPos(2, 1, 1);
        BlockPos sinkPos = new BlockPos(3, 1, 1);
        BlockPos otherPos = new BlockPos(4, 1, 1);
        BlockPos fluidPos = new BlockPos(5, 1, 1);
        for (BlockPos pos : new BlockPos[] {terminusPos, sinkPos, otherPos}) {
            placeTank(helper, pos.south(), HYDROGEN, 0);
        }
        // Set to hydrogen, but there is only a tank for fluids beside it.
        var fluidTank = LPTestHelper.placeTank(helper, fluidPos.south(), Fluids.EMPTY, 0);
        placeSink(helper, terminusPos, new PipeFluidTerminus(LPItems.PIPE_FLUID_TERMINUS.get()),
            withTerminus ? HYDROGEN : OXYGEN);
        placeSink(helper, sinkPos, newSink(), withSink ? HYDROGEN : OXYGEN);
        placeSink(helper, otherPos, newSink(), OXYGEN);
        placeSink(helper, fluidPos, newSink(), HYDROGEN);
        helper.startSequence()
            .thenWaitUntil(() -> {
                for (BlockPos pos : new BlockPos[] {terminusPos, sinkPos, otherPos, fluidPos}) {
                    LPTestHelper.assertRouted(extractor, pipe(helper, pos));
                    LPTestHelper.assertPowered(pipe(helper, pos));
                }
                LPTestHelper.assertPowered(extractor);
            })
            .thenIdle(200)
            .thenWaitUntil(() -> {
                assertTank(helper, sinkPos.south(), HYDROGEN, withSink ? 4000 : 0);
                assertTank(helper, terminusPos.south(), HYDROGEN, withTerminus && !withSink ? 4000 : 0);
                assertTank(helper, otherPos.south(), HYDROGEN, 0);
                LPTestHelper.assertTank(fluidTank, Fluids.EMPTY, 0, "Fluid tank");
                helper.assertValueEqual(amount(helper, PROVIDER.south(), HYDROGEN)
                    + FluidTests.transport(extractor).getSideTank(Direction.SOUTH, HYDROGEN).getAmount(HYDROGEN),
                    withSink || withTerminus ? 0 : 4000, "mB left");
            })
            .thenSucceed();
    }

    /**
     * A Mekanism tank that ejects pushes its content into an insertion pipe, and into no other pipe.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void chemicalEjectedIntoPipe(GameTestHelper helper) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        var source = placeTank(helper, PROVIDER.south(), HYDROGEN, 7000);
        source.getConfig().getConfig(TransmissionType.CHEMICAL).setEjecting(true);
        var insertion = LPTestHelper.placePipe(helper, PROVIDER,
            new PipeFluidInsertion(LPItems.PIPE_FLUID_INSERTION.get()));
        BlockPos sinkPos = new BlockPos(3, 1, 1);
        // Set to another chemical, so that it has no reason to pull or take any.
        placeSink(helper, new BlockPos(2, 1, 1), newSink(), OXYGEN);
        placeTank(helper, sinkPos.south(), HYDROGEN, 0);
        placeSink(helper, sinkPos, newSink(), HYDROGEN);
        helper.startSequence()
            .thenWaitUntil(() -> {
                LPTestHelper.assertRouted(insertion, pipe(helper, sinkPos));
                LPTestHelper.assertPowered(insertion);
                LPTestHelper.assertPowered(pipe(helper, sinkPos));
            })
            .thenWaitUntil(() -> assertTank(helper, sinkPos.south(), HYDROGEN, 7000))
            .thenExecute(() -> assertTank(helper, PROVIDER.south(), HYDROGEN, 0))
            .thenSucceed();
    }

    /* Keeping stock */

    /**
     * A supplier with a chemical tank on one side and a fluid tank on the other: only the chemical tank
     * is filled, up to the amount and no further.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = 1500)
    public static void chemicalStock(GameTestHelper helper) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        placeTank(helper, PROVIDER.south(), HYDROGEN, 20_000);
        FluidTests.placeProvider(helper, PROVIDER);
        FluidTests.placeBasicPipe(helper, new BlockPos(2, 1, 1));
        BlockPos supplierPos = new BlockPos(3, 1, 1);
        placeTank(helper, supplierPos.south(), HYDROGEN, 1000);
        LPTestHelper.placeTank(helper, supplierPos.north(), Fluids.EMPTY, 0);
        placeSupplier(helper, supplierPos, HYDROGEN, 9000);
        helper.startSequence()
            .thenWaitUntil(() -> assertTank(helper, supplierPos.south(), HYDROGEN, 9000))
            .thenIdle(220)
            .thenExecute(() -> {
                assertTank(helper, supplierPos.south(), HYDROGEN, 9000);
                assertTank(helper, PROVIDER.south(), HYDROGEN, 12_000);
            })
            .thenSucceed();
    }

    /* Side settings */

    /**
     * A side set to output gives, and a side set to input takes, but not the other way round.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void chemicalSideSettings(GameTestHelper helper) {
        placeLine(helper, HYDROGEN, 8000, HYDROGEN, 0);
        setSides(helper, PROVIDER.south(), DataType.OUTPUT);
        setSides(helper, REQUESTER.south(), DataType.INPUT);
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper, HYDROGEN))
            .thenExecute(() -> {
                helper.assertFalse(tankUtil(helper, PROVIDER.south()).canHold(HYDROGEN), "The output takes");
                helper.assertFalse(tankUtil(helper, REQUESTER.south()).canDrain(HYDROGEN), "The input gives");
                request(helper, HYDROGEN, 3000);
            })
            .thenWaitUntil(() -> assertTank(helper, REQUESTER.south(), HYDROGEN, 3000))
            // From here on the provider's tank only takes: it has nothing to offer any more.
            .thenExecute(() -> setSides(helper, PROVIDER.south(), DataType.INPUT))
            .thenExecute(() -> {
                helper.assertValueEqual(available(requester(helper), HYDROGEN), 0, "mB offered from an input");
                helper.assertFalse(RequestTree.requestFluid(HYDROGEN, 1000, requester(helper), null),
                    "An input side was promised");
                setSides(helper, PROVIDER.south(), DataType.NONE);
                helper.assertValueEqual(available(requester(helper), HYDROGEN), 0, "mB offered from a closed side");
            })
            .thenSucceed();
    }

    /**
     * An Electrolytic Separator: water goes in through a supplier, and hydrogen and oxygen come out at
     * its two outputs, each into its own tank.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = 2500)
    public static void chemicalSeparator(GameTestHelper helper) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 4));
        BlockPos machinePos = new BlockPos(4, 1, 2);
        helper.setBlock(machinePos, MekanismBlocks.ELECTROLYTIC_SEPARATOR.get());
        var machine = LPTestHelper.blockEntity(helper, machinePos, TileEntityElectrolyticSeparator.class);
        machine.getEnergyContainer().setEnergy(machine.getEnergyContainer().getMaxEnergy());
        for (TransmissionType type : new TransmissionType[] {TransmissionType.FLUID, TransmissionType.CHEMICAL}) {
            var config = machine.getConfig().getConfig(type);
            config.setEjecting(false);
            for (RelativeSide side : RelativeSide.values()) {
                Direction direction = side.getDirection(machine.getDirection());
                config.setDataType(type == TransmissionType.FLUID
                    ? direction == Direction.SOUTH ? DataType.INPUT : DataType.NONE
                    : direction == Direction.WEST ? DataType.OUTPUT_1
                        : direction == Direction.EAST ? DataType.OUTPUT_2 : DataType.NONE, side);
                machine.getConfig().sideChanged(type, side);
            }
        }
        for (int x = 1; x < 8; x++) {
            if (x != 1 && x != 4 && x != 7) {
                FluidTests.placeBasicPipe(helper, new BlockPos(x, 1, 4));
            }
        }
        LPTestHelper.placeTank(helper, new BlockPos(1, 1, 5), Fluids.WATER, 16_000);
        FluidTests.placeProvider(helper, new BlockPos(1, 1, 4));
        FluidTests.placeBasicPipe(helper, new BlockPos(4, 1, 4));
        placeSupplier(helper, new BlockPos(4, 1, 3), FluidIdentifier.get(Fluids.WATER), 4000);
        for (int x : new int[] {3, 5}) {
            FluidTests.placeBasicPipe(helper, new BlockPos(x, 1, 3));
            LPTestHelper.placePipe(helper, new BlockPos(x, 1, 2),
                new PipeFluidExtractor(LPItems.PIPE_FLUID_EXTRACTOR.get()));
        }
        BlockPos hydrogenPos = new BlockPos(7, 1, 4);
        BlockPos oxygenPos = new BlockPos(6, 1, 5);
        placeTank(helper, hydrogenPos.south(), HYDROGEN, 0);
        placeSink(helper, hydrogenPos, newSink(), HYDROGEN);
        placeTank(helper, oxygenPos.south(), OXYGEN, 0);
        placeSink(helper, oxygenPos, newSink(), OXYGEN);
        helper.startSequence()
            .thenWaitUntil(() -> {
                machine.getEnergyContainer().setEnergy(machine.getEnergyContainer().getMaxEnergy());
                helper.assertTrue(amount(helper, hydrogenPos.south(), HYDROGEN) >= 400,
                    "Hydrogen: " + content(helper, hydrogenPos.south()) + ", water in the machine: "
                        + machine.fluidTank.getFluidAmount());
                helper.assertTrue(amount(helper, oxygenPos.south(), OXYGEN) >= 200,
                    "Oxygen: " + content(helper, oxygenPos.south()));
            })
            .thenSucceed();
    }

    /* Crafting */

    /**
     * Hydrogen as an ingredient of a crafting pipe goes to its fluid satellite.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = 1000)
    public static void chemicalIngredient(GameTestHelper helper) {
        BlockPos crafterPos = new BlockPos(3, 1, 1);
        BlockPos satellitePos = new BlockPos(4, 1, 1);
        BlockPos logsPos = new BlockPos(2, 1, 1);
        helper.setBlock(crafterPos.north(), LPBlocks.CRAFTER.get());
        var table = LPTestHelper.blockEntity(helper, crafterPos.north(), LogisticsCraftingTableBlockEntity.class);
        table.matrix.setItem(0, new ItemStack(Items.OAK_LOG));
        table.cacheRecipe();
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        placeTank(helper, PROVIDER.south(), HYDROGEN, 4000);
        FluidTests.placeProvider(helper, PROVIDER);
        LPTestHelper.placeBarrel(helper, logsPos.south(), new ItemStack(Items.OAK_LOG, 4));
        LPTestHelper.placePipe(helper, logsPos, new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        var crafter = LPTestHelper.placePipe(helper, crafterPos,
            new PipeItemsCraftingLogistics(LPItems.PIPE_CRAFTING.get()));
        LPTestHelper.addUpgrade(crafter, LPItems.UPGRADE_FLUID_CRAFTING);
        placeTank(helper, satellitePos.south(), HYDROGEN, 0);
        var satellite = LPTestHelper.placePipe(helper, satellitePos,
            new PipeFluidSatellite(LPItems.PIPE_FLUID_SATELLITE.get()));
        satellite.setSatellitePipeName("chemicals");
        satellite.ensureAllSatelliteStatus();
        var planks = LPTestHelper.placeBarrel(helper, REQUESTER.south());
        var requester = LPTestHelper.placePipe(helper, REQUESTER,
            new PipeItemsRequestLogistics(LPItems.PIPE_REQUEST.get()));
        var module = crafter.getLogisticsModule();
        module.dummyInventory.setItem(0, new ItemStack(Items.OAK_LOG));
        module.dummyInventory.setItem(9, new ItemStack(Items.OAK_PLANKS, 4));
        module.liquidInventory.setItem(0, HYDROGEN.getItemIdentifier().makeNormalStack(1));
        module.liquidAmounts.set(0, BUCKET);
        helper.startSequence()
            .thenWaitUntil(() -> {
                for (BlockPos pos : new BlockPos[] {PROVIDER, logsPos, crafterPos, satellitePos}) {
                    LPTestHelper.assertRouted(requester, pipe(helper, pos));
                    LPTestHelper.assertPowered(pipe(helper, pos));
                }
                LPTestHelper.assertInterestedIn(pipe(helper, crafterPos), Items.OAK_PLANKS);
                LPTestHelper.assertInterestedIn(pipe(helper, logsPos), Items.OAK_LOG);
                LPTestHelper.assertInterestedIn(pipe(helper, PROVIDER), HYDROGEN.getItemIdentifier());
            })
            .thenExecute(() -> {
                module.setFluidSatelliteUUID(satellite.getRouter().getId());
                helper.assertTrue(LPTestHelper.request(requester, new ItemStack(Items.OAK_PLANKS, 8)),
                    "The request was refused");
            })
            .thenWaitUntil(() -> {
                LPTestHelper.assertCount(planks, Items.OAK_PLANKS, 8, "Requester");
                assertTank(helper, satellitePos.south(), HYDROGEN, 2 * BUCKET);
                assertTank(helper, PROVIDER.south(), HYDROGEN, 2 * BUCKET);
            })
            .thenExecute(() -> helper.assertFalse(
                LPTestHelper.request(requester, new ItemStack(Items.OAK_PLANKS, 12)),
                "Planks were promised without enough hydrogen"))
            .thenSucceed();
    }

    /* Reloading */

    /**
     * The content of every tank of a pipe, for each chemical in the game and for one that is not.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM)
    public static void chemicalsInPipeReload(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, 1, 3);
        placeSink(helper, pos, newSink(), HYDROGEN);
        var all = new java.util.ArrayList<>(SimpleServiceLocator.chemicals.getAllChemicals());
        helper.assertTrue(all.size() > 50, "Only " + all.size() + " chemicals found");
        all.add(ResourceLocation.fromNamespaceAndPath("removed_mod", "strange_gas"));
        for (ResourceLocation id : all) {
            var chemical = FluidIdentifier.getChemical(id);
            var before = FluidTests.transport(pipe(helper, pos));
            before.getInnerTank(chemical).empty();
            before.getInnerTank(chemical).fill(chemical.makeFluidIdentifierStack(700), true);
            before.getSideTank(Direction.UP, chemical).empty();
            before.getSideTank(Direction.UP, chemical).fill(chemical.makeFluidIdentifierStack(300), true);
            before.internalTank.setFluid(new net.neoforged.neoforge.fluids.FluidStack(Fluids.WATER, 50));
            LPTestHelper.reload(helper, pos);
            var after = FluidTests.transport(pipe(helper, pos));
            helper.assertTrue(after != before, "The pipe was not reloaded");
            helper.assertValueEqual(after.getInnerTank(chemical).getAmount(chemical), 700, "mB of " + id);
            helper.assertValueEqual(after.getSideTank(Direction.UP, chemical).getAmount(chemical), 300,
                "mB of " + id + " at the side");
            helper.assertValueEqual(after.internalTank.getFluidAmount(), 50, "mB of water beside it");
            var container = FluidLossTests.content(container(chemical, 1234));
            helper.assertTrue(container.getFluid().equals(chemical) && container.getAmount() == 1234,
                id + " does not come back out of its container");
        }
        var sink = LPTestHelper.pipeAt(helper, pos, PipeFluidBasic.class);
        helper.assertTrue(HYDROGEN.equals(FluidIdentifier.get(sink.getSinkInv().getItem(0))), "The filter is lost");
        // Not left behind for the platform's clean-up to release.
        FluidTests.transport(pipe(helper, pos)).getInnerTanks().forEach(tank -> tank.empty());
        helper.succeed();
    }

    /**
     * Saved and loaded with an order half done and hydrogen under way: exactly what was ordered arrives.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void chemicalOrderRestart(GameTestHelper helper) {
        placeLine(helper, HYDROGEN, 50_000, HYDROGEN, 0);
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper, HYDROGEN))
            .thenExecute(() -> request(helper, HYDROGEN, 40_000))
            .thenWaitUntil(() -> assertTravelling(helper, 3))
            .thenExecute(() -> KeptContentTests.reloadArea(helper))
            .thenIdle(3)
            .thenExecute(() -> KeptContentTests.reloadArea(helper))
            .thenWaitUntil(() -> assertTank(helper, REQUESTER.south(), HYDROGEN, 40_000))
            .thenIdle(100)
            .thenExecute(() -> {
                assertTank(helper, REQUESTER.south(), HYDROGEN, 40_000);
                assertTank(helper, PROVIDER.south(), HYDROGEN, 10_000);
                KeptContentTests.assertNothingDropped(helper);
            })
            .thenSucceed();
    }

    /**
     * After a server restart the chunk with the far end starts later than the rest, twice. Everything
     * waits for it: what travels, what is not sent yet, and the rest of the order.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = LONG_TIMEOUT)
    public static void chemicalFarEndStartsLater(GameTestHelper helper) {
        farEnd(helper, HYDROGEN, FarEnd.LATE);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = LONG_TIMEOUT)
    public static void chemicalFarEndNeverStarts(GameTestHelper helper) {
        farEnd(helper, HYDROGEN, FarEnd.NEVER);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = LONG_TIMEOUT)
    public static void chemicalFarEndRemovedAfterStart(GameTestHelper helper) {
        farEnd(helper, HYDROGEN, FarEnd.REMOVED);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = LONG_TIMEOUT)
    public static void radioactiveFarEndStartsLater(GameTestHelper helper) {
        farEnd(helper, WASTE, FarEnd.LATE);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = LONG_TIMEOUT)
    public static void radioactiveFarEndNeverStarts(GameTestHelper helper) {
        farEnd(helper, WASTE, FarEnd.NEVER);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = LONG_TIMEOUT)
    public static void radioactiveFarEndRemovedAfterStart(GameTestHelper helper) {
        farEnd(helper, WASTE, FarEnd.REMOVED);
    }

    /**
     * The far end starts while the routing threads are busy. What waits for it goes on by itself.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, batch = "busyChemicals", timeoutTicks = LONG_TIMEOUT)
    public static void chemicalsGoOnWhenRoutingIsBusy(GameTestHelper helper) {
        placeLine(helper, HYDROGEN, 40_000, HYDROGEN, 0);
        Runnable[] start = new Runnable[1];
        CountDownLatch release = new CountDownLatch(1);
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper, HYDROGEN))
            .thenExecute(() -> request(helper, HYDROGEN, 30_000))
            .thenWaitUntil(() -> assertTravelling(helper, 2))
            .thenExecute(() -> start[0] = KeptContentTests.restart(helper, pos -> pos.getX() >= 3))
            .thenIdle(150)
            .thenExecute(() -> {
                KeptContentTests.keepRoutingThreadsBusy(helper, release);
                start[0].run();
            })
            .thenIdle(200)
            .thenExecute(release::countDown)
            .thenIdle(400)
            .thenExecute(() -> {
                assertNothingOutside(helper);
                helper.assertValueEqual(amount(helper, store(REQUESTER, HYDROGEN), HYDROGEN), 30_000, "Requester");
            })
            .thenSucceed();
    }

    private enum FarEnd { LATE, NEVER, REMOVED }

    private static void farEnd(GameTestHelper helper, FluidIdentifier chemical, FarEnd what) {
        int total = 40_000;
        placeLine(helper, chemical, total, chemical, 0);
        Predicate<BlockPos> late = pos -> pos.getX() >= 4;
        Runnable[] start = new Runnable[1];
        int[] fromRequester = new int[1];
        GameTestSequence sequence = helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper, chemical))
            .thenExecute(() -> request(helper, chemical, 30_000))
            .thenWaitUntil(() -> assertTravelling(helper, 2))
            .thenExecute(() -> start[0] = KeptContentTests.restart(helper, late))
            .thenIdle(what == FarEnd.LATE ? 1500 : 100);
        if (what == FarEnd.LATE) {
            sequence = sequence
                .thenExecute(() -> start[0] = KeptContentTests.restart(helper, late))
                .thenIdle(100)
                .thenExecute(() -> {
                    assertNothingOutside(helper);
                    start[0].run();
                })
                .thenIdle(400);
        } else {
            if (what == FarEnd.REMOVED) {
                sequence = sequence
                    .thenExecute(() -> start[0].run())
                    .thenIdle(3)
                    .thenExecute(() -> {
                        helper.assertFalse(pipe(helper, REQUESTER).stillNeedReplace(), "The requester has not started");
                        fromRequester[0] = breakPipe(helper, REQUESTER, chemical);
                    });
            }
            sequence = sequence.thenIdle(1700);
        }
        sequence
            .thenExecute(() -> {
                assertNothingOutside(helper);
                int inTanks = amount(helper, store(PROVIDER, chemical), chemical) + amount(helper, store(REQUESTER, chemical), chemical);
                if (what == FarEnd.LATE) {
                    helper.assertTrue(isAbout(chemical, amount(helper, store(REQUESTER, chemical), chemical), 30_000),
                        "Requester: " + content(helper, store(REQUESTER, chemical)));
                    helper.assertTrue(isAbout(chemical, inTanks, total), "mB in the two tanks: " + inTanks);
                    return;
                }
                int inPipes = fromRequester[0];
                for (int x = 1; x <= 5; x++) {
                    BlockPos pos = new BlockPos(x, 1, 1);
                    if (!helper.getBlockState(pos).isAir()) {
                        inPipes += breakPipe(helper, pos, chemical);
                    }
                }
                helper.assertTrue(inPipes > 0, "Nothing was in the pipes, so this tested nothing");
                helper.assertTrue(isAbout(chemical, inTanks + inPipes, total),
                    "mB in tanks and pipes: " + inTanks + " + " + inPipes);
            })
            .thenSucceed();
    }

    /**
     * Mekanism's waste barrel takes a millibucket of its content away every second.
     */
    private static boolean isAbout(FluidIdentifier chemical, int actual, int expected) {
        return actual == expected || chemical.isRadioactive() && actual < expected && actual > expected - 400;
    }

    /**
     * Breaks the pipe at {@code pos}, takes away what comes out of it, and returns how much of
     * {@code chemical} that was: in containers, or as radiation when it is radioactive.
     */
    private static int breakPipe(GameTestHelper helper, BlockPos pos, FluidIdentifier chemical) {
        clearRadiation(helper, pos);
        SimpleServiceLocator.chemicals.releaseRadiation(helper.getLevel(), helper.absolutePos(pos),
            chemical.makeFluidIdentifierStack(BUCKET));
        double perBucket = radiation(helper, pos);
        clearRadiation(helper, pos);
        helper.setBlock(pos, Blocks.AIR);
        double radiation = radiation(helper, pos);
        clearRadiation(helper, pos);
        int amount = 0;
        for (ItemStack container : FluidLossTests.droppedContainers(helper)) {
            helper.assertTrue(FluidLossTests.content(container).getFluid().equals(chemical)
                && !chemical.isRadioactive(), "Dropped: " + FluidLossTests.content(container));
            amount += FluidLossTests.content(container).getAmount();
        }
        helper.assertTrue(chemical.isRadioactive() || radiation == 0, "Radiation from " + chemical);
        return chemical.isRadioactive() ? (int) Math.round(radiation / perBucket * BUCKET) : amount;
    }

    /* Full targets, broken pipes */

    /**
     * More than the target has room for waits in the pipe, and goes in once there is room.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = 3000)
    public static void chemicalTargetFull(GameTestHelper helper) {
        placeLine(helper, HYDROGEN, 30_000, HYDROGEN, TANK - 500);
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper, HYDROGEN))
            .thenExecute(() -> request(helper, HYDROGEN, 30_000))
            .thenWaitUntil(() -> assertTank(helper, PROVIDER.south(), HYDROGEN, 0))
            .thenIdle(300)
            .thenExecute(() -> {
                assertTank(helper, REQUESTER.south(), HYDROGEN, TANK);
                KeptContentTests.reloadArea(helper);
            })
            .thenIdle(50)
            .thenExecute(() -> {
                assertNothingOutside(helper);
                setTank(helper, REQUESTER.south(), HYDROGEN, 0);
            })
            .thenWaitUntil(() -> assertTank(helper, REQUESTER.south(), HYDROGEN, 29_500))
            .thenIdle(100)
            .thenExecute(() -> assertTank(helper, REQUESTER.south(), HYDROGEN, 29_500))
            .thenSucceed();
    }

    /**
     * A broken pipe drops one container for its chemical and one for its fluid. The chemical can be
     * poured into a Mekanism tank by hand, and not into a tank for fluids.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM)
    public static void chemicalBrokenPipe(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, 1, 3);
        BlockPos tankPos = new BlockPos(6, 1, 6);
        BlockPos fluidTankPos = new BlockPos(6, 1, 3);
        placeSink(helper, pos, newSink(), HYDROGEN);
        var transport = FluidTests.transport(pipe(helper, pos));
        transport.getInnerTank(HYDROGEN).fill(HYDROGEN.makeFluidIdentifierStack(700), true);
        transport.getSideTank(Direction.UP, HYDROGEN).fill(HYDROGEN.makeFluidIdentifierStack(50), true);
        transport.internalTank.setFluid(new net.neoforged.neoforge.fluids.FluidStack(Fluids.WATER, 300));
        helper.setBlock(pos, Blocks.AIR);
        var dropped = FluidLossTests.droppedContainers(helper);
        helper.assertValueEqual(dropped.size(), 2, "containers dropped");
        ItemStack gas = dropped.stream().filter(stack -> FluidLossTests.content(stack).getFluid().equals(HYDROGEN))
            .findFirst().orElseThrow(() -> LPTestHelper.failure("No hydrogen among %s", dropped));
        helper.assertValueEqual(FluidLossTests.content(gas).getAmount(), 750, "mB of hydrogen dropped");
        helper.assertValueEqual(gas.getHoverName(), HYDROGEN.getHoverName(), "name");
        LPTestHelper.placeTank(helper, fluidTankPos, Fluids.EMPTY, 0);
        FluidLossTests.useOn(helper, gas, fluidTankPos);
        helper.assertValueEqual(FluidLossTests.content(gas).getAmount(), 750, "mB after a click on a fluid tank");
        placeTank(helper, tankPos, HYDROGEN, 0);
        FluidLossTests.useOn(helper, gas, tankPos);
        assertTank(helper, tankPos, HYDROGEN, 750);
        helper.assertTrue(gas.isEmpty(), "The emptied container should be used up");
        helper.succeed();
    }

    /* Radioactive chemicals */

    /**
     * Nuclear waste goes past the chemical tank, which refuses it, into the waste barrel.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void radioactiveToBarrel(GameTestHelper helper) {
        helper.assertTrue(WASTE.isRadioactive() && !HYDROGEN.isRadioactive(), "Radioactivity is not known");
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        placeBarrel(helper, PROVIDER.above(), 4000);
        LPTestHelper.placePipe(helper, PROVIDER, new PipeFluidExtractor(LPItems.PIPE_FLUID_EXTRACTOR.get()));
        BlockPos tankPos = new BlockPos(2, 1, 1);
        BlockPos barrelPos = new BlockPos(3, 1, 1);
        placeTank(helper, tankPos.south(), HYDROGEN, 0);
        placeSink(helper, tankPos, newSink(), WASTE);
        placeBarrel(helper, barrelPos.above(), 0);
        placeSink(helper, barrelPos, newSink(), WASTE);
        helper.startSequence()
            .thenWaitUntil(() -> helper.assertTrue(isAbout(WASTE, amount(helper, barrelPos.above(), WASTE), 4000)
                    && amount(helper, PROVIDER.above(), WASTE) == 0,
                "Waste in the barrels: " + content(helper, PROVIDER.above()) + ", "
                    + content(helper, barrelPos.above())))
            .thenExecute(() -> {
                assertTank(helper, tankPos.south(), WASTE, 0);
                assertNothingOutside(helper);
            })
            .thenSucceed();
    }

    /**
     * The barrel fills up while waste is on its way: the pipe keeps the rest, without any radiation.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void radioactiveTargetFull(GameTestHelper helper) {
        placeLine(helper, WASTE, 40_000, WASTE, BARREL - 500);
        int[] before = new int[1];
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper, WASTE))
            .thenExecute(() -> {
                request(helper, WASTE, 40_000);
                before[0] = (int) helper.getLevel().getGameTime();
            })
            .thenWaitUntil(() -> helper.assertValueEqual(amount(helper, PROVIDER.above(), WASTE), 0, "mB to send"))
            .thenIdle(200)
            .thenExecute(() -> {
                assertNothingOutside(helper);
                int barrel = amount(helper, REQUESTER.above(), WASTE);
                helper.assertTrue(barrel > BARREL - 100, "The barrel has room: " + barrel);
                int held = 0;
                for (int x = 1; x <= 5; x++) {
                    held += breakPipe(helper, new BlockPos(x, 1, 1), WASTE);
                }
                helper.assertTrue(held < 39_500 + 100 && held > 39_500 - 400, "mB held in the pipes: " + held);
            })
            .thenSucceed();
    }

    /**
     * Broken pipes with waste in a tank, on its way, and not sent yet: it comes out as radiation at that
     * place and never as an item. Hydrogen beside it still drops in a container.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM)
    public static void radioactiveBrokenPipe(GameTestHelper helper) {
        BlockPos tankPipe = new BlockPos(2, 1, 2);
        BlockPos queuePipe = new BlockPos(6, 1, 6);
        placeSink(helper, tankPipe, newSink(), WASTE);
        placeSink(helper, queuePipe, newSink(), HYDROGEN);
        FluidTests.transport(pipe(helper, tankPipe)).getInnerTank(WASTE)
            .fill(WASTE.makeFluidIdentifierStack(700), true);
        pipe(helper, queuePipe).queueRoutedItem(SimpleServiceLocator.routedItemHelper.createNewTravelItem(
            logisticspipes.utils.item.ItemIdentifierStack.getFromStack(container(WASTE, 200))), Direction.UP);
        FluidTests.transport(pipe(helper, queuePipe)).getInnerTank(HYDROGEN)
            .fill(HYDROGEN.makeFluidIdentifierStack(300), true);
        assertNothingOutside(helper);
        helper.setBlock(tankPipe, Blocks.AIR);
        helper.setBlock(queuePipe, Blocks.AIR);
        double first = radiation(helper, tankPipe);
        double second = radiation(helper, queuePipe);
        var dropped = FluidLossTests.droppedContainers(helper);
        clearRadiation(helper, tankPipe);
        clearRadiation(helper, queuePipe);
        helper.assertTrue(first > 0 && second > 0, "Radiation: " + first + " and " + second);
        helper.assertTrue(Math.abs(first / second - 3.5) < 0.01, "Not in proportion: " + first + " and " + second);
        helper.assertValueEqual(dropped.size(), 1, "containers dropped");
        helper.assertTrue(FluidLossTests.content(dropped.getFirst()).getFluid().equals(HYDROGEN)
            && FluidLossTests.content(dropped.getFirst()).getAmount() == 300, "Dropped: " + dropped);
        helper.succeed();
    }

    /**
     * A pipe with waste passing through it, broken at that moment.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void radioactiveBrokenOnTheWay(GameTestHelper helper) {
        BlockPos middle = new BlockPos(3, 1, 1);
        placeLine(helper, WASTE, 5000, WASTE, 0);
        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper, WASTE))
            .thenExecute(() -> request(helper, WASTE, 5000))
            .thenWaitUntil(() -> assertTravelling(helper, 3))
            .thenExecute(() -> {
                assertNothingOutside(helper);
                helper.setBlock(middle, Blocks.AIR);
                double radiation = radiation(helper, middle);
                clearRadiation(helper, middle);
                helper.assertTrue(radiation > 0, "The waste is gone without radiation");
                helper.assertTrue(FluidLossTests.droppedContainers(helper).isEmpty(), "Waste dropped as an item");
            })
            .thenSucceed();
    }

    /* Screens */

    /**
     * A filled chemical tank clicked into a fluid slot sets it to that chemical, and every chemical can
     * be picked from the list.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM)
    public static void chemicalInScreens(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, 1, 3);
        BlockPos tankPos = new BlockPos(6, 1, 6);
        var sink = LPTestHelper.placePipe(helper, pos, newSink());
        var tank = placeTank(helper, tankPos, OXYGEN, 3000);
        ItemStack item = new ItemStack(MekanismBlocks.BASIC_CHEMICAL_TANK.get());
        item.applyComponents(tank.collectComponents());
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        BlockPos absolute = helper.absolutePos(pos);
        var gui = NewGuiHandler.getGui(FluidBasicGui.class);
        gui.setPosX(absolute.getX()).setPosY(absolute.getY()).setPosZ(absolute.getZ());
        var menu = gui.getContainer(player);
        menu.setCarried(item);
        menu.clicked(0, 0, ClickType.PICKUP, player);
        var set = FluidIdentifier.get(sink.getSinkInv().getItem(0));
        helper.assertTrue(OXYGEN.equals(set), "The slot is set to " + set);
        for (ResourceLocation id : SimpleServiceLocator.chemicals.getAllChemicals()) {
            helper.assertTrue(FluidIdentifier.all().contains(FluidIdentifier.getChemical(id)), id + " is not listed");
            helper.assertFalse(FluidIdentifier.getChemical(id).getHoverName().getString().isEmpty(),
                id + " has no name");
        }
        helper.assertFalse(FluidIdentifier.all().contains(chemical("empty")),
            "The empty chemical is listed");
        helper.succeed();
    }

    /* Crafting */

    /**
     * A crafting pipe takes a chemical its recipe makes out of the machine, and brings it to the target.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void chemicalProduct(GameTestHelper helper) {
        chemicalProduct(helper, HYDROGEN);
    }

    /**
     * The same with nuclear waste, from one waste barrel to another, without a trace of radiation.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void radioactiveProduct(GameTestHelper helper) {
        chemicalProduct(helper, WASTE);
    }

    private static void chemicalProduct(GameTestHelper helper, FluidIdentifier product) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        BlockPos logs = new BlockPos(1, 1, 1);
        BlockPos crafterPos = new BlockPos(2, 1, 1);
        var stock = LPTestHelper.placeBarrel(helper, logs.south(), new ItemStack(Items.OAK_LOG, 4));
        var provider = LPTestHelper.placePipe(helper, logs,
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        var ingredients = LPTestHelper.placeBarrel(helper, crafterPos.north());
        BlockPos machine = store(crafterPos, product);
        placeStore(helper, machine, product, 0);
        var crafter = LPTestHelper.placePipe(helper, crafterPos,
            new PipeItemsCraftingLogistics(LPItems.PIPE_CRAFTING.get()));
        LPTestHelper.addUpgrade(crafter, LPItems.UPGRADE_FLUID_CRAFTING);
        var module = crafter.getLogisticsModule();
        module.dummyInventory.setItem(0, new ItemStack(Items.OAK_LOG));
        module.liquidInventory.setItem(ModuleCrafter.FLUID_PRODUCT_SLOT, product.getItemIdentifier().makeNormalStack(1));
        module.liquidAmounts.set(ModuleCrafter.FLUID_PRODUCT_SLOT, 1000);
        for (int x = 3; x < 5; x++) {
            FluidTests.placeBasicPipe(helper, new BlockPos(x, 1, 1));
        }
        BlockPos target = store(REQUESTER, product);
        placeStore(helper, target, product, 0);
        FluidTests.placeRequester(helper, REQUESTER);
        helper.startSequence()
            .thenWaitUntil(() -> {
                LPTestHelper.assertRouted(requester(helper), crafter);
                LPTestHelper.assertRouted(crafter, provider);
                LPTestHelper.assertPowered(requester(helper));
                LPTestHelper.assertPowered(crafter);
                LPTestHelper.assertPowered(provider);
                LPTestHelper.assertInterestedIn(provider, Items.OAK_LOG);
                LPTestHelper.assertInterestedIn(crafter, product.getItemIdentifier());
                helper.assertFalse(crafter.getAvailableAdjacent().fluidTanks().isEmpty(), "Not connected to the tank");
            })
            .thenExecute(() -> {
                helper.assertFalse(RequestTree.requestFluid(product, 5000, requester(helper), null),
                    "Five buckets out of four logs were granted");
                request(helper, product, 2500);
            })
            .thenWaitUntil(() -> LPTestHelper.assertCount(ingredients, Items.OAK_LOG, 3, "Machine"))
            .thenExecute(() -> {
                ingredients.clearContent();
                placeStore(helper, machine, product, 3000);
            })
            .thenWaitUntil(() -> assertNearly(helper, target, product, 2500))
            .thenIdle(60)
            .thenExecute(() -> {
                assertNearly(helper, target, product, 2500);
                assertNearly(helper, machine, product, 500);
                LPTestHelper.assertCount(stock, Items.OAK_LOG, 1, "Provider");
                assertNothingOutside(helper);
            })
            .thenSucceed();
    }

    /* Helpers */

    /**
     * The server stops with hydrogen in every place where a parcel can be, just before the supplier's tank as
     * well. It is all counted, and the supplier gets exactly what it wants.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = LONG_TIMEOUT)
    public static void parcelsEverywhereChemical(GameTestHelper helper) {
        parcelsEverywhere(helper, HYDROGEN);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = LONG_TIMEOUT)
    public static void parcelsEverywhereRadioactive(GameTestHelper helper) {
        parcelsEverywhere(helper, WASTE);
    }

    private static void parcelsEverywhere(GameTestHelper helper, FluidIdentifier chemical) {
        int inPipes = KeptContentTests.PLACES * 1000;
        placeSupplyLine(helper, chemical, 16_000, 0, 0);
        helper.startSequence()
            .thenWaitUntil(() -> assertProvides(helper, chemical))
            .thenExecute(() -> {
                LPTestHelper.pipeAt(helper, REQUESTER, PipeFluidSupplierMk2.class).changeFluidAmount(12_000, null);
                KeptContentTests.restart(helper, pos -> false, saved -> KeptContentTests.putEverywhere(helper, saved,
                    container(chemical, 1000), PROVIDER, new BlockPos(3, 1, 1), REQUESTER,
                    chemical.isRadioactive() ? Direction.UP : Direction.SOUTH));
            })
            .thenIdle(12)
            .thenExecuteFor(25, () -> KeptContentTests.lookNow(helper, REQUESTER))
            .thenWaitUntil(() -> assertNearly(helper, store(REQUESTER, chemical), chemical, 12_000))
            .thenIdle(300)
            .thenExecute(() -> {
                assertNearly(helper, store(REQUESTER, chemical), chemical, 12_000);
                assertNearly(helper, store(PROVIDER, chemical), chemical, 16_000 - (12_000 - inPipes));
                KeptContentTests.assertNothingHeld(helper, REQUESTER, chemical);
                KeptContentTests.assertNothingDropped(helper);
            })
            .thenSucceed();
    }

    /**
     * A supplier that was saved with a parcel it had given up. It goes into the tank, and only the rest is ordered.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = LONG_TIMEOUT)
    public static void heldChemicalIsUsed(GameTestHelper helper) {
        heldIsUsed(helper, HYDROGEN);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = LONG_TIMEOUT)
    public static void heldRadioactiveIsUsed(GameTestHelper helper) {
        heldIsUsed(helper, WASTE);
    }

    private static void heldIsUsed(GameTestHelper helper, FluidIdentifier chemical) {
        placeSupplyLine(helper, chemical, 2000, 9000, 12_000);
        helper.startSequence()
            .thenIdle(5)
            .thenExecute(() -> KeptContentTests.restart(helper, pos -> false,
                saved -> KeptContentTests.addHeld(helper, saved.get(REQUESTER), container(chemical, 2000))))
            .thenIdle(60)
            .thenExecute(() -> {
                assertNearly(helper, store(REQUESTER, chemical), chemical, 11_000);
                KeptContentTests.assertNothingHeld(helper, REQUESTER, chemical);
            })
            .thenWaitUntil(() -> assertNearly(helper, store(REQUESTER, chemical), chemical, 12_000))
            .thenIdle(300)
            .thenExecute(() -> {
                assertNearly(helper, store(REQUESTER, chemical), chemical, 12_000);
                // Of the waste, what decayed meanwhile was ordered as well.
                int left = amount(helper, store(PROVIDER, chemical), chemical);
                helper.assertTrue(left <= 1000 && left >= (chemical.isRadioactive() ? 800 : 1000),
                    "The provider should have about 1000 mB left, has " + left);
            })
            .thenSucceed();
    }

    /**
     * {@link #placeLine} with a supplier at its end that wants {@code wanted}.
     */
    private static void placeSupplyLine(GameTestHelper helper, FluidIdentifier chemical, int amount, int stocked,
        int wanted) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        placeStore(helper, store(PROVIDER, chemical), chemical, amount);
        FluidTests.placeProvider(helper, PROVIDER);
        for (int x = 2; x < 5; x++) {
            FluidTests.placeBasicPipe(helper, new BlockPos(x, 1, 1));
        }
        placeStore(helper, store(REQUESTER, chemical), chemical, stocked);
        placeSupplier(helper, REQUESTER, chemical, wanted);
        // It keeps asking when the waste that is left has decayed a little.
        LPTestHelper.pipeAt(helper, REQUESTER, PipeFluidSupplierMk2.class).setRequestingPartials(chemical.isRadioactive());
    }

    private static void assertProvides(GameTestHelper helper, FluidIdentifier chemical) {
        LPTestHelper.assertRouted(pipe(helper, REQUESTER), pipe(helper, PROVIDER));
        LPTestHelper.assertRouted(pipe(helper, new BlockPos(3, 1, 1)), pipe(helper, REQUESTER));
        if (available(pipe(helper, REQUESTER), chemical) <= 0) {
            throw LPTestHelper.failure("The provider offers no %s", chemical);
        }
    }

    static FluidIdentifier chemical(String name) {
        return FluidIdentifier.getChemical(ResourceLocation.fromNamespaceAndPath("mekanism", name));
    }

    private static PipeFluidBasic newSink() {
        return new PipeFluidBasic(LPItems.PIPE_FLUID_BASIC.get());
    }

    private static void placeSink(GameTestHelper helper, BlockPos pos, FluidSinkPipe pipe, FluidIdentifier wanted) {
        LPTestHelper.placePipe(helper, pos, pipe).getSinkInv()
            .setItem(0, wanted.getItemIdentifier().makeNormalStack(1));
    }

    private static void placeSupplier(GameTestHelper helper, BlockPos pos, FluidIdentifier wanted, int amount) {
        var supplier = LPTestHelper.placePipe(helper, pos,
            new PipeFluidSupplierMk2(LPItems.PIPE_FLUID_SUPPLIER_MK2.get()));
        supplier.getDummyInventory().setItem(0, wanted.getItemIdentifier().makeNormalStack(1));
        supplier.changeFluidAmount(amount, null);
        supplier.setMinMode(MinMode.ONEBUCKET);
    }

    /**
     * A provider at x = 1, three basic pipes, and a request pipe at x = 5, each end with a tank on its
     * south side, or a waste barrel on top for a radioactive chemical.
     */
    private static void placeLine(GameTestHelper helper, FluidIdentifier source, int amount, FluidIdentifier target,
        int stocked) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        placeStore(helper, store(PROVIDER, source), source, amount);
        FluidTests.placeProvider(helper, PROVIDER);
        for (int x = 2; x < 5; x++) {
            FluidTests.placeBasicPipe(helper, new BlockPos(x, 1, 1));
        }
        placeStore(helper, store(REQUESTER, target), target, stocked);
        FluidTests.placeRequester(helper, REQUESTER);
    }

    /**
     * Where the tank for {@code chemical} of the pipe at {@code pipe} is. A waste barrel opens only at its
     * top and bottom, so it is above the pipe.
     */
    private static BlockPos store(BlockPos pipe, FluidIdentifier chemical) {
        return chemical.isRadioactive() ? pipe.above() : pipe.south();
    }

    static void placeStore(GameTestHelper helper, BlockPos pos, FluidIdentifier chemical, int amount) {
        if (chemical.isRadioactive()) {
            placeBarrel(helper, pos, amount);
        } else {
            placeTank(helper, pos, chemical, amount);
        }
    }

    /**
     * A Basic Chemical Tank that takes and gives on all sides, and pushes nothing out by itself.
     */
    private static TileEntityChemicalTank placeTank(GameTestHelper helper, BlockPos pos, FluidIdentifier chemical,
        int amount) {
        helper.setBlock(pos, MekanismBlocks.BASIC_CHEMICAL_TANK.get());
        setSides(helper, pos, DataType.INPUT_OUTPUT);
        setTank(helper, pos, chemical, amount);
        return LPTestHelper.blockEntity(helper, pos, TileEntityChemicalTank.class);
    }

    private static void setTank(GameTestHelper helper, BlockPos pos, FluidIdentifier chemical, int amount) {
        LPTestHelper.blockEntity(helper, pos, TileEntityChemicalTank.class).getChemicalTank()
            .setStack(stack(chemical, amount));
    }

    private static void placeBarrel(GameTestHelper helper, BlockPos pos, int amount) {
        helper.setBlock(pos, MekanismBlocks.RADIOACTIVE_WASTE_BARREL.get());
        LPTestHelper.blockEntity(helper, pos, TileEntityRadioactiveWasteBarrel.class).getChemicalTank()
            .setStack(stack(WASTE, amount));
    }

    private static void setSides(GameTestHelper helper, BlockPos pos, DataType type) {
        var tile = LPTestHelper.blockEntity(helper, pos, TileEntityChemicalTank.class);
        var config = tile.getConfig().getConfig(TransmissionType.CHEMICAL);
        config.setEjecting(false);
        for (RelativeSide side : RelativeSide.values()) {
            config.setDataType(type, side);
            // As its own screen and the configurator do.
            tile.getConfig().sideChanged(TransmissionType.CHEMICAL, side);
        }
    }

    private static ChemicalStack stack(FluidIdentifier chemical, int amount) {
        return amount == 0 ? ChemicalStack.EMPTY
            : new ChemicalStack(MekanismAPI.CHEMICAL_REGISTRY.get(chemical.chemical), amount);
    }

    private static ItemStack container(FluidIdentifier chemical, int amount) {
        return SimpleServiceLocator.logisticsFluidManager.getFluidContainer(chemical.makeFluidIdentifierStack(amount),
            logisticspipes.proxy.LPRegistries.access()).makeNormalStack();
    }

    private static ChemicalStack content(GameTestHelper helper, BlockPos pos) {
        var tile = helper.getBlockEntity(pos);
        return tile instanceof TileEntityRadioactiveWasteBarrel barrel ? barrel.getChemicalTank().getStack()
            : LPTestHelper.blockEntity(helper, pos, TileEntityChemicalTank.class).getChemicalTank().getStack();
    }

    static int amount(GameTestHelper helper, BlockPos pos, FluidIdentifier chemical) {
        var content = content(helper, pos);
        if (!content.isEmpty() && !content.getTypeRegistryName().equals(chemical.chemical)) {
            throw LPTestHelper.failure("%s is in the tank at %s", content, pos);
        }
        return (int) content.getAmount();
    }

    private static void assertTank(GameTestHelper helper, BlockPos pos, FluidIdentifier chemical, int expected) {
        int actual = amount(helper, pos, chemical);
        if (actual != expected) {
            throw LPTestHelper.failure("The tank at %s should hold %d mB of %s, holds %d", pos, expected, chemical,
                actual);
        }
    }

    /**
     * Allows for what decays in a waste barrel in the meantime.
     */
    private static void assertNearly(GameTestHelper helper, BlockPos pos, FluidIdentifier chemical, int expected) {
        int actual = amount(helper, pos, chemical);
        if (actual > expected || actual < expected - (chemical.isRadioactive() ? 50 : 0)) {
            throw LPTestHelper.failure("The tank at %s should hold about %d mB of %s, holds %d", pos, expected,
                chemical, actual);
        }
    }

    private static ITankUtil tankUtil(GameTestHelper helper, BlockPos pos) {
        return PipeFluidUtil.INSTANCE.getTankUtilForTE(helper.getBlockEntity(pos), Direction.NORTH);
    }

    private static CoreRoutedPipe pipe(GameTestHelper helper, BlockPos pos) {
        return LPTestHelper.pipeAt(helper, pos, CoreRoutedPipe.class);
    }

    private static PipeFluidRequestLogistics requester(GameTestHelper helper) {
        return LPTestHelper.pipeAt(helper, REQUESTER, PipeFluidRequestLogistics.class);
    }

    private static void request(GameTestHelper helper, FluidIdentifier chemical, int amount) {
        helper.assertTrue(RequestTree.requestFluid(chemical, amount, requester(helper), null),
            "The request was refused");
    }

    private static int available(CoreRoutedPipe requester, FluidIdentifier chemical) {
        return SimpleServiceLocator.logisticsFluidManager
            .getAvailableFluid(requester.getRouter().getIRoutersByCost()).stream()
            .filter(stack -> chemical.equals(stack.getFluid()))
            .mapToInt(FluidIdentifierStack::getAmount)
            .sum();
    }

    private static void assertReady(GameTestHelper helper, FluidIdentifier chemical) {
        var provider = pipe(helper, PROVIDER);
        LPTestHelper.assertRouted(requester(helper), provider);
        LPTestHelper.assertRouted(provider, requester(helper));
        LPTestHelper.assertPowered(requester(helper));
        LPTestHelper.assertPowered(provider);
        LPTestHelper.assertInterestedIn(provider, chemical.getItemIdentifier());
    }

    private static void assertTravelling(GameTestHelper helper, int x) {
        KeptContentTests.assertTravelling(helper, new BlockPos(x, 1, 1));
    }

    /**
     * Fails when something dropped, or when any place in the test area gives off radiation.
     */
    private static void assertNothingOutside(GameTestHelper helper) {
        KeptContentTests.assertNothingDropped(helper);
        for (BlockPos pos : BlockPos.betweenClosed(0, 1, 0, 8, 1, 8)) {
            helper.assertTrue(radiation(helper, pos) == 0, "Radiation at " + pos);
        }
    }

    private static double radiation(GameTestHelper helper, BlockPos pos) {
        BlockPos absolute = helper.absolutePos(pos);
        ChunkPos chunk = new ChunkPos(absolute);
        return IRadiationManager.INSTANCE.getRadiationSources(helper.getLevel(), chunk.x, chunk.z).stream()
            .filter(source -> source.getPosition().equals(absolute))
            .mapToDouble(source -> source.getMagnitude()).sum();
    }

    private static void clearRadiation(GameTestHelper helper, BlockPos pos) {
        IRadiationManager.INSTANCE.removeRadiationSource(helper.getLevel(), helper.absolutePos(pos));
    }
}
