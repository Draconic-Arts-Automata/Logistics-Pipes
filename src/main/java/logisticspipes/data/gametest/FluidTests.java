package logisticspipes.data.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import logisticspipes.LPConstants;
import logisticspipes.network.NewGuiHandler;
import logisticspipes.network.abstractguis.CoordinatesGuiProvider;
import logisticspipes.network.guis.pipe.FluidBasicGui;
import logisticspipes.network.guis.pipe.FluidTerminusGui;
import logisticspipes.pipes.PipeFluidBasic;
import logisticspipes.pipes.PipeFluidExtractor;
import logisticspipes.pipes.PipeFluidInsertion;
import logisticspipes.pipes.PipeFluidProvider;
import logisticspipes.pipes.PipeFluidRequestLogistics;
import logisticspipes.pipes.PipeFluidSatellite;
import logisticspipes.pipes.PipeFluidSupplierMk2;
import logisticspipes.pipes.PipeFluidSupplierMk2.MinMode;
import logisticspipes.pipes.PipeFluidTerminus;
import logisticspipes.pipes.PipeItemsBasicLogistics;
import logisticspipes.pipes.basic.CoreRoutedPipe;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.request.RequestTree;
import logisticspipes.transport.PipeFluidTransportLogistics;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.world.item.LPItems;
import network.rs485.logisticspipes.FluidSinkPipe;

/**
 * Fluids through the pipes: requested from a provider, extracted or pushed in and sunk, kept in
 * stock, through tanks that open on one side only, and over a reload. The scenarios of the 26.1
 * line's {@code FluidTestInstance}, {@code FluidSinkTestInstance} and
 * {@code FluidSupplierTestInstance}, and more.
 */
@GameTestHolder(LPConstants.ID)
@PrefixGameTestTemplate(false)
public final class FluidTests {

    private static final int TIMEOUT = 600;
    /**
     * A supplier first looks at its tank up to 620 ticks after it was placed, then every 100.
     */
    private static final int SUPPLIER_TIMEOUT = 1500;
    private static final int SUPPLIER_FIRST_LOOK = 640;
    private static final int BUCKET = 1000;

    private FluidTests() {
    }

    /* Requests */

