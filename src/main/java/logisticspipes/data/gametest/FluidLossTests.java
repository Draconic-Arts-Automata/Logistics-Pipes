package logisticspipes.data.gametest;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import logisticspipes.LPConstants;
import logisticspipes.pipes.PipeItemsProviderLogistics;
import logisticspipes.pipes.PipeItemsRequestLogistics;
import logisticspipes.pipes.basic.CoreRoutedPipe;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.request.RequestTree;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.FluidIdentifierStack;
import logisticspipes.utils.item.ItemIdentifierStack;
import logisticspipes.world.item.LPItems;
import logisticspipes.world.item.LogisticsFluidContainer;

/**
 * What is inside the pipes survives a reload, a broken pipe, a full target and an order whose target is
 * gone: nothing is lost, and nothing is there twice.
 */
@GameTestHolder(LPConstants.ID)
@PrefixGameTestTemplate(false)
public final class FluidLossTests {

    private static final int TIMEOUT = 600;
    /**
     * A pipe keeps something whose target it cannot reach for up to 31 times two seconds before it
     * looks for another one.
     */
    private static final int REROUTE_TIMEOUT = 3000;

    private FluidLossTests() {
    }

    /* Reloading */

    /**
     * Every pipe of the line is reloaded while water is on its way through it.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void travellingFluidReload(GameTestHelper helper) {
        Line line = placeLine(helper, 16_000, 0);
        helper.startSequence()
            .thenWaitUntil(() -> line.assertReady(helper))
            .thenExecute(() -> requestWater(helper, 12_000))
            .thenWaitUntil(() -> reloadWhenTravelling(helper, 2))
            .thenWaitUntil(() -> reloadWhenTravelling(helper, 3))
            .thenWaitUntil(() -> LPTestHelper.assertTank(line.target(), Fluids.WATER, 12_000, "Requester"))
            .thenIdle(100)
            .thenExecute(() -> {
                LPTestHelper.assertTank(line.target(), Fluids.WATER, 12_000, "Requester");
                LPTestHelper.assertTank(line.source(), Fluids.WATER, 4_000, "Provider");
            })
            .thenSucceed();
    }

    /**
     * The same with items, which go through the same code.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void travellingItemReload(GameTestHelper helper) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        BlockPos providerPos = new BlockPos(1, 1, 1);
        BlockPos requesterPos = new BlockPos(5, 1, 1);
        LPTestHelper.placeBarrel(helper, providerPos.south(), new ItemStack(Items.DIAMOND, 32));
        var provider = LPTestHelper.placePipe(helper, providerPos,
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        for (int x = 2; x < 5; x++) {
            FluidTests.placeBasicPipe(helper, new BlockPos(x, 1, 1));
        }
        var target = LPTestHelper.placeBarrel(helper, requesterPos.south());
        var requester = LPTestHelper.placePipe(helper, requesterPos,
            new PipeItemsRequestLogistics(LPItems.PIPE_REQUEST.get()));
        helper.startSequence()
            .thenWaitUntil(() -> {
                LPTestHelper.assertRouted(requester, provider);
                LPTestHelper.assertPowered(requester);
                LPTestHelper.assertPowered(provider);
                LPTestHelper.assertInterestedIn(provider, Items.DIAMOND);
            })
            .thenExecute(() -> helper.assertTrue(
                LPTestHelper.request(requester, new ItemStack(Items.DIAMOND, 32)), "The request was refused"))
            .thenWaitUntil(() -> reloadWhenTravelling(helper, 3))
            .thenWaitUntil(() -> LPTestHelper.assertCount(target, Items.DIAMOND, 32, "Requester"))
            .thenSucceed();
    }

    /**
     * Water a provider has taken out of its tank and not sent off yet.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void waitingFluidReload(GameTestHelper helper) {
        Line line = placeLine(helper, 0, 0);
        helper.startSequence()
            .thenWaitUntil(() -> line.assertRouted(helper))
            .thenExecute(() -> {
                var provider = pipe(helper, 1);
                for (int i = 0; i < 3; i++) {
                    var routed = SimpleServiceLocator.routedItemHelper.createNewTravelItem(container(Fluids.WATER, 700));
                    routed.setDestination(pipe(helper, 5).getRouter().getSimpleID());
                    provider.queueRoutedItem(routed, Direction.SOUTH);
                }
                LPTestHelper.reload(helper, new BlockPos(1, 1, 1));
            })
            .thenWaitUntil(() -> LPTestHelper.assertTank(line.target(), Fluids.WATER, 2100, "Requester"))
            .thenSucceed();
    }

    /* Targets that are gone or full */

