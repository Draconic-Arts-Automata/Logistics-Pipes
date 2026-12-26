package logisticspipes.data.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluid;

import net.neoforged.neoforge.fluids.FluidStack;

import logisticspipes.data.gametest.LPTestBlocks.TankBlockEntity;
import logisticspipes.interfaces.routing.IRequestItems;
import logisticspipes.pipes.basic.CoreRoutedPipe;
import logisticspipes.pipes.basic.LogisticsBlockGenericPipe;
import logisticspipes.pipes.upgrades.UpgradeManager;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.request.RequestTree;
import logisticspipes.routing.ServerRouter;
import logisticspipes.routing.order.IOrderInfoProvider.ResourceType;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.FluidIdentifierStack;
import logisticspipes.utils.item.ItemIdentifier;
import logisticspipes.utils.item.ItemIdentifierStack;
import logisticspipes.world.level.block.LPBlocks;
import logisticspipes.pipes.basic.LogisticsTileGenericPipe;
import logisticspipes.world.level.block.entity.LogisticsPowerJunctionBlockEntity;

/**
 * Builds logistics networks inside a game test and checks what they did. Positions are relative to
 * the test structure, like every other {@link GameTestHelper} call.
 *
 * <p>A trimmed port of the 26.1 line's helper, to the older GameTest API of 1.21.1: assertions take
 * a plain message, and failures are thrown as {@link GameTestAssertException}.</p>
 */
public final class LPTestHelper {

    /**
     * The flat 9x5x9 platform every test is built on: smooth stone at y = 0, air above.
     */
    public static final String PLATFORM = "test/platform_9x9";

    private LPTestHelper() {
    }

    public static <T extends CoreRoutedPipe> T placePipe(GameTestHelper helper, BlockPos pos, T pipe) {
        if (!LogisticsBlockGenericPipe.placePipe(pipe, helper.getLevel(), helper.absolutePos(pos),
            LPBlocks.PIPE.get())) {
            throw failure("Could not place %s at %s", pipe, pos);
        }
        return pipe;
    }

    /**
     * The block entity at {@code pos}, which has to be a {@code type}.
     */
    public static <T extends BlockEntity> T blockEntity(GameTestHelper helper, BlockPos pos, Class<T> type) {
        BlockEntity blockEntity = helper.getBlockEntity(pos);
        if (!type.isInstance(blockEntity)) {
            throw failure("Expected a %s at %s, found %s", type.getSimpleName(), pos, blockEntity);
        }
        return type.cast(blockEntity);
    }