    /**
     * A bucket's worth of water out of four.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidRequest(GameTestHelper helper) {
        request(helper, 4000, 0, Fluids.WATER, false, BUCKET);
    }

    /**
     * Half a bucket in stock: a request for the whole bucket is refused and nothing moves.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidRequestNotEnough(GameTestHelper helper) {
        request(helper, 500, 0, Fluids.WATER, false, 0);
    }

    /**
     * Half a bucket in stock, asked for as much as there is: the half bucket comes.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidRequestPartial(GameTestHelper helper) {
        request(helper, 500, 0, Fluids.WATER, true, 500);
    }

    /**
     * Lava asked for in a network with water and lava: only the lava provider gives anything.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidRequestRightFluid(GameTestHelper helper) {
        request(helper, 4000, 4000, Fluids.LAVA, false, BUCKET);
    }

    private static void request(GameTestHelper helper, int water, int lava, Fluid wanted, boolean partial,
        int delivered) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        placeBasicPipe(helper, new BlockPos(1, 1, 1));
        BlockPos providerPos = new BlockPos(2, 1, 1);
        var waterTank = LPTestHelper.placeTank(helper, providerPos.south(), Fluids.WATER, water);
        var provider = placeProvider(helper, providerPos);
        placeBasicPipe(helper, new BlockPos(3, 1, 1));
        BlockPos requesterPos = new BlockPos(4, 1, 1);
        var target = LPTestHelper.placeTank(helper, requesterPos.south(), Fluids.EMPTY, 0);
        var requester = placeRequester(helper, requesterPos);
        BlockPos lavaPos = new BlockPos(5, 1, 1);
        var lavaTank = LPTestHelper.placeTank(helper, lavaPos.south(), Fluids.LAVA, lava);
        var lavaProvider = placeProvider(helper, lavaPos);

        helper.startSequence()
            .thenWaitUntil(() -> assertProvides(requester, wanted == Fluids.LAVA ? lavaProvider : provider, wanted))
            .thenExecute(() -> {
                FluidIdentifier fluid = FluidIdentifier.get(wanted);
                int granted = partial
                    ? RequestTree.requestFluidPartial(fluid, BUCKET, requester, null)
                    : RequestTree.requestFluid(fluid, BUCKET, requester, null) ? BUCKET : 0;
                helper.assertValueEqual(granted, delivered, "mB granted");
            })
            .thenIdle(delivered > 0 ? 1 : 60)
            .thenWaitUntil(() -> LPTestHelper.assertTank(target, wanted, delivered, "Requester"))
            .thenExecute(() -> {
                LPTestHelper.assertTank(waterTank, Fluids.WATER, water - (wanted == Fluids.WATER ? delivered : 0),
                    "Water provider");
                LPTestHelper.assertTank(lavaTank, Fluids.LAVA, lava - (wanted == Fluids.LAVA ? delivered : 0),
                    "Lava provider");
            })
            .thenSucceed();
    }

    /**
     * Two providers with half of what is wanted each fill the order together.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidRequestTwoProviders(GameTestHelper helper) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        BlockPos firstPos = new BlockPos(1, 1, 1);
        var firstTank = LPTestHelper.placeTank(helper, firstPos.south(), Fluids.WATER, 2000);
        var first = placeProvider(helper, firstPos);
        placeBasicPipe(helper, new BlockPos(2, 1, 1));
        BlockPos secondPos = new BlockPos(3, 1, 1);
        var secondTank = LPTestHelper.placeTank(helper, secondPos.south(), Fluids.WATER, 2000);
        var second = placeProvider(helper, secondPos);
        placeBasicPipe(helper, new BlockPos(4, 1, 1));
        BlockPos requesterPos = new BlockPos(5, 1, 1);
        var target = LPTestHelper.placeTank(helper, requesterPos.south(), Fluids.EMPTY, 0);
        var requester = placeRequester(helper, requesterPos);

        helper.startSequence()
            .thenWaitUntil(() -> {
                assertProvides(requester, first, Fluids.WATER);
                assertProvides(requester, second, Fluids.WATER);
            })
            .thenExecute(() -> {
                helper.assertValueEqual(LPTestHelper.availableFluid(requester, Fluids.WATER), 4000, "mB offered");
                helper.assertTrue(RequestTree.requestFluid(FluidIdentifier.get(Fluids.WATER), 4000, requester, null),
                    "The request for 4000 mB should have been accepted");
            })
            .thenWaitUntil(() -> LPTestHelper.assertTank(target, Fluids.WATER, 4000, "Requester"))
            .thenExecute(() -> {
                LPTestHelper.assertTank(firstTank, Fluids.WATER, 0, "First provider");
                LPTestHelper.assertTank(secondTank, Fluids.WATER, 0, "Second provider");
            })
            .thenSucceed();
    }

    /**
     * What one order has been promised is not promised to the next, though it is still in the tank.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidNotPromisedTwice(GameTestHelper helper) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        BlockPos providerPos = new BlockPos(1, 1, 1);
        BlockPos requesterPos = new BlockPos(3, 1, 1);
        LPTestHelper.placeTank(helper, providerPos.south(), Fluids.WATER, 4000);
        var target = LPTestHelper.placeTank(helper, requesterPos.south(), Fluids.EMPTY, 0);
        var provider = placeProvider(helper, providerPos);
        placeBasicPipe(helper, new BlockPos(2, 1, 1));
        var requester = placeRequester(helper, requesterPos);

        helper.startSequence()
            .thenWaitUntil(() -> assertProvides(requester, provider, Fluids.WATER))
            .thenExecute(() -> {
                FluidIdentifier water = FluidIdentifier.get(Fluids.WATER);
                helper.assertTrue(RequestTree.requestFluid(water, 3000, requester, null),
                    "The first request should have been accepted");
                helper.assertFalse(RequestTree.requestFluid(water, 3000, requester, null),
                    "The second request was promised water the first will take");
                helper.assertValueEqual(RequestTree.requestFluidPartial(water, 3000, requester, null), BUCKET,
                    "mB promised of the rest");
            })
            .thenWaitUntil(() -> LPTestHelper.assertTank(target, Fluids.WATER, 4000, "Requester"))
            .thenSucceed();
    }

    /* Extracting and sinking */