    /**
     * The pipe the water was going to is taken away. The water stays in the pipes, also over a reload,
     * until another pipe wants it.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = REROUTE_TIMEOUT)
    public static void fluidTargetGone(GameTestHelper helper) {
        Line line = placeLine(helper, 5000, 0);
        BlockPos requesterPos = new BlockPos(5, 1, 1);
        BlockPos sinkPos = new BlockPos(3, 1, 2);
        helper.startSequence()
            .thenWaitUntil(() -> line.assertReady(helper))
            .thenExecute(() -> requestWater(helper, 5000))
            .thenWaitUntil(() -> {
                if (pipe(helper, 2).transport.items.isEmpty()) {
                    throw LPTestHelper.failure("Nothing has reached the second pipe yet");
                }
            })
            .thenExecute(() -> helper.setBlock(requesterPos, Blocks.AIR))
            .thenIdle(1500)
            .thenExecute(() -> {
                LPTestHelper.assertTank(line.source(), Fluids.WATER, 0, "Provider");
                for (int x = 1; x < 5; x++) {
                    LPTestHelper.reload(helper, new BlockPos(x, 1, 1));
                }
                LPTestHelper.placeTank(helper, sinkPos.south(), Fluids.EMPTY, 0);
                FluidTests.placeSink(helper, sinkPos, Fluids.WATER);
            })
            .thenWaitUntil(() -> LPTestHelper.assertTank(
                LPTestHelper.blockEntity(helper, sinkPos.south(), LPTestBlocks.TankBlockEntity.class),
                Fluids.WATER, 5000, "New sink"))
            .thenSucceed();
    }

    /**
     * More water than the target's tank and pipe have room for: the rest waits in the pipe, and goes in
     * once there is room.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = REROUTE_TIMEOUT)
    public static void fluidTargetFull(GameTestHelper helper) {
        Line line = placeLine(helper, 16_000, 15_500);
        helper.startSequence()
            .thenWaitUntil(() -> line.assertReady(helper))
            .thenExecute(() -> requestWater(helper, 16_000))
            .thenWaitUntil(() -> LPTestHelper.assertTank(line.source(), Fluids.WATER, 0, "Provider"))
            .thenIdle(300)
            .thenExecute(() -> {
                LPTestHelper.assertTank(line.target(), Fluids.WATER, 16_000, "Requester");
                line.target().tank.drain(16_000, IFluidHandler.FluidAction.EXECUTE);
            })
            .thenWaitUntil(() -> LPTestHelper.assertTank(line.target(), Fluids.WATER, 15_500, "Requester"))
            .thenIdle(100)
            .thenExecute(() -> LPTestHelper.assertTank(line.target(), Fluids.WATER, 15_500, "Requester"))
            .thenSucceed();
    }

    /* Broken pipes */