    /**
     * A power junction charged well beyond what any test spends, so a test only fails on power when
     * power is what it is about.
     */
    public static void placePowerJunction(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, LPBlocks.POWER_JUNCTION.get());
        blockEntity(helper, pos, LogisticsPowerJunctionBlockEntity.class).addEnergy(1_000_000);
    }

    /**
     * Barrels, not chests: two chests next to each other merge into one double chest.
     */
    public static BarrelBlockEntity placeBarrel(GameTestHelper helper, BlockPos pos, ItemStack... stacks) {
        helper.setBlock(pos, Blocks.BARREL);
        BarrelBlockEntity barrel = blockEntity(helper, pos, BarrelBlockEntity.class);
        for (int i = 0; i < stacks.length; i++) {
            barrel.setItem(i, stacks[i]);
        }
        return barrel;
    }

    /**
     * Fails until {@code from} has finished its first tick and has a route to {@code to}; meant for
     * {@code thenWaitUntil}, since the routing tables are built off the server thread.
     */
    public static void assertRouted(CoreRoutedPipe from, CoreRoutedPipe to) {
        if (from.initialInit() || to.initialInit() || from.getRouter().getDistanceTo(to.getRouter()).isEmpty()) {
            throw failure("%s has no route to %s yet", describe(from), describe(to));
        }
    }

    /**
     * Fails until {@code pipe} can draw power. A pipe finds its power junction through its own
     * routing table, so being routed to is not enough: a sink without power turns items away.
     */
    public static void assertPowered(CoreRoutedPipe pipe) {
        if (!pipe.canUseEnergy(1)) {
            throw failure("%s has no power yet", describe(pipe));
        }
    }

    /**
     * Fails until {@code pipe} has declared an interest in {@code item}. Requests only look for
     * providers and crafters among the pipes interested in what they want, and a pipe refreshes its
     * interests only now and then, so a pipe configured a moment ago is not found yet.
     */
    public static void assertInterestedIn(CoreRoutedPipe pipe, Item item) {
        assertInterestedIn(pipe, ItemIdentifier.get(item));
    }

    public static void assertInterestedIn(CoreRoutedPipe pipe, ItemIdentifier item) {
        if (!ServerRouter.getRoutersInterestedIn(item).get(pipe.getRouter().getSimpleID())) {
            throw failure("%s is not interested in %s yet", describe(pipe), item);
        }
    }

    public static <T extends CoreRoutedPipe & IRequestItems> boolean request(T requester, ItemStack stack) {
        return RequestTree.request(ItemIdentifierStack.getFromStack(stack), requester, null, null);
    }

    /**
     * Asks for as much of {@code stack} as the network can give, and returns how much that is.
     */
    public static <T extends CoreRoutedPipe & IRequestItems> int requestPartial(T requester, ItemStack stack) {
        return RequestTree.requestPartial(ItemIdentifierStack.getFromStack(stack), requester, null);
    }

    public static int count(Container container, Item item) {
        int count = 0;
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (stack.is(item)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    public static void assertCount(Container container, Item item, int expected, String where) {
        int actual = count(container, item);
        if (actual != expected) {
            throw failure("%s should hold %d %s, holds %d", where, expected, item, actual);
        }
    }

    public static GameTestAssertException failure(String format, Object... args) {
        return new GameTestAssertException(format.formatted(args));
    }

    private static String describe(CoreRoutedPipe pipe) {
        return pipe.getClass().getSimpleName() + " at " + pipe.getPos();
    }

    /**
     * Puts a fresh block entity in place of the one at {@code pos}, loaded from what the old one
     * saved, the way a chunk going out of view and coming back would.
     */
    public static void reload(GameTestHelper helper, BlockPos pos) {
        var level = helper.getLevel();
        var absolute = helper.absolutePos(pos);
        var registries = level.registryAccess();
        var old = blockEntity(helper, pos, BlockEntity.class);
        var saved = old.saveWithFullMetadata(registries);
        old.onChunkUnloaded();
        level.removeBlockEntity(absolute);
        var fresh = BlockEntity.loadStatic(absolute, level.getBlockState(absolute), saved, registries);
        if (fresh == null) {
            throw failure("Could not load the block entity at %s back", pos);
        }
        level.setBlockEntity(fresh);
    }

    /**
     * How many orders the pipe at {@code pos} has waiting for something to be crafted.
     */
    public static int craftingOrders(GameTestHelper helper, BlockPos pos) {
        int count = 0;
        for (var order : pipeAt(helper, pos).getItemOrderManager()) {
            if (order.getType() == ResourceType.CRAFTING) {
                count++;
            }
        }
        return count;
    }

    private static CoreRoutedPipe pipeAt(GameTestHelper helper, BlockPos pos) {
        return pipeAt(helper, pos, CoreRoutedPipe.class);
    }

    /**
     * The pipe at {@code pos}, which has to be a {@code type}; needed after a reload, which replaces it.
     */
    public static <T extends CoreRoutedPipe> T pipeAt(GameTestHelper helper, BlockPos pos, Class<T> type) {
        var pipe = blockEntity(helper, pos, LogisticsTileGenericPipe.class).pipe;
        if (!type.isInstance(pipe)) {
            throw failure("Expected a %s at %s, found %s", type.getSimpleName(), pos, pipe);
        }
        return type.cast(pipe);
    }

    /**
     * Puts {@code upgrade} in the first free upgrade slot of {@code pipe}.
     */
    public static void addUpgrade(CoreRoutedPipe pipe, ItemLike upgrade) {
        var upgrades = ((UpgradeManager) pipe.getUpgradeManager()).inv;
        for (int i = 0; i < upgrades.getContainerSize(); i++) {
            if (upgrades.getItem(i).isEmpty()) {
                upgrades.setItem(i, new ItemStack(upgrade));
                upgrades.setChanged();
                return;
            }
        }
        throw failure("No free upgrade slot on %s", describe(pipe));
    }

    /* Fluids */

    /**
     * A tank with {@code amount} mB of {@code fluid} in it, open on all sides.
     */
    public static TankBlockEntity placeTank(GameTestHelper helper, BlockPos pos, Fluid fluid, int amount) {
        helper.setBlock(pos, LPTestBlocks.TANK.get());
        TankBlockEntity tank = blockEntity(helper, pos, TankBlockEntity.class);
        if (amount > 0) {
            tank.tank.setFluid(new FluidStack(fluid, amount));
        }
        return tank;
    }

    /**
     * Fails unless {@code tank} holds {@code amount} mB of {@code fluid} and nothing else.
     */
    public static void assertTank(TankBlockEntity tank, Fluid fluid, int amount, String where) {
        FluidStack content = tank.tank.getFluid();
        if (amount == 0 ? !content.isEmpty() : !content.is(fluid) || content.getAmount() != amount) {
            throw failure("%s should hold %d mB of %s, holds %s", where, amount,
                BuiltInRegistries.FLUID.getKey(fluid), content);
        }
    }

    /**
     * The item that stands for {@code fluid} in the slots of a pipe's screen.
     */
    public static ItemStack fluidItem(Fluid fluid) {
        return FluidIdentifier.get(fluid).getItemIdentifier().makeNormalStack(1);
    }

    /**
     * How much of {@code fluid} the network of {@code requester} says it can give.
     */
    public static int availableFluid(CoreRoutedPipe requester, Fluid fluid) {
        FluidIdentifier wanted = FluidIdentifier.get(fluid);
        return SimpleServiceLocator.logisticsFluidManager
            .getAvailableFluid(requester.getRouter().getIRoutersByCost()).stream()
            .filter(stack -> wanted.equals(stack.getFluid()))
            .mapToInt(FluidIdentifierStack::getAmount)
            .sum();
    }
}