    /**
     * An extractor empties its tank into the Basic Fluid Pipe set to that fluid, not the one set to
     * another.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidToMatchingSink(GameTestHelper helper) {
        sink(helper, true, false);
    }

    /**
     * With no pipe for the fluid, it goes nowhere: none of it gets lost.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidNoMatchingSink(GameTestHelper helper) {
        sink(helper, false, false);
    }

    /**
     * What no Basic Fluid Pipe wants goes to the Fluid Terminus.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidToTerminus(GameTestHelper helper) {
        sink(helper, false, true);
    }

    /**
     * A Basic Fluid Pipe comes before a Fluid Terminus, though the terminus is closer.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidSinkBeforeTerminus(GameTestHelper helper) {
        sink(helper, true, true);
    }

    private static void sink(GameTestHelper helper, boolean withSink, boolean withTerminus) {
        int water = 4000;
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        BlockPos extractorPos = new BlockPos(1, 1, 1);
        BlockPos terminusPos = new BlockPos(2, 1, 1);
        BlockPos sinkPos = new BlockPos(3, 1, 1);
        BlockPos lavaPos = new BlockPos(4, 1, 1);
        var source = LPTestHelper.placeTank(helper, extractorPos.south(), Fluids.WATER, water);
        var extractor = LPTestHelper.placePipe(helper, extractorPos,
            new PipeFluidExtractor(LPItems.PIPE_FLUID_EXTRACTOR.get()));
        var terminusTank = LPTestHelper.placeTank(helper, terminusPos.south(), Fluids.EMPTY, 0);
        CoreRoutedPipe terminus = withTerminus
            ? placeSink(helper, terminusPos, new PipeFluidTerminus(LPItems.PIPE_FLUID_TERMINUS.get()), Fluids.WATER)
            : placeBasicPipe(helper, terminusPos);
        var sinkTank = LPTestHelper.placeTank(helper, sinkPos.south(), Fluids.EMPTY, 0);
        CoreRoutedPipe sink = withSink ? placeSink(helper, sinkPos, Fluids.WATER) : placeBasicPipe(helper, sinkPos);
        var lavaTank = LPTestHelper.placeTank(helper, lavaPos.south(), Fluids.EMPTY, 0);
        var lavaSink = placeSink(helper, lavaPos, Fluids.LAVA);

        helper.startSequence()
            .thenWaitUntil(() -> {
                for (CoreRoutedPipe pipe : new CoreRoutedPipe[] { terminus, sink, lavaSink }) {
                    LPTestHelper.assertRouted(extractor, pipe);
                    LPTestHelper.assertPowered(pipe);
                }
                LPTestHelper.assertPowered(extractor);
            })
            .thenIdle(withSink || withTerminus ? 1 : 100)
            .thenWaitUntil(() -> {
                LPTestHelper.assertTank(sinkTank, Fluids.WATER, withSink ? water : 0, "Basic Fluid Pipe");
                LPTestHelper.assertTank(terminusTank, Fluids.WATER, withTerminus && !withSink ? water : 0,
                    "Fluid Terminus");
                LPTestHelper.assertTank(lavaTank, Fluids.WATER, 0, "Lava sink");
                if (!withSink && !withTerminus) {
                    // The extractor holds what it took until somebody wants it.
                    int held = 0;
                    for (Direction side : Direction.values()) {
                        held += transport(extractor).getFluidInSideTank(side).getAmount();
                    }
                    helper.assertValueEqual(source.tank.getFluidAmount() + held, water, "mB left");
                }
            })
            .thenSucceed();
    }

    /**
     * Water put into a Fluid Insertion Pipe by something else, as a pump would, is sent to the pipe
     * that wants it.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidInsertion(GameTestHelper helper) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        BlockPos insertionPos = new BlockPos(1, 1, 1);
        var insertion = LPTestHelper.placePipe(helper, insertionPos,
            new PipeFluidInsertion(LPItems.PIPE_FLUID_INSERTION.get()));
        placeBasicPipe(helper, new BlockPos(2, 1, 1));
        BlockPos sinkPos = new BlockPos(3, 1, 1);
        var target = LPTestHelper.placeTank(helper, sinkPos.south(), Fluids.EMPTY, 0);
        var sink = placeSink(helper, sinkPos, Fluids.WATER);

        helper.startSequence()
            .thenWaitUntil(() -> {
                LPTestHelper.assertRouted(insertion, sink);
                LPTestHelper.assertPowered(insertion);
                LPTestHelper.assertPowered(sink);
            })
            .thenExecute(() -> {
                IFluidHandler port = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK,
                    helper.absolutePos(insertionPos), Direction.SOUTH);
                if (port == null) {
                    throw LPTestHelper.failure("The insertion pipe takes no fluid from outside");
                }
                helper.assertValueEqual(
                    port.fill(new FluidStack(Fluids.WATER, 3000), IFluidHandler.FluidAction.EXECUTE), 3000,
                    "mB taken");
            })
            .thenWaitUntil(() -> LPTestHelper.assertTank(target, Fluids.WATER, 3000, "Basic Fluid Pipe"))
            .thenSucceed();
    }

    /* Keeping stock */