    /**
     * What a pipe held drops as filled fluid containers, one for each fluid, which can be emptied into
     * a tank by hand.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidBrokenPipe(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, 1, 3);
        BlockPos tankPos = new BlockPos(6, 1, 6);
        var pipe = FluidTests.placeSink(helper, pos, Fluids.WATER);
        var transport = FluidTests.transport(pipe);
        transport.internalTank.setFluid(new FluidStack(Fluids.WATER, 700));
        transport.sideTanks[Direction.UP.ordinal()].setFluid(new FluidStack(Fluids.WATER, 50));
        transport.sideTanks[Direction.DOWN.ordinal()].setFluid(new FluidStack(Fluids.LAVA, 300));
        pipe.queueRoutedItem(SimpleServiceLocator.routedItemHelper.createNewTravelItem(container(Fluids.LAVA, 20)),
            Direction.UP);
        helper.setBlock(pos, Blocks.AIR);
        List<ItemStack> dropped = droppedContainers(helper);
        helper.assertValueEqual(dropped.size(), 2, "containers dropped");
        assertHolds(helper, dropped, Fluids.WATER, 750);
        assertHolds(helper, dropped, Fluids.LAVA, 320);

        var tank = LPTestHelper.placeTank(helper, tankPos, Fluids.WATER, LPTestBlocks.TankBlockEntity.CAPACITY - 500);
        ItemStack water = find(dropped, Fluids.WATER);
        useOn(helper, water, tankPos);
        LPTestHelper.assertTank(tank, Fluids.WATER, LPTestBlocks.TankBlockEntity.CAPACITY, "Tank");
        assertHolds(helper, List.of(water), Fluids.WATER, 250);
        tank.tank.drain(1000, IFluidHandler.FluidAction.EXECUTE);
        useOn(helper, water, tankPos);
        LPTestHelper.assertTank(tank, Fluids.WATER, LPTestBlocks.TankBlockEntity.CAPACITY - 750, "Tank");
        helper.assertTrue(water.isEmpty(), "The emptied container should be used up");
        ItemStack lava = find(dropped, Fluids.LAVA);
        useOn(helper, lava, tankPos);
        assertHolds(helper, List.of(lava), Fluids.LAVA, 320);
        helper.succeed();
    }

    /**
     * A pipe that is broken while water is on its way through it drops that water.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidBrokenOnTheWay(GameTestHelper helper) {
        Line line = placeLine(helper, 3000, 0);
        helper.startSequence()
            .thenWaitUntil(() -> line.assertReady(helper))
            .thenExecute(() -> requestWater(helper, 3000))
            .thenWaitUntil(() -> {
                if (pipe(helper, 3).transport.items.isEmpty()) {
                    throw LPTestHelper.failure("Nothing has reached the third pipe yet");
                }
                helper.setBlock(new BlockPos(3, 1, 1), Blocks.AIR);
            })
            .thenExecute(() -> assertHolds(helper, droppedContainers(helper), Fluids.WATER, 3000))
            .thenSucceed();
    }

    /**
     * A chemical that is not in the game (Mekanism or the mod it came from has been taken out) stays in the
     * pipe with its amount, does not hold up water, and drops when the pipe is broken.
     */
    @GameTest(template = LPTestHelper.PLATFORM)
    public static void unknownChemicalKept(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, 1, 3);
        var chemical = FluidIdentifier.getChemical(
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("removed_mod", "strange_gas"));
        var pipe = FluidTests.placeSink(helper, pos, Fluids.WATER);
        FluidTests.transport(pipe).getInnerTank(chemical).fill(chemical.makeFluidIdentifierStack(700), true);
        pipe.queueRoutedItem(SimpleServiceLocator.routedItemHelper.createNewTravelItem(
            SimpleServiceLocator.logisticsFluidManager.getFluidContainer(chemical.makeFluidIdentifierStack(20),
                logisticspipes.proxy.LPRegistries.access())), Direction.UP);
        LPTestHelper.reload(helper, pos);
        LPTestHelper.reload(helper, pos);
        var transport = FluidTests.transport(LPTestHelper.pipeAt(helper, pos, CoreRoutedPipe.class));
        helper.assertValueEqual(transport.getInnerTank(chemical).getAmount(chemical), 700, "mB after a reload");
        helper.assertValueEqual(transport.internalTank.fill(new FluidStack(Fluids.WATER, 100),
            IFluidHandler.FluidAction.EXECUTE), 100, "mB of water taken beside it");
        helper.assertFalse(chemical.getHoverName().getString().isEmpty(), "It has no name");
        helper.setBlock(pos, Blocks.AIR);
        List<ItemStack> dropped = droppedContainers(helper);
        helper.assertValueEqual(dropped.size(), 2, "containers dropped");
        helper.assertTrue(dropped.stream().map(FluidLossTests::content)
            .anyMatch(content -> content.getFluid().equals(chemical) && content.getAmount() == 720),
            "The chemical is not all there: " + dropped.stream().map(FluidLossTests::content).toList());
        helper.succeed();
    }

    /* Helpers */

    private record Line(LPTestBlocks.TankBlockEntity source, LPTestBlocks.TankBlockEntity target) {

        void assertRouted(GameTestHelper helper) {
            var provider = pipe(helper, 1);
            var requester = pipe(helper, 5);
            LPTestHelper.assertRouted(requester, provider);
            LPTestHelper.assertRouted(provider, requester);
            LPTestHelper.assertPowered(requester);
            LPTestHelper.assertPowered(provider);
        }

        void assertReady(GameTestHelper helper) {
            assertRouted(helper);
            FluidTests.assertProvides(pipe(helper, 5), pipe(helper, 1), Fluids.WATER);
        }
    }

    /**
     * A provider with {@code source} mB of water, three basic pipes, and a request pipe whose tank has
     * {@code target} mB in it.
     */
    private static Line placeLine(GameTestHelper helper, int source, int target) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        var sourceTank = LPTestHelper.placeTank(helper, new BlockPos(1, 1, 2), Fluids.WATER, source);
        FluidTests.placeProvider(helper, new BlockPos(1, 1, 1));
        for (int x = 2; x < 5; x++) {
            FluidTests.placeBasicPipe(helper, new BlockPos(x, 1, 1));
        }
        var targetTank = LPTestHelper.placeTank(helper, new BlockPos(5, 1, 2), Fluids.WATER, target);
        FluidTests.placeRequester(helper, new BlockPos(5, 1, 1));
        return new Line(sourceTank, targetTank);
    }

    private static CoreRoutedPipe pipe(GameTestHelper helper, int x) {
        return LPTestHelper.pipeAt(helper, new BlockPos(x, 1, 1), CoreRoutedPipe.class);
    }

    private static void requestWater(GameTestHelper helper, int amount) {
        var requester = LPTestHelper.pipeAt(helper, new BlockPos(5, 1, 1),
            logisticspipes.pipes.PipeFluidRequestLogistics.class);
        helper.assertTrue(RequestTree.requestFluid(FluidIdentifier.get(Fluids.WATER), amount, requester, null),
            "The request should have been accepted");
    }

    private static void reloadWhenTravelling(GameTestHelper helper, int x) {
        if (pipe(helper, x).transport.items.isEmpty()) {
            throw LPTestHelper.failure("Nothing in pipe %d", x);
        }
        LPTestHelper.reload(helper, new BlockPos(x, 1, 1));
    }

    static ItemIdentifierStack container(Fluid fluid, int amount) {
        return SimpleServiceLocator.logisticsFluidManager.getFluidContainer(
            FluidIdentifier.get(fluid).makeFluidIdentifierStack(amount),
            logisticspipes.proxy.LPRegistries.access());
    }

    static FluidIdentifierStack content(ItemStack stack) {
        return SimpleServiceLocator.logisticsFluidManager.getFluidFromContainer(
            ItemIdentifierStack.getFromStack(stack), logisticspipes.proxy.LPRegistries.access());
    }

    /**
     * The fluid containers lying about in the test area, taken off the ground.
     */
    static List<ItemStack> droppedContainers(GameTestHelper helper) {
        AABB area = new AABB(Vec3.atLowerCornerOf(helper.absolutePos(BlockPos.ZERO)),
            Vec3.atLowerCornerOf(helper.absolutePos(new BlockPos(9, 5, 9))));
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, area.inflate(1)).stream()
            .filter(entity -> entity.getItem().getItem() instanceof LogisticsFluidContainer)
            .map(entity -> {
                ItemStack stack = entity.getItem().copy();
                entity.discard();
                return stack;
            }).toList();
    }

    static ItemStack find(List<ItemStack> containers, Fluid fluid) {
        for (ItemStack stack : containers) {
            var content = content(stack);
            if (content != null && content.getFluid().equals(FluidIdentifier.get(fluid))) {
                return stack;
            }
        }
        throw LPTestHelper.failure("No container with %s among %s", fluid, containers);
    }

    private static void assertHolds(GameTestHelper helper, List<ItemStack> containers, Fluid fluid, int amount) {
        helper.assertValueEqual(content(find(containers, fluid)).getAmount(), amount, "mB in the container");
    }

    /**
     * Right-clicks the top of the block at {@code pos} with {@code stack}.
     */
    static void useOn(GameTestHelper helper, ItemStack stack, BlockPos pos) {
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        BlockPos absolute = helper.absolutePos(pos);
        stack.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND,
            new BlockHitResult(Vec3.atCenterOf(absolute), Direction.UP, absolute, false)));
    }
}