    /**
     * An empty tank is filled up to the amount.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void fluidStock(GameTestHelper helper) {
        supply(helper, 0, 3000, MinMode.ONEBUCKET, 3000);
    }

    /**
     * A tank with some water in it gets only what is missing.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void fluidStockTopUp(GameTestHelper helper) {
        supply(helper, 1000, 3000, MinMode.ONEBUCKET, 3000);
    }

    /**
     * Half a bucket missing is below the one bucket minimum.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void fluidStockBelowMinimum(GameTestHelper helper) {
        supply(helper, 1000, 1500, MinMode.ONEBUCKET, 1000);
    }

    /**
     * Without a minimum the half bucket is asked for.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void fluidStockNoMinimum(GameTestHelper helper) {
        supply(helper, 1000, 1500, MinMode.NONE, 1500);
    }

    private static void supply(GameTestHelper helper, int stocked, int target, MinMode minimum, int expected) {
        int water = 8000;
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        BlockPos providerPos = new BlockPos(1, 1, 1);
        BlockPos supplierPos = new BlockPos(3, 1, 1);
        var source = LPTestHelper.placeTank(helper, providerPos.south(), Fluids.WATER, water);
        var stock = LPTestHelper.placeTank(helper, supplierPos.south(), Fluids.WATER, stocked);
        var provider = placeProvider(helper, providerPos);
        placeBasicPipe(helper, new BlockPos(2, 1, 1));
        var supplier = LPTestHelper.placePipe(helper, supplierPos,
            new PipeFluidSupplierMk2(LPItems.PIPE_FLUID_SUPPLIER_MK2.get()));
        supplier.getDummyInventory().setItem(0, LPTestHelper.fluidItem(Fluids.WATER));
        supplier.changeFluidAmount(target, null);
        supplier.setMinMode(minimum);

        helper.startSequence()
            .thenWaitUntil(() -> {
                assertProvides(supplier, provider, Fluids.WATER);
                LPTestHelper.assertPowered(supplier);
            })
            .thenWaitUntil(() -> LPTestHelper.assertTank(stock, Fluids.WATER, expected, "Supplier"))
            // Long enough for the supplier to look again, or for the first time when it need not ask.
            .thenIdle(expected == stocked ? SUPPLIER_FIRST_LOOK : 220)
            .thenExecute(() -> {
                LPTestHelper.assertTank(stock, Fluids.WATER, expected, "Supplier");
                LPTestHelper.assertTank(source, Fluids.WATER, water - (expected - stocked), "Provider");
            })
            .thenSucceed();
    }

    /* Tanks that open on one side */

    /**
     * A provider and a request pipe on tanks that open only on the side facing the pipe.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidSidedTanks(GameTestHelper helper) {
        sidedTanks(helper, Direction.NORTH, true);
    }

    /**
     * Tanks that open only on the far side stay out of reach.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidSidedTanksFarSide(GameTestHelper helper) {
        sidedTanks(helper, Direction.SOUTH, false);
    }

    private static void sidedTanks(GameTestHelper helper, Direction open, boolean reaches) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        BlockPos providerPos = new BlockPos(1, 1, 1);
        BlockPos requesterPos = new BlockPos(3, 1, 1);
        var source = LPTestHelper.placeTank(helper, providerPos.south(), Fluids.WATER, 4000);
        source.openOnly(open);
        var target = LPTestHelper.placeTank(helper, requesterPos.south(), Fluids.EMPTY, 0);
        target.openOnly(open);
        var provider = placeProvider(helper, providerPos);
        placeBasicPipe(helper, new BlockPos(2, 1, 1));
        var requester = placeRequester(helper, requesterPos);

        helper.startSequence()
            .thenWaitUntil(() -> {
                LPTestHelper.assertRouted(requester, provider);
                LPTestHelper.assertPowered(requester);
                LPTestHelper.assertPowered(provider);
            })
            .thenIdle(40)
            .thenExecute(() -> {
                helper.assertValueEqual(LPTestHelper.availableFluid(requester, Fluids.WATER), reaches ? 4000 : 0,
                    "mB offered from a tank open to the " + open);
                helper.assertValueEqual(
                    RequestTree.requestFluid(FluidIdentifier.get(Fluids.WATER), BUCKET, requester, null), reaches,
                    "request accepted");
            })
            .thenIdle(40)
            .thenWaitUntil(() -> LPTestHelper.assertTank(target, Fluids.WATER, reaches ? BUCKET : 0, "Requester"))
            .thenSucceed();
    }

    /* Reloading */

    /**
     * The fluids a Basic Fluid Pipe and a Fluid Terminus are set to, what is inside the pipes, and a
     * satellite's name are still there after a reload.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidPipesReload(GameTestHelper helper) {
        BlockPos sinkPos = new BlockPos(1, 1, 1);
        BlockPos terminusPos = new BlockPos(3, 1, 1);
        BlockPos satellitePos = new BlockPos(5, 1, 1);
        var sink = placeSink(helper, sinkPos, Fluids.WATER);
        transport(sink).internalTank.setFluid(new FluidStack(Fluids.WATER, 700));
        transport(sink).sideTanks[Direction.UP.ordinal()].setFluid(new FluidStack(Fluids.LAVA, 300));
        var terminus = LPTestHelper.placePipe(helper, terminusPos,
            new PipeFluidTerminus(LPItems.PIPE_FLUID_TERMINUS.get()));
        terminus.getSinkInv().setItem(0, LPTestHelper.fluidItem(Fluids.WATER));
        terminus.getSinkInv().setItem(8, LPTestHelper.fluidItem(Fluids.LAVA));
        var satellite = LPTestHelper.placePipe(helper, satellitePos,
            new PipeFluidSatellite(LPItems.PIPE_FLUID_SATELLITE.get()));
        satellite.setSatellitePipeName("fluids");

        LPTestHelper.reload(helper, sinkPos);
        LPTestHelper.reload(helper, terminusPos);
        LPTestHelper.reload(helper, satellitePos);

        var newSink = LPTestHelper.pipeAt(helper, sinkPos, PipeFluidBasic.class);
        helper.assertTrue(newSink != sink, "The pipe was not reloaded");
        assertSinks(helper, newSink, 0, Fluids.WATER);
        FluidStack inside = transport(newSink).internalTank.getFluid();
        helper.assertTrue(inside.is(Fluids.WATER) && inside.getAmount() == 700, "Inside the pipe: " + inside);
        FluidStack side = transport(newSink).sideTanks[Direction.UP.ordinal()].getFluid();
        helper.assertTrue(side.is(Fluids.LAVA) && side.getAmount() == 300, "At the side of the pipe: " + side);
        var newTerminus = LPTestHelper.pipeAt(helper, terminusPos, PipeFluidTerminus.class);
        assertSinks(helper, newTerminus, 0, Fluids.WATER);
        assertSinks(helper, newTerminus, 8, Fluids.LAVA);
        helper.assertTrue(newTerminus.getSinkInv().getItem(1).isEmpty(), "Slot 1 of the terminus should be empty");
        helper.assertValueEqual(LPTestHelper.pipeAt(helper, satellitePos, PipeFluidSatellite.class)
            .getSatellitePipeName(), "fluids", "satellite name");
        helper.succeed();
    }

    /**
     * An order the provider has not finished when it is saved is delivered in full after the reload.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidOrderKeptOverReload(GameTestHelper helper) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        BlockPos providerPos = new BlockPos(1, 1, 1);
        BlockPos requesterPos = new BlockPos(3, 1, 1);
        LPTestHelper.placeTank(helper, providerPos.south(), Fluids.WATER, 16_000);
        var target = LPTestHelper.placeTank(helper, requesterPos.south(), Fluids.EMPTY, 0);
        var provider = placeProvider(helper, providerPos);
        placeBasicPipe(helper, new BlockPos(2, 1, 1));
        var requester = placeRequester(helper, requesterPos);

        helper.startSequence()
            .thenWaitUntil(() -> assertProvides(requester, provider, Fluids.WATER))
            .thenExecute(() -> {
                helper.assertTrue(RequestTree.requestFluid(FluidIdentifier.get(Fluids.WATER), 12_000, requester, null),
                    "The request should have been accepted");
                LPTestHelper.reload(helper, providerPos);
            })
            .thenWaitUntil(() -> LPTestHelper.assertTank(target, Fluids.WATER, 12_000, "Requester"))
            .thenSucceed();
    }

    /* Screens */

    /**
     * The server side of the two pipes' screens: a slot clicked with a bucket is set to its fluid, and
     * clicked with an empty hand is cleared, also when it was empty already.
     */
    @GameTest(template = LPTestHelper.PLATFORM)
    public static void fluidSinkScreens(GameTestHelper helper) {
        BlockPos sinkPos = new BlockPos(1, 1, 1);
        BlockPos terminusPos = new BlockPos(3, 1, 1);
        var sink = LPTestHelper.placePipe(helper, sinkPos, new PipeFluidBasic(LPItems.PIPE_FLUID_BASIC.get()));
        var terminus = LPTestHelper.placePipe(helper, terminusPos,
            new PipeFluidTerminus(LPItems.PIPE_FLUID_TERMINUS.get()));
        clickSlot(helper, sink, sinkPos, NewGuiHandler.getGui(FluidBasicGui.class), 0);
        clickSlot(helper, terminus, terminusPos, NewGuiHandler.getGui(FluidTerminusGui.class), 8);
        helper.succeed();
    }

    private static void clickSlot(GameTestHelper helper, FluidSinkPipe pipe, BlockPos pos, CoordinatesGuiProvider gui,
        int slot) {
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        BlockPos absolute = helper.absolutePos(pos);
        gui.setPosX(absolute.getX()).setPosY(absolute.getY()).setPosZ(absolute.getZ());
        AbstractContainerMenu menu = gui.getContainer(player);
        menu.clicked(slot, 0, ClickType.PICKUP, player);
        helper.assertTrue(pipe.getSinkInv().getItem(slot).isEmpty(), "An empty slot should stay empty");
        menu.setCarried(new ItemStack(Items.LAVA_BUCKET));
        menu.clicked(slot, 0, ClickType.PICKUP, player);
        assertSinks(helper, pipe, slot, Fluids.LAVA);
        helper.assertTrue(menu.getCarried().is(Items.LAVA_BUCKET), "The bucket should stay in the hand");
        menu.setCarried(ItemStack.EMPTY);
        menu.clicked(slot, 0, ClickType.PICKUP, player);
        helper.assertTrue(pipe.getSinkInv().getItem(slot).isEmpty(), "The slot should have been cleared");
    }

    /**
     * The container fluids travel in has a name on the server too, that of its fluid; an empty one is
     * called what it is.
     */
    @GameTest(template = LPTestHelper.PLATFORM)
    public static void fluidContainerName(GameTestHelper helper) {
        var filled = SimpleServiceLocator.logisticsFluidManager.getFluidContainer(
            FluidIdentifier.get(Fluids.WATER).makeFluidIdentifierStack(BUCKET), helper.getLevel().registryAccess());
        helper.assertValueEqual(filled.makeNormalStack().getHoverName(),
            new FluidStack(Fluids.WATER, 1).getHoverName(), "name of a water container");
        helper.assertValueEqual(new ItemStack(LPItems.FLUID_CONTAINER.get()).getHoverName(),
            Component.translatable("item.logisticspipes.fluid_container"), "name of an empty container");
        helper.succeed();
    }

    /* Helpers */

    private static PipeItemsBasicLogistics placeBasicPipe(GameTestHelper helper, BlockPos pos) {
        return LPTestHelper.placePipe(helper, pos, new PipeItemsBasicLogistics(LPItems.PIPE_BASIC.get()));
    }

    private static PipeFluidProvider placeProvider(GameTestHelper helper, BlockPos pos) {
        return LPTestHelper.placePipe(helper, pos, new PipeFluidProvider(LPItems.PIPE_FLUID_PROVIDER.get()));
    }

    private static PipeFluidRequestLogistics placeRequester(GameTestHelper helper, BlockPos pos) {
        return LPTestHelper.placePipe(helper, pos, new PipeFluidRequestLogistics(LPItems.PIPE_FLUID_REQUEST.get()));
    }

    private static PipeFluidBasic placeSink(GameTestHelper helper, BlockPos pos, Fluid fluid) {
        return placeSink(helper, pos, new PipeFluidBasic(LPItems.PIPE_FLUID_BASIC.get()), fluid);
    }

    private static <T extends FluidSinkPipe> T placeSink(GameTestHelper helper, BlockPos pos, T pipe, Fluid fluid) {
        LPTestHelper.placePipe(helper, pos, pipe).getSinkInv().setItem(0, LPTestHelper.fluidItem(fluid));
        return pipe;
    }

    private static PipeFluidTransportLogistics transport(CoreRoutedPipe pipe) {
        return (PipeFluidTransportLogistics) pipe.transport;
    }

    private static void assertSinks(GameTestHelper helper, FluidSinkPipe pipe, int slot, Fluid fluid) {
        FluidIdentifier set = FluidIdentifier.get(pipe.getSinkInv().getItem(slot));
        helper.assertTrue(FluidIdentifier.get(fluid).equals(set), "Slot " + slot + " is set to " + set);
    }

    /**
     * Fails until {@code requester} can be given {@code fluid} by {@code provider}.
     */
    private static void assertProvides(CoreRoutedPipe requester, CoreRoutedPipe provider, Fluid fluid) {
        LPTestHelper.assertRouted(requester, provider);
        LPTestHelper.assertPowered(requester);
        LPTestHelper.assertPowered(provider);
        LPTestHelper.assertInterestedIn(provider, FluidIdentifier.get(fluid).getItemIdentifier());
    }
}
