package logisticspipes.data.gametest;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import com.mojang.brigadier.exceptions.CommandSyntaxException;

import logisticspipes.LPConfigs;
import logisticspipes.LPConstants;
import logisticspipes.logisticspipes.IRoutedItem;
import logisticspipes.modules.ModuleActiveSupplier;
import logisticspipes.pipes.PipeFluidRequestLogistics;
import logisticspipes.pipes.PipeFluidSupplierMk2;
import logisticspipes.pipes.PipeItemsCraftingLogistics;
import logisticspipes.pipes.PipeItemsFluidSupplier;
import logisticspipes.pipes.PipeItemsProviderLogistics;
import logisticspipes.pipes.PipeItemsRequestLogistics;
import logisticspipes.pipes.PipeItemsSupplierLogistics;
import logisticspipes.pipes.basic.CoreRoutedPipe;
import logisticspipes.pipes.basic.LogisticsTileGenericPipe;
import logisticspipes.proxy.LPRegistries;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.routing.ItemRoutingInformation;
import logisticspipes.ticks.RoutingTableUpdateThread;
import logisticspipes.transport.LPTravelingItem;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.item.ItemIdentifier;
import logisticspipes.utils.item.ItemIdentifierStack;
import logisticspipes.utils.tuples.Pair;
import logisticspipes.utils.tuples.Triplet;
import logisticspipes.world.item.LPItems;
import logisticspipes.world.level.block.LPBlocks;
import logisticspipes.world.level.block.entity.LogisticsCraftingTableBlockEntity;

/**
 * Nothing a pipe or a block holds may be lost, or be there twice, when the world is saved and loaded.
 * The tests save the way a server does that stops, chunk by chunk, and load what is in that data.
 */
@GameTestHolder(LPConstants.ID)
@PrefixGameTestTemplate(false)
public final class KeptContentTests {

    private static final int TIMEOUT = 1000;
    /**
     * A supplier first looks at its inventory up to 620 ticks after it was placed.
     */
    private static final int SUPPLIER_TIMEOUT = 4000;

    private KeptContentTests() {
    }

    /* Under way */

    /**
     * These tests are to find code that reaches for the client on a dedicated server, so they have to run
     * without the client classes, as such a server does.
     */
    @GameTest(template = LPTestHelper.PLATFORM)
    public static void noClientClassesHere(GameTestHelper helper) {
        try {
            Class.forName("net.minecraft.client.Minecraft");
        } catch (ClassNotFoundException | LinkageError | RuntimeException expected) {
            helper.succeed();
            return;
        }
        throw LPTestHelper.failure("The client classes are there");
    }

    /**
     * A supplier with room for 640 cobblestone at the other end of twelve pipes. The world is saved and
     * loaded five times while they fill up: it gets exactly 640, and the rest stays where it is.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void supplierLineRestart(GameTestHelper helper) {
        supplierLine(helper, 0, pause -> reloadArea(helper));
    }

    /**
     * The same with a server that starts again each time: the end with the supplier begins to tick later
     * than the rest, so parcels wait in the buffers for it. None may be ordered a second time.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void supplierStartsLater(GameTestHelper helper) {
        supplierLine(helper, 20, pause -> {
            Runnable start = restart(helper, pos -> pos.getX() >= 4);
            helper.runAfterDelay(20 + pause, start);
        });
    }

    /**
     * The same with the provider's end starting later than the supplier.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void providerStartsLater(GameTestHelper helper) {
        supplierLine(helper, 20, pause -> {
            Runnable start = restart(helper, pos -> pos.getX() < 4);
            helper.runAfterDelay(20 + pause, start);
        });
    }

    private static void supplierLine(GameTestHelper helper, int late, java.util.function.IntConsumer restart) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        BlockPos sourcePos = new BlockPos(1, 1, 2);
        BlockPos targetPos = new BlockPos(4, 1, 4);
        var source = LPTestHelper.placeBarrel(helper, sourcePos);
        for (int i = 0; i < 20; i++) {
            source.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
        }
        LPTestHelper.placeBarrel(helper, targetPos);
        LPTestHelper.placePipe(helper, new BlockPos(1, 1, 1),
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        placeLongLine(helper);
        var supplier = LPTestHelper.placePipe(helper, new BlockPos(4, 1, 3),
            new PipeItemsSupplierLogistics(LPItems.PIPE_SUPPLIER.get()));
        var stock = ((ModuleActiveSupplier) supplier.getLogisticsModule()).inventory;
        for (int i = 0; i < 9; i++) {
            stock.setItem(i, new ItemStack(Items.COBBLESTONE, i == 8 ? 72 : 71));
        }
        var sequence = helper.startSequence();
        for (int pause : new int[] {0, 3, 15, 40, 111}) {
            sequence = sequence
                .thenWaitUntil(() -> assertTravelling(helper, new BlockPos(6, 1, 3)))
                .thenIdle(pause)
                .thenExecute(() -> restart.accept(pause))
                // Until every part has started again.
                .thenIdle(late == 0 ? 0 : late + pause + 2);
        }
        sequence
            .thenWaitUntil(() -> {
                int left = LPTestHelper.count(source(helper, sourcePos), Items.COBBLESTONE);
                int there = LPTestHelper.count(source(helper, targetPos), Items.COBBLESTONE);
                if (there != 640) {
                    throw LPTestHelper.failure("The supplier has %d of 640, and %d of 1280 are left", there, left);
                }
            })
            .thenIdle(700)
            .thenExecute(() -> {
                assertBarrel(helper, targetPos, Items.COBBLESTONE, 640);
                assertBarrel(helper, sourcePos, Items.COBBLESTONE, 640);
            })
            .thenSucceed();
    }

    private static BarrelBlockEntity source(GameTestHelper helper, BlockPos pos) {
        return LPTestHelper.blockEntity(helper, pos, BarrelBlockEntity.class);
    }

    /**
     * The same for fluids: the fluid supplier keeps 12 buckets, no more.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void fluidSupplierLineRestart(GameTestHelper helper) {
        BlockPos sourcePos = new BlockPos(1, 1, 2);
        BlockPos targetPos = new BlockPos(4, 1, 4);
        placeFluidSupplierLine(helper);
        helper.startSequence()
            .thenWaitUntil(() -> assertTravelling(helper, new BlockPos(4, 1, 1)))
            .thenExecute(() -> reloadArea(helper))
            .thenIdle(3)
            .thenExecute(() -> reloadArea(helper))
            .thenWaitUntil(() -> assertTravelling(helper, new BlockPos(6, 1, 3)))
            .thenExecute(() -> reloadArea(helper))
            .thenWaitUntil(() -> LPTestHelper.assertTank(tank(helper, targetPos), Fluids.WATER, 12_000, "Supplier"))
            .thenIdle(500)
            .thenExecute(() -> {
                LPTestHelper.assertTank(tank(helper, targetPos), Fluids.WATER, 12_000, "Supplier");
                LPTestHelper.assertTank(tank(helper, sourcePos), Fluids.WATER, 4000, "Provider");
            })
            .thenSucceed();
    }

    /**
     * Items a pipe has taken and not sent off yet.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void waitingItemsRestart(GameTestHelper helper) {
        placeRequestLine(helper, 0);
        helper.startSequence()
            .thenWaitUntil(() -> assertLineReady(helper, false))
            .thenExecute(() -> {
                var provider = LPTestHelper.pipeAt(helper, new BlockPos(1, 1, 1), CoreRoutedPipe.class);
                int target = requester(helper).getRouter().getSimpleID();
                for (int i = 0; i < 3; i++) {
                    var routed = SimpleServiceLocator.routedItemHelper
                        .createNewTravelItem(ItemIdentifierStack.getFromStack(new ItemStack(Items.DIAMOND, 20)));
                    routed.setDestination(target);
                    provider.queueRoutedItem(routed, Direction.SOUTH);
                }
                reloadArea(helper);
            })
            .thenWaitUntil(() -> assertBarrel(helper, new BlockPos(7, 1, 2), Items.DIAMOND, 60))
            .thenSucceed();
    }

    /**
     * After a restart the provider ticks before the chunk with the other end of the line does, which has
     * no routers until then. What is on its way there waits for it.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void farEndStartsLater(GameTestHelper helper) {
        farEndStartsLater(helper, 150);
    }

    /**
     * The same when the far end stays out of reach for longer than a pipe waits for a lost destination.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void farEndStartsMuchLater(GameTestHelper helper) {
        farEndStartsLater(helper, 1700);
    }

    private static void farEndStartsLater(GameTestHelper helper, int ticks) {
        placeRequestLine(helper, 64);
        Runnable[] startFarEnd = new Runnable[1];
        helper.startSequence()
            .thenWaitUntil(() -> assertLineReady(helper, true))
            .thenExecute(() -> {
                helper.assertTrue(LPTestHelper.request(requester(helper), new ItemStack(Items.COBBLESTONE, 64)),
                    "The request was refused");
                queueDiamonds(helper);
            })
            .thenWaitUntil(() -> assertTravelling(helper, new BlockPos(2, 1, 1)))
            .thenExecute(() -> {
                queueDiamonds(helper);
                startFarEnd[0] = restart(helper, pos -> pos.getX() >= 4);
            })
            .thenIdle(ticks)
            // Once more, with everything in the buffers of the pipes.
            .thenExecute(() -> startFarEnd[0] = restart(helper, pos -> pos.getX() >= 4))
            .thenIdle(100)
            .thenExecute(() -> {
                assertNothingDropped(helper);
                startFarEnd[0].run();
            })
            .thenWaitUntil(() -> {
                assertBarrel(helper, new BlockPos(7, 1, 2), Items.DIAMOND, 120);
                assertBarrel(helper, new BlockPos(7, 1, 2), Items.COBBLESTONE, 64);
            })
            .thenExecute(() -> assertNothingDropped(helper))
            .thenSucceed();
    }

    private static void queueDiamonds(GameTestHelper helper) {
        var provider = LPTestHelper.pipeAt(helper, new BlockPos(1, 1, 1), CoreRoutedPipe.class);
        int target = requester(helper).getRouter().getSimpleID();
        for (int i = 0; i < 3; i++) {
            var routed = SimpleServiceLocator.routedItemHelper
                .createNewTravelItem(ItemIdentifierStack.getFromStack(new ItemStack(Items.DIAMOND, 20)));
            routed.setDestination(target);
            provider.queueRoutedItem(routed, Direction.SOUTH);
        }
    }

    /**
     * The missing pipe of a line is put in while the threads that work out the routes are busy, and the pipes
     * ask for their routes each tick, as those with waiting parcels do. Every pipe has to know the whole line
     * afterwards: one that keeps an old table holds what is waiting in it until the next change to the network.
     */
    @GameTest(template = LPTestHelper.PLATFORM, batch = "busyRoutes", timeoutTicks = SUPPLIER_TIMEOUT)
    public static void routesKnownAfterReconnecting(GameTestHelper helper) {
        BlockPos gap = new BlockPos(4, 1, 4);
        List<BlockPos> ends = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(1, 1, 1, 7, 1, 7)) {
            if ((pos.getZ() == 4 || pos.getX() != 4) && !pos.equals(gap)) {
                ends.add(pos.immutable());
                FluidTests.placeBasicPipe(helper, pos.immutable());
            }
        }
        CountDownLatch release = new CountDownLatch(1);
        helper.startSequence()
            .thenIdle(60)
            .thenExecute(() -> {
                keepRoutingThreadsBusy(helper, release);
                FluidTests.placeBasicPipe(helper, gap);
            })
            .thenExecuteFor(60, () -> missingRoutes(helper, ends))
            .thenExecute(release::countDown)
            .thenIdle(100)
            .thenExecute(() -> helper.assertValueEqual(missingRoutes(helper, ends), 0, "missing routes"))
            .thenSucceed();
    }

    /**
     * Parcels wait for a far end that starts while the routing threads are busy. They have to go on by
     * themselves soon after, and not only at the next change to the network.
     */
    @GameTest(template = LPTestHelper.PLATFORM, batch = "busyItems", timeoutTicks = SUPPLIER_TIMEOUT)
    public static void parcelsGoOnWhenRoutingIsBusy(GameTestHelper helper) {
        placeRequestLine(helper, 64);
        Runnable[] startFarEnd = new Runnable[1];
        CountDownLatch release = new CountDownLatch(1);
        helper.startSequence()
            .thenWaitUntil(() -> assertLineReady(helper, true))
            .thenExecute(() -> queueDiamonds(helper))
            .thenWaitUntil(() -> assertTravelling(helper, new BlockPos(2, 1, 1)))
            .thenExecute(() -> startFarEnd[0] = restart(helper, pos -> pos.getX() >= 4))
            .thenIdle(150)
            .thenExecute(() -> {
                keepRoutingThreadsBusy(helper, release);
                startFarEnd[0].run();
            })
            .thenIdle(200)
            .thenExecute(release::countDown)
            .thenIdle(400)
            .thenExecute(() -> {
                assertBarrel(helper, new BlockPos(7, 1, 2), Items.DIAMOND, 60);
                assertNothingDropped(helper);
            })
            .thenSucceed();
    }

    /**
     * Only one test at a time may do this: give each a batch of its own.
     */
    static void keepRoutingThreadsBusy(GameTestHelper helper, CountDownLatch release) {
        for (int i = 0; i < LPConfigs.COMMON.MULTI_THREAD_NUMBER.getAsInt(); i++) {
            CountDownLatch started = new CountDownLatch(1);
            RoutingTableUpdateThread.add(new BusyTask(started, release));
            try {
                // One at a time, so that none is left in the queue, where it could not be compared.
                helper.assertTrue(started.await(5, TimeUnit.SECONDS), "A routing thread did not start");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private record BusyTask(CountDownLatch started, CountDownLatch release) implements Runnable, Comparable<Object> {

        @Override
        public void run() {
            started.countDown();
            try {
                release.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public int compareTo(Object other) {
            return -1;
        }
    }

    private static int missingRoutes(GameTestHelper helper, List<BlockPos> pipes) {
        int missing = 0;
        for (BlockPos from : pipes) {
            for (BlockPos to : List.of(new BlockPos(1, 1, 1), new BlockPos(7, 1, 7))) {
                if (!LPTestHelper.pipeAt(helper, from, CoreRoutedPipe.class).getRouter().hasRoute(
                    LPTestHelper.pipeAt(helper, to, CoreRoutedPipe.class).getRouter().getSimpleID(), true,
                    ItemIdentifierStack.getFromStack(new ItemStack(Items.DIAMOND)).getItem())) {
                    missing++;
                }
            }
        }
        return missing;
    }

    /**
     * The same for a fluid, which would end up in a container on the ground or in the wrong tank.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void farEndOfFluidLineStartsLater(GameTestHelper helper) {
        BlockPos sourcePos = new BlockPos(1, 1, 2);
        BlockPos targetPos = new BlockPos(4, 1, 4);
        placeFluidSupplierLine(helper);
        Runnable[] startFarEnd = new Runnable[1];
        helper.startSequence()
            .thenWaitUntil(() -> assertTravelling(helper, new BlockPos(3, 1, 1)))
            .thenExecute(() -> startFarEnd[0] = restart(helper, pos -> pos.getX() >= 4))
            .thenIdle(1500)
            .thenExecute(() -> startFarEnd[0] = restart(helper, pos -> pos.getX() >= 4))
            .thenIdle(100)
            .thenExecute(() -> {
                assertNothingDropped(helper);
                startFarEnd[0].run();
            })
            .thenWaitUntil(() -> LPTestHelper.assertTank(tank(helper, targetPos), Fluids.WATER, 12_000, "Supplier"))
            .thenIdle(300)
            .thenExecute(() -> {
                LPTestHelper.assertTank(tank(helper, targetPos), Fluids.WATER, 12_000, "Supplier");
                LPTestHelper.assertTank(tank(helper, sourcePos), Fluids.WATER, 4000, "Provider");
                assertNothingDropped(helper);
            })
            .thenSucceed();
    }

    /**
     * The far end does not come back at all: what was on its way there stays in the pipes.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void farEndNeverStarts(GameTestHelper helper) {
        farEndGone(helper, false);
    }

    /**
     * The far end comes back, and its pipe is broken then. Nothing is lost and the server keeps running.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void farEndRemovedAfterStart(GameTestHelper helper) {
        farEndGone(helper, true);
    }

    private static void farEndGone(GameTestHelper helper, boolean removed) {
        placeRequestLine(helper, 64);
        Runnable[] startFarEnd = new Runnable[1];
        var sequence = helper.startSequence()
            .thenWaitUntil(() -> assertLineReady(helper, true))
            .thenExecute(() -> {
                helper.assertTrue(LPTestHelper.request(requester(helper), new ItemStack(Items.COBBLESTONE, 64)),
                    "The request was refused");
                queueDiamonds(helper);
            })
            .thenWaitUntil(() -> assertTravelling(helper, new BlockPos(2, 1, 1)))
            .thenExecute(() -> {
                queueDiamonds(helper);
                startFarEnd[0] = restart(helper, pos -> pos.getX() >= 4);
            })
            .thenIdle(100);
        if (removed) {
            sequence = sequence
                .thenExecute(() -> startFarEnd[0].run())
                .thenIdle(3)
                .thenExecute(() -> {
                    helper.assertFalse(requester(helper).stillNeedReplace(), "The requester has not started");
                    helper.setBlock(new BlockPos(7, 1, 1), Blocks.AIR);
                });
        }
        sequence
            .thenIdle(1700)
            .thenExecute(() -> {
                if (!removed) {
                    assertNothingDropped(helper);
                }
                for (int x = 1; x <= 7; x++) {
                    helper.setBlock(new BlockPos(x, 1, 1), Blocks.AIR);
                }
            })
            .thenIdle(5)
            .thenExecute(() -> {
                helper.assertValueEqual(dropped(helper, Items.DIAMOND) + inBarrels(helper, Items.DIAMOND), 120, "diamonds");
                helper.assertValueEqual(dropped(helper, Items.COBBLESTONE) + inBarrels(helper, Items.COBBLESTONE), 64,
                    "cobblestone");
            })
            .thenSucceed();
    }

    private static int inBarrels(GameTestHelper helper, Item item) {
        int count = 0;
        for (int x : new int[] {1, 7}) {
            count += LPTestHelper.count(
                LPTestHelper.blockEntity(helper, new BlockPos(x, 1, 2), BarrelBlockEntity.class), item);
        }
        return count;
    }

    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void farEndOfFluidLineNeverStarts(GameTestHelper helper) {
        farEndOfFluidLineGone(helper, false);
    }

    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void farEndOfFluidLineRemovedAfterStart(GameTestHelper helper) {
        farEndOfFluidLineGone(helper, true);
    }

    private static void farEndOfFluidLineGone(GameTestHelper helper, boolean removed) {
        BlockPos supplierPos = new BlockPos(4, 1, 3);
        placeFluidSupplierLine(helper);
        Runnable[] startFarEnd = new Runnable[1];
        var sequence = helper.startSequence()
            .thenWaitUntil(() -> assertTravelling(helper, new BlockPos(3, 1, 1)))
            .thenExecute(() -> startFarEnd[0] = restart(helper, pos -> pos.getX() >= 4))
            .thenIdle(100);
        if (removed) {
            sequence = sequence
                .thenExecute(() -> startFarEnd[0].run())
                .thenIdle(3)
                .thenExecute(() -> {
                    helper.assertFalse(LPTestHelper.pipeAt(helper, supplierPos, CoreRoutedPipe.class).stillNeedReplace(),
                        "The supplier has not started");
                    helper.setBlock(supplierPos, Blocks.AIR);
                });
        }
        sequence
            .thenIdle(1700)
            .thenExecute(() -> {
                if (!removed) {
                    assertNothingDropped(helper);
                }
                for (BlockPos pos : BlockPos.betweenClosed(1, 1, 1, 8, 1, 3)) {
                    if (helper.getLevel().getBlockEntity(helper.absolutePos(pos)) instanceof LogisticsTileGenericPipe) {
                        helper.setBlock(pos.immutable(), Blocks.AIR);
                    }
                }
            })
            .thenIdle(5)
            .thenExecute(() -> {
                int amount = tank(helper, new BlockPos(1, 1, 2)).tank.getFluidAmount()
                    + tank(helper, new BlockPos(4, 1, 4)).tank.getFluidAmount();
                for (ItemStack container : FluidLossTests.droppedContainers(helper)) {
                    amount += FluidLossTests.content(container).getAmount();
                }
                helper.assertValueEqual(amount, 16_000, "mB of water");
            })
            .thenSucceed();
    }

    /**
     * A pipe saved by 0.0.1.4 with a parcel that waits: such a save made the server crash as it started.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void parcelSavedBefore(GameTestHelper helper) {
        placeRequestLine(helper, 0);
        BlockPos middle = new BlockPos(3, 1, 1);
        Runnable[] startFarEnd = new Runnable[1];
        helper.startSequence()
            .thenWaitUntil(() -> assertLineReady(helper, false))
            .thenExecute(() -> {
                CompoundTag data = save(helper).get(middle);
                try {
                    data.put("buffercontents", list(SAVED_PARCEL.formatted(requester(helper).getRouter().getId())));
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                load(helper, middle, data);
                startFarEnd[0] = restart(helper, pos -> pos.getX() >= 4);
            })
            .thenIdle(150)
            .thenExecute(() -> {
                assertNothingDropped(helper);
                startFarEnd[0].run();
            })
            .thenWaitUntil(() -> assertBarrel(helper, new BlockPos(7, 1, 2), Items.COBBLESTONE, 8))
            .thenSucceed();
    }

    private static final String SAVED_PARCEL = "[{count:8,id:\"minecraft:cobblestone\",travelling:{"
        + "Item:{count:8,id:\"minecraft:cobblestone\"},arrived:0b,bufferCounter:3,destinationUUID:\"%s\","
        + "input:1,position:0.29999983f,speed:0.29999998f,transportMode:3}}]";

    /**
     * The line is cut, so that everything waits in the buffers of the pipes. They keep it over a reload,
     * with where it was going, and it gets there once the line is whole again.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fullBufferRestart(GameTestHelper helper) {
        placeRequestLine(helper, 192);
        BlockPos cut = new BlockPos(6, 1, 1);
        BlockPos middle = new BlockPos(3, 1, 1);
        BlockPos targetPos = new BlockPos(7, 1, 2);
        int[] onTheGround = new int[1];
        helper.startSequence()
            .thenWaitUntil(() -> assertLineReady(helper, true))
            .thenExecute(() -> helper.assertTrue(
                LPTestHelper.request(requester(helper), new ItemStack(Items.COBBLESTONE, 160)),
                "The request was refused"))
            .thenWaitUntil(() -> assertTravelling(helper, new BlockPos(5, 1, 1)))
            .thenExecute(() -> helper.setBlock(cut, Blocks.AIR))
            .thenIdle(100)
            .thenExecute(() -> {
                onTheGround[0] = dropped(helper, Items.COBBLESTONE);
                helper.getLevel().getChunkAt(helper.absolutePos(middle)).setUnsaved(false);
            })
            .thenIdle(2)
            .thenExecute(() -> {
                helper.assertTrue(helper.getLevel().getChunkAt(helper.absolutePos(middle)).isUnsaved(),
                    "A chunk with something waiting in its pipes has to be saved");
                reloadArea(helper);
            })
            .thenIdle(50)
            .thenExecute(() -> {
                reloadArea(helper);
                FluidTests.placeBasicPipe(helper, cut);
            })
            .thenWaitUntil(() -> assertBarrel(helper, targetPos, Items.COBBLESTONE, 160 - onTheGround[0]))
            .thenIdle(100)
            .thenExecute(() -> {
                assertBarrel(helper, targetPos, Items.COBBLESTONE, 160 - onTheGround[0]);
                assertBarrel(helper, new BlockPos(1, 1, 2), Items.COBBLESTONE, 32);
            })
            .thenSucceed();
    }

    /**
     * A server saves a chunk while it unloads it. A pipe that updates its neighbours or itself then loads
     * the chunk again, which can keep the server from ever stopping.
     */
    @GameTest(template = LPTestHelper.PLATFORM)
    public static void savingUpdatesNothing(GameTestHelper helper) {
        BlockPos pos = new BlockPos(4, 1, 4);
        FluidTests.placeBasicPipe(helper, pos);
        var placed = LPTestHelper.pipeAt(helper, pos, CoreRoutedPipe.class);
        LPTestHelper.addUpgrade(placed, LPItems.UPGRADE_DISCONNECTION);
        LPTestHelper.addUpgrade(placed, LPItems.UPGRADE_OPAQUE);
        List<BlockPos> updates = new ArrayList<>();
        Consumer<BlockEvent.NeighborNotifyEvent> listener = event -> {
            if (event.getPos().equals(helper.absolutePos(pos))) {
                updates.add(event.getPos());
            }
        };
        helper.startSequence()
            .thenIdle(20)
            .thenExecute(() -> {
                var pipe = LPTestHelper.blockEntity(helper, pos, LogisticsTileGenericPipe.class);
                NeoForge.EVENT_BUS.addListener(BlockEvent.NeighborNotifyEvent.class, listener);
                try {
                    pipe.saveWithFullMetadata(helper.getLevel().registryAccess());
                } finally {
                    NeoForge.EVENT_BUS.unregister(listener);
                }
                helper.assertValueEqual(updates.size(), 0, "block updates while saving");
            })
            .thenSucceed();
    }

    /**
     * The pipes look at what is next to a block that changed, but they do not load a chunk for that.
     */
    @GameTest(template = LPTestHelper.PLATFORM)
    public static void blockUpdateLoadsNoChunk(GameTestHelper helper) {
        // Far from everything, so that nothing else loads it.
        BlockPos pos = helper.absolutePos(BlockPos.ZERO).offset(16 * 100, 0, 16 * 100);
        var level = helper.getLevel();
        helper.assertFalse(level.isLoaded(pos), "The chunk is loaded already");
        NeoForge.EVENT_BUS.post(new BlockEvent.NeighborNotifyEvent(level, pos, Blocks.STONE.defaultBlockState(),
            EnumSet.allOf(Direction.class), false));
        helper.assertFalse(level.isLoaded(pos), "The block update loaded the chunk");
        helper.succeed();
    }

    /**
     * More of one item than a slot can hold, which Minecraft refuses to save.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void largeStackKept(GameTestHelper helper) {
        BlockPos pos = new BlockPos(4, 1, 4);
        var pipe = FluidTests.placeBasicPipe(helper, pos);
        pipe.transport.itemBuffer.add(
            new Triplet<>(ItemIdentifier.get(Items.COBBLESTONE).makeStack(300), new Pair<>(100, 0), null));
        reloadArea(helper);
        var buffer = LPTestHelper.pipeAt(helper, pos, CoreRoutedPipe.class).transport.itemBuffer;
        helper.assertValueEqual(buffer.size(), 1, "stacks waiting");
        helper.assertValueEqual(buffer.get(0).getValue1().getStackSize(), 300, "cobblestone waiting");
        // It has nowhere to go, so it falls out in the end, in stacks that Minecraft can save.
        helper.succeedWhen(() -> {
            helper.assertValueEqual(dropped(helper, Items.COBBLESTONE), 300, "cobblestone on the ground");
            for (ItemEntity entity : helper.getEntities(EntityType.ITEM)) {
                helper.assertTrue(entity.getItem().getCount() <= 64, "A stack too large to be saved");
            }
        });
    }

    /**
     * An order for something that has to be crafted, with the world loaded again at every stage of it.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void craftingOrderRestart(GameTestHelper helper) {
        BlockPos crafterPos = new BlockPos(4, 1, 1);
        BlockPos logsPos = new BlockPos(1, 1, 2);
        BlockPos planksPos = new BlockPos(7, 1, 2);
        helper.setBlock(crafterPos.north(), LPBlocks.CRAFTER.get());
        var table = LPTestHelper.blockEntity(helper, crafterPos.north(), LogisticsCraftingTableBlockEntity.class);
        table.matrix.setItem(0, new ItemStack(Items.OAK_LOG));
        table.cacheRecipe();
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        LPTestHelper.placeBarrel(helper, logsPos, new ItemStack(Items.OAK_LOG, 32));
        var provider = LPTestHelper.placePipe(helper, new BlockPos(1, 1, 1),
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        for (int x : new int[] {2, 3, 5, 6}) {
            FluidTests.placeBasicPipe(helper, new BlockPos(x, 1, 1));
        }
        var crafter = LPTestHelper.placePipe(helper, crafterPos,
            new PipeItemsCraftingLogistics(LPItems.PIPE_CRAFTING.get()));
        crafter.getLogisticsModule().dummyInventory.setItem(0, new ItemStack(Items.OAK_LOG));
        crafter.getLogisticsModule().dummyInventory.setItem(9, new ItemStack(Items.OAK_PLANKS, 4));
        LPTestHelper.placeBarrel(helper, planksPos);
        LPTestHelper.placePipe(helper, new BlockPos(7, 1, 1),
            new PipeItemsRequestLogistics(LPItems.PIPE_REQUEST.get()));
        helper.startSequence()
            .thenWaitUntil(() -> {
                LPTestHelper.assertRouted(requester(helper), crafter);
                LPTestHelper.assertRouted(crafter, provider);
                LPTestHelper.assertPowered(requester(helper));
                LPTestHelper.assertPowered(crafter);
                LPTestHelper.assertPowered(provider);
                LPTestHelper.assertInterestedIn(crafter, Items.OAK_PLANKS);
                LPTestHelper.assertInterestedIn(provider, Items.OAK_LOG);
            })
            .thenExecute(() -> helper.assertTrue(
                LPTestHelper.request(requester(helper), new ItemStack(Items.OAK_PLANKS, 64)),
                "The request was refused"))
            .thenWaitUntil(() -> assertTravelling(helper, new BlockPos(3, 1, 1)))
            .thenExecute(() -> reloadArea(helper))
            .thenWaitUntil(() -> assertTravelling(helper, new BlockPos(5, 1, 1)))
            .thenExecute(() -> reloadArea(helper))
            .thenIdle(12)
            .thenExecute(() -> reloadArea(helper))
            .thenWaitUntil(() -> assertBarrel(helper, planksPos, Items.OAK_PLANKS, 64))
            .thenIdle(200)
            .thenExecute(() -> {
                assertBarrel(helper, planksPos, Items.OAK_PLANKS, 64);
                assertBarrel(helper, logsPos, Items.OAK_LOG, 16);
                helper.assertValueEqual(LPTestHelper.craftingOrders(helper, crafterPos), 0, "orders left");
            })
            .thenSucceed();
    }

    /* Crafting table */

    /**
     * A filled crafting table, while another mod has a recipe that always fails: it keeps everything,
     * and finds its recipe again by itself.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void craftingTableKept(GameTestHelper helper) {
        BlockPos pos = new BlockPos(4, 1, 4);
        helper.setBlock(pos, LPBlocks.CRAFTER_FUZZY.get());
        var table = LPTestHelper.blockEntity(helper, pos, LogisticsCraftingTableBlockEntity.class);
        for (int slot : new int[] {0, 1, 3, 4}) {
            table.matrix.setItem(slot, new ItemStack(Items.OAK_PLANKS));
        }
        table.setItem(0, new ItemStack(Items.OAK_PLANKS, 48));
        table.setItem(5, new ItemStack(Items.DIAMOND, 7));
        table.setItem(6, new ItemStack(Items.OAK_LOG, 32));
        table.inputFuzzy(1).set(0, true);
        table.matrix.setChanged();
        var recipes = helper.getLevel().getServer().getRecipeManager();
        var before = List.copyOf(recipes.getRecipes());
        var withFailing = new ArrayList<RecipeHolder<?>>(before);
        withFailing.add(new RecipeHolder<>(
            ResourceLocation.fromNamespaceAndPath(LPConstants.ID, "always_fails"), new FailingRecipe()));
        // Within one tick, so that no other test meets that recipe.
        recipes.replaceRecipes(withFailing);
        try {
            reloadArea(helper);
            var loaded = LPTestHelper.blockEntity(helper, pos, LogisticsCraftingTableBlockEntity.class);
            assertTableFilled(helper, loaded);
            loaded.cacheRecipe();
            helper.assertTrue(loaded.resultInv.getItem(0).is(Items.CRAFTING_TABLE),
                "The recipe was not found beside the failing one");
        } finally {
            recipes.replaceRecipes(before);
        }
        reloadArea(helper);
        helper.runAfterDelay(3, () -> {
            var loaded = LPTestHelper.blockEntity(helper, pos, LogisticsCraftingTableBlockEntity.class);
            assertTableFilled(helper, loaded);
            helper.assertTrue(loaded.resultInv.getItem(0).is(Items.CRAFTING_TABLE),
                "The recipe was not looked up after loading");
            helper.succeed();
        });
    }

    private static void assertTableFilled(GameTestHelper helper, LogisticsCraftingTableBlockEntity table) {
        LPTestHelper.assertCount(table.inv, Items.OAK_PLANKS, 48, "Table");
        LPTestHelper.assertCount(table.inv, Items.DIAMOND, 7, "Table");
        LPTestHelper.assertCount(table.inv, Items.OAK_LOG, 32, "Table");
        LPTestHelper.assertCount(table.matrix, Items.OAK_PLANKS, 4, "Matrix");
        helper.assertTrue(table.inputFuzzy(1).get(0), "The fuzzy setting is gone");
    }

    private static final class FailingRecipe extends CustomRecipe {

        private FailingRecipe() {
            super(CraftingBookCategory.MISC);
        }

        @Override
        public boolean matches(CraftingInput input, Level level) {
            throw new NullPointerException("a recipe that fails, for the test");
        }

        @Override
        public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
            throw new NullPointerException("a recipe that fails, for the test");
        }

        @Override
        public boolean canCraftInDimensions(int width, int height) {
            return true;
        }

        @Override
        public RecipeSerializer<?> getSerializer() {
            return RecipeSerializer.ARMOR_DYE;
        }
    }

    /* Data that cannot be read */

    /**
     * Parts of a pipe's data make no sense: it loses those, and keeps all the others.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void damagedPipeData(GameTestHelper helper) throws Exception {
        BlockPos pos = new BlockPos(4, 1, 4);
        var pipe = LPTestHelper.placePipe(helper, pos, new PipeItemsSupplierLogistics(LPItems.PIPE_SUPPLIER.get()));
        ((ModuleActiveSupplier) pipe.getLogisticsModule()).inventory.setItem(3, new ItemStack(Items.DIAMOND, 5));
        LPTestHelper.addUpgrade(pipe, LPItems.UPGRADE_SPEED);
        CompoundTag data = save(helper).get(pos);
        String good = "{Item:{count:20,id:\"minecraft:diamond\"},arrived:0b,bufferCounter:0,position:0.0f,"
            + "speed:0.01f,transportMode:0,input:2,output:2}";
        String bad = "{Item:{count:20,id:\"minecraft:dirt\"},destinationUUID:\"nonsense\",transportMode:77}";
        data.put("sendqueue", list("[{from:99b,mode:0b,entityitem:" + good + "},{from:3b,mode:0b,entityitem:" + bad
            + "},{from:3b,mode:0b,entityitem:" + good + "}]"));
        data.put("travelingEntities", list("[" + bad + "," + good + "]"));
        data.put("buffercontents", list("[{count:3,id:\"minecraft:no_such_item\"},{count:3,id:\"minecraft:gold_ingot\"},"
            + "{count:1,id:\"minecraft:dirt\",travelling:" + bad + "}]"));
        data.putBoolean("PipeSign_2", true);
        data.putInt("PipeSign_2_type", 42);
        data.getCompound("upgradeManager").getList("UpgradeInventory_items", Tag.TAG_COMPOUND)
            .add(TagParser.parseTag("{index:4,count:1,id:\"minecraft:no_such_item\"}"));
        load(helper, pos, data);

        var loaded = LPTestHelper.pipeAt(helper, pos, PipeItemsSupplierLogistics.class);
        LPTestHelper.assertCount(((ModuleActiveSupplier) loaded.getLogisticsModule()).inventory, Items.DIAMOND, 5,
            "Supplier settings");
        helper.assertValueEqual(loaded.getUpgradeManager().getSpeedUpgradeCount(), 1, "speed upgrades");
        CompoundTag again = save(helper).get(pos);
        helper.assertValueEqual(again.getList("sendqueue", Tag.TAG_COMPOUND).size(), 1, "stacks to send");
        helper.assertValueEqual(again.getList("travelingEntities", Tag.TAG_COMPOUND).size(), 1, "stacks travelling");
        helper.assertValueEqual(again.getList("buffercontents", Tag.TAG_COMPOUND).size(), 1, "stacks waiting");
        helper.succeed();
    }

    /**
     * A pipe that this version does not have stays, with its data, for one that does.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void unknownPipeKept(GameTestHelper helper) {
        BlockPos pos = new BlockPos(4, 1, 4);
        var pipe = LPTestHelper.placePipe(helper, pos, new PipeItemsSupplierLogistics(LPItems.PIPE_SUPPLIER.get()));
        ((ModuleActiveSupplier) pipe.getLogisticsModule()).inventory.setItem(3, new ItemStack(Items.DIAMOND, 5));
        CompoundTag data = save(helper).get(pos);
        String known = data.getString("pipeIdName");
        data.putString("pipeIdName", LPConstants.ID + ":pipe_of_another_version");
        load(helper, pos, data);
        helper.runAfterDelay(5, () -> {
            helper.assertBlockPresent(LPBlocks.PIPE.get(), pos);
            CompoundTag again = save(helper).get(pos);
            helper.assertValueEqual(again, data, "saved data");
            again.putString("pipeIdName", known);
            load(helper, pos, again);
            var loaded = LPTestHelper.pipeAt(helper, pos, PipeItemsSupplierLogistics.class);
            LPTestHelper.assertCount(((ModuleActiveSupplier) loaded.getLogisticsModule()).inventory, Items.DIAMOND, 5,
                "Supplier");
            helper.succeed();
        });
    }

    /* Worlds saved by 0.0.1.2 and 0.0.1.3, with data those versions wrote */

    private static final String OLD_TARGET = "20e75895-e400-4833-a634-63ba67bd86fe";

    /**
     * 160 cobblestone under way when an old version stopped: 56 still to be taken out by the order, 8
     * waiting to be sent, and 96 in the pipes.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void oldSaveItems(GameTestHelper helper) throws Exception {
        placeRequestLine(helper, 64);
        Map<BlockPos, CompoundTag> data = save(helper);
        CompoundTag provider = data.get(new BlockPos(1, 1, 1));
        provider.merge(TagParser.parseTag("{itemOrders:[{amount:56,item:{count:1,id:\"minecraft:cobblestone\"},"
            + "target:{router:[I;552032405,-469743565,-1506516038,1740474110]},type:\"PROVIDER\"}],"
            + "sendqueue:[{entityitem:{Item:{count:8,id:\"minecraft:cobblestone\"},arrived:0b,bufferCounter:0,"
            + "destinationUUID:\"" + OLD_TARGET + "\",position:0.0f,speed:0.01f,transportMode:3},from:3b,mode:0b}]}"));
        provider.put("travelingEntities", oldTravelling(2, 0.9f, 0.59999996f, 0.29999998f, 0.0f));
        data.get(new BlockPos(2, 1, 1)).put("travelingEntities",
            oldTravelling(5, 0.7999999f, 0.4999999f, 0.19999993f));
        data.get(new BlockPos(3, 1, 1)).put("travelingEntities",
            oldTravelling(5, 0.9999999f, 0.69999987f, 0.3999999f, 0.099999905f));
        data.get(new BlockPos(4, 1, 1)).put("travelingEntities", oldTravelling(5, 0.29999983f));
        data.get(new BlockPos(7, 1, 1)).putString("routerId", OLD_TARGET);
        data.forEach((pos, tag) -> load(helper, pos, tag));
        helper.startSequence()
            .thenWaitUntil(() -> assertBarrel(helper, new BlockPos(7, 1, 2), Items.COBBLESTONE, 160))
            .thenIdle(60)
            .thenExecute(() -> {
                assertBarrel(helper, new BlockPos(7, 1, 2), Items.COBBLESTONE, 160);
                assertBarrel(helper, new BlockPos(1, 1, 2), Items.COBBLESTONE, 8);
            })
            .thenSucceed();
    }

    /**
     * Those versions did not save where something in a buffer was going. It is still there, and nothing
     * of it is lost.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void oldSaveBuffer(GameTestHelper helper) throws Exception {
        placeRequestLine(helper, 0);
        BlockPos middle = new BlockPos(3, 1, 1);
        Map<BlockPos, CompoundTag> data = save(helper);
        String eight = "{count:8,id:\"minecraft:cobblestone\"}";
        data.get(middle).put("buffercontents", list("[" + eight + "," + eight + "," + eight + "," + eight + "]"));
        data.forEach((pos, tag) -> load(helper, pos, tag));
        helper.assertValueEqual(
            LPTestHelper.pipeAt(helper, middle, CoreRoutedPipe.class).transport.itemBuffer.size(), 4,
            "stacks waiting");
        helper.runAfterDelay(600, () -> {
            int found = dropped(helper, Items.COBBLESTONE);
            for (int x = 1; x < 8; x++) {
                var transport = LPTestHelper.pipeAt(helper, new BlockPos(x, 1, 1), CoreRoutedPipe.class).transport;
                for (var item : transport.items) {
                    found += item.getItemIdentifierStack().getStackSize();
                }
                for (var waiting : transport.itemBuffer) {
                    found += waiting.getValue1().getStackSize();
                }
            }
            for (int x : new int[] {1, 7}) {
                found += LPTestHelper.count(
                    LPTestHelper.blockEntity(helper, new BlockPos(x, 1, 2), BarrelBlockEntity.class),
                    Items.COBBLESTONE);
            }
            helper.assertValueEqual(found, 32, "cobblestone still there");
            helper.succeed();
        });
    }

    /**
     * 12 buckets of water under way when an old version stopped.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void oldSaveFluids(GameTestHelper helper) throws Exception {
        BlockPos sourcePos = new BlockPos(1, 1, 2);
        BlockPos targetPos = new BlockPos(7, 1, 2);
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        LPTestHelper.placeTank(helper, sourcePos, Fluids.WATER, 6000);
        FluidTests.placeProvider(helper, new BlockPos(1, 1, 1));
        for (int x = 2; x < 7; x++) {
            FluidTests.placeBasicPipe(helper, new BlockPos(x, 1, 1));
        }
        LPTestHelper.placeTank(helper, targetPos, Fluids.WATER, 0);
        LPTestHelper.placePipe(helper, new BlockPos(7, 1, 1),
            new PipeFluidRequestLogistics(LPItems.PIPE_FLUID_REQUEST.get()));
        Map<BlockPos, CompoundTag> data = save(helper);
        String target = "265d5e18-11f0-45da-90b0-a6f83dc48f58";
        String travelling = "{Item:{components:{\"minecraft:custom_data\":{fluidStack:{amount:5000,"
            + "id:\"minecraft:water\"}}},count:1,id:\"logisticspipes:fluid_container\"},arrived:0b,bufferCounter:0,"
            + "destinationUUID:\"" + target + "\",input:%d,output:5,position:0.29999998f,speed:0.29999998f,"
            + "transportMode:3}";
        data.get(new BlockPos(1, 1, 1)).merge(TagParser.parseTag(
            "{fluidOrders:[{amount:2000,fluid:{amount:1,id:\"minecraft:water\"},"
                + "target:{router:[I;643653144,300959194,-1867471112,1036291928]},type:\"PROVIDER\"}],"
                + "travelingEntities:[" + travelling.formatted(2) + "]}"));
        data.get(new BlockPos(3, 1, 1)).put("travelingEntities", list("[" + travelling.formatted(5) + "]"));
        data.get(new BlockPos(7, 1, 1)).putString("routerId", target);
        data.forEach((pos, tag) -> load(helper, pos, tag));
        helper.startSequence()
            .thenWaitUntil(() ->
                LPTestHelper.assertTank(tank(helper, targetPos), Fluids.WATER, 12_000, "Requester"))
            .thenExecute(() -> LPTestHelper.assertTank(tank(helper, sourcePos), Fluids.WATER, 4000, "Provider"))
            .thenSucceed();
    }

    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void oldSaveCraftingTable(GameTestHelper helper) throws Exception {
        BlockPos pos = new BlockPos(4, 1, 4);
        helper.setBlock(pos, LPBlocks.CRAFTER_FUZZY.get());
        load(helper, pos, TagParser.parseTag("{fuzzyBitSet:[B;16B],id:\"logisticspipes:logistics_crafting_table\","
            + "inv_items:[{count:48,id:\"minecraft:oak_planks\",index:0},{count:7,id:\"minecraft:diamond\",index:5},"
            + "{count:32,id:\"minecraft:oak_log\",index:6}],"
            + "inv_itemsCount:18,matrix_items:[{count:1,id:\"minecraft:oak_planks\",index:0},"
            + "{count:1,id:\"minecraft:oak_planks\",index:1},{count:1,id:\"minecraft:oak_planks\",index:3},"
            + "{count:1,id:\"minecraft:oak_planks\",index:4}],matrix_itemsCount:9,rotation:0}"));
        assertTableFilled(helper, LPTestHelper.blockEntity(helper, pos, LogisticsCraftingTableBlockEntity.class));
        helper.succeed();
    }

    private static ListTag oldTravelling(int input, float... positions) throws Exception {
        ListTag list = new ListTag();
        for (float position : positions) {
            CompoundTag item = TagParser.parseTag("{Item:{count:8,id:\"minecraft:cobblestone\"},arrived:0b,"
                + "bufferCounter:0,destinationUUID:\"" + OLD_TARGET + "\",output:5,speed:0.29999998f,transportMode:3}");
            item.putInt("input", input);
            item.putFloat("position", position);
            list.add(item);
        }
        return list;
    }

    /* Only on a server */

    /**
     * The name of the glasses is asked for on the server too, which has no language files.
     */
    @GameTest(template = LPTestHelper.PLATFORM)
    public static void hudGlassesName(GameTestHelper helper) {
        helper.assertTrue(!new ItemStack(LPItems.HUD_GLASSES.get()).getHoverName().getString().isEmpty(),
            "The glasses have no name");
        helper.succeed();
    }

    /* Helpers */

    /**
     * A power junction, a provider with {@code cobblestone}, five basic pipes and a request pipe.
     */
    private static void placeRequestLine(GameTestHelper helper, int cobblestone) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        var source = LPTestHelper.placeBarrel(helper, new BlockPos(1, 1, 2));
        for (int slot = 0, left = cobblestone; left > 0; slot++, left -= 64) {
            source.setItem(slot, new ItemStack(Items.COBBLESTONE, Math.min(64, left)));
        }
        LPTestHelper.placePipe(helper, new BlockPos(1, 1, 1),
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        for (int x = 2; x < 7; x++) {
            FluidTests.placeBasicPipe(helper, new BlockPos(x, 1, 1));
        }
        LPTestHelper.placeBarrel(helper, new BlockPos(7, 1, 2));
        LPTestHelper.placePipe(helper, new BlockPos(7, 1, 1),
            new PipeItemsRequestLogistics(LPItems.PIPE_REQUEST.get()));
    }

    /**
     * Twelve basic pipes from (2, 1, 1) round the corner to (5, 1, 3).
     */
    private static void placeLongLine(GameTestHelper helper) {
        for (int x = 2; x < 9; x++) {
            FluidTests.placeBasicPipe(helper, new BlockPos(x, 1, 1));
        }
        FluidTests.placeBasicPipe(helper, new BlockPos(8, 1, 2));
        for (int x = 8; x > 4; x--) {
            FluidTests.placeBasicPipe(helper, new BlockPos(x, 1, 3));
        }
    }

    /**
     * A tank with 16 buckets of water, and at the other end of the long line a supplier that keeps 12.
     */
    private static void placeFluidSupplierLine(GameTestHelper helper) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        LPTestHelper.placeTank(helper, new BlockPos(1, 1, 2), Fluids.WATER, 16_000);
        LPTestHelper.placeTank(helper, new BlockPos(4, 1, 4), Fluids.WATER, 0);
        FluidTests.placeProvider(helper, new BlockPos(1, 1, 1));
        placeLongLine(helper);
        var supplier = LPTestHelper.placePipe(helper, new BlockPos(4, 1, 3),
            new PipeFluidSupplierMk2(LPItems.PIPE_FLUID_SUPPLIER_MK2.get()));
        supplier.getDummyInventory().setItem(0, LPTestHelper.fluidItem(Fluids.WATER));
        supplier.changeFluidAmount(12_000, null);
    }

    private static PipeItemsRequestLogistics requester(GameTestHelper helper) {
        return LPTestHelper.pipeAt(helper, new BlockPos(7, 1, 1), PipeItemsRequestLogistics.class);
    }

    private static void assertLineReady(GameTestHelper helper, boolean provides) {
        var provider = LPTestHelper.pipeAt(helper, new BlockPos(1, 1, 1), CoreRoutedPipe.class);
        LPTestHelper.assertRouted(requester(helper), provider);
        LPTestHelper.assertRouted(provider, requester(helper));
        LPTestHelper.assertPowered(requester(helper));
        LPTestHelper.assertPowered(provider);
        if (provides) {
            LPTestHelper.assertInterestedIn(provider, Items.COBBLESTONE);
        }
    }

    static void assertTravelling(GameTestHelper helper, BlockPos pos) {
        if (!LPTestHelper.pipeAt(helper, pos, CoreRoutedPipe.class).transport.items.iterator().hasNext()) {
            throw LPTestHelper.failure("Nothing in the pipe at %s", pos);
        }
    }

    private static void assertBarrel(GameTestHelper helper, BlockPos pos, Item item, int expected) {
        LPTestHelper.assertCount(LPTestHelper.blockEntity(helper, pos, BarrelBlockEntity.class), item, expected,
            "Barrel at " + pos);
    }

    private static LPTestBlocks.TankBlockEntity tank(GameTestHelper helper, BlockPos pos) {
        return LPTestHelper.blockEntity(helper, pos, LPTestBlocks.TankBlockEntity.class);
    }

    private static int dropped(GameTestHelper helper, Item item) {
        AABB area = new AABB(Vec3.atLowerCornerOf(helper.absolutePos(BlockPos.ZERO)),
            Vec3.atLowerCornerOf(helper.absolutePos(new BlockPos(9, 5, 9)))).inflate(1);
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, area).stream()
            .map(ItemEntity::getItem).filter(stack -> stack.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    private static ListTag list(String snbt) throws Exception {
        return (ListTag) TagParser.parseTag("{list:" + snbt + "}").get("list");
    }

    /**
     * What a server that stops now writes to its chunks for the blocks of this test.
     */
    private static Map<BlockPos, CompoundTag> save(GameTestHelper helper) {
        var level = helper.getLevel();
        Map<BlockPos, CompoundTag> relative = new HashMap<>();
        Map<Long, Map<BlockPos, CompoundTag>> chunks = new HashMap<>();
        for (BlockPos pos : BlockPos.betweenClosed(0, 0, 0, 8, 4, 8)) {
            BlockPos absolute = helper.absolutePos(pos);
            if (level.getBlockEntity(absolute) == null) {
                continue;
            }
            var chunk = level.getChunkAt(absolute);
            CompoundTag saved = chunks.computeIfAbsent(chunk.getPos().toLong(), key -> {
                Map<BlockPos, CompoundTag> inChunk = new HashMap<>();
                ListTag tags = ChunkSerializer.write(level, chunk).getList("block_entities", Tag.TAG_COMPOUND);
                for (int i = 0; i < tags.size(); i++) {
                    inChunk.put(BlockEntity.getPosFromTag(tags.getCompound(i)), tags.getCompound(i));
                }
                return inChunk;
            }).get(absolute);
            if (saved == null) {
                throw LPTestHelper.failure("The block entity at %s is missing from the saved chunk", pos);
            }
            relative.put(pos.immutable(), saved.copy());
        }
        return relative;
    }

    private static void load(GameTestHelper helper, BlockPos pos, CompoundTag data) {
        var level = helper.getLevel();
        BlockPos absolute = helper.absolutePos(pos);
        unload(helper, pos);
        var fresh = BlockEntity.loadStatic(absolute, level.getBlockState(absolute), data.copy(),
            level.registryAccess());
        if (fresh == null) {
            throw LPTestHelper.failure("The block entity at %s did not load", pos);
        }
        level.setBlockEntity(fresh);
    }

    private static void unload(GameTestHelper helper, BlockPos pos) {
        BlockEntity old = helper.getLevel().getBlockEntity(helper.absolutePos(pos));
        if (old != null) {
            old.onChunkUnloaded();
            helper.getLevel().removeBlockEntity(helper.absolutePos(pos));
        }
    }

    static void assertNothingDropped(GameTestHelper helper) {
        AABB area = new AABB(Vec3.atLowerCornerOf(helper.absolutePos(BlockPos.ZERO)),
            Vec3.atLowerCornerOf(helper.absolutePos(new BlockPos(9, 5, 9)))).inflate(1);
        helper.assertTrue(helper.getLevel().getEntitiesOfClass(ItemEntity.class, area).isEmpty(),
            "Something dropped out of the pipes");
    }

    /**
     * Saves everything of this test and loads it the way a server does that has just started: no router
     * is known until its pipe ticks. The blocks that are {@code late} are there, but do not tick yet, like
     * those in a chunk at the edge of what is loaded.
     *
     * @return what lets the late ones tick
     */
    static Runnable restart(GameTestHelper helper, Predicate<BlockPos> late) {
        return restart(helper, late, saved -> { });
    }

    /**
     * @param change what to change in the saved blocks before they are loaded
     */
    static Runnable restart(GameTestHelper helper, Predicate<BlockPos> late,
        Consumer<Map<BlockPos, CompoundTag>> change) {
        Map<BlockPos, CompoundTag> saved = save(helper);
        change.accept(saved);
        Map<UUID, UUID> ids = new HashMap<>();
        for (BlockPos pos : saved.keySet()) {
            if (helper.getLevel().getBlockEntity(helper.absolutePos(pos)) instanceof LogisticsTileGenericPipe tile
                && tile.pipe instanceof CoreRoutedPipe pipe) {
                ids.put(pipe.getRouter().getId(), UUID.randomUUID());
            }
        }
        saved.keySet().forEach(pos -> unload(helper, pos));
        // Pipes that ask their neighbours while they go bring those back, so this waits until all are gone.
        var routers = SimpleServiceLocator.routerManager;
        for (UUID id : ids.keySet()) {
            var router = routers.getServerRouter(routers.getIDforUUID(id));
            if (router != null) {
                router.destroy();
            }
        }
        // The ids of this session stay known until the server stops, so the routers get other ones.
        saved.replaceAll((pos, data) -> withOtherIds(data, ids));
        List<BlockEntity> waiting = new ArrayList<>();
        var level = helper.getLevel();
        saved.forEach((pos, data) -> {
            if (!late.test(pos)) {
                load(helper, pos, data);
                return;
            }
            BlockPos absolute = helper.absolutePos(pos);
            var fresh = BlockEntity.loadStatic(absolute, level.getBlockState(absolute), data, level.registryAccess());
            if (fresh == null) {
                throw LPTestHelper.failure("The block entity at %s did not load", pos);
            }
            level.getChunkAt(absolute).setBlockEntity(fresh);
            waiting.add(fresh);
        });
        return () -> waiting.forEach(level::setBlockEntity);
    }

    /**
     * How many parcels {@link #putEverywhere} puts into the line.
     */
    static final int PLACES = 8;

    /**
     * Puts a parcel for the pipe at {@code to} into every place of a saved line where one can be: waiting
     * to be sent at {@code from}, travelling and waiting in the pipe at {@code middle}, and in the pipe it
     * goes to: just come in, about to reach the store towards {@code side}, and waiting.
     */
    static void putEverywhere(GameTestHelper helper, Map<BlockPos, CompoundTag> saved, ItemStack parcel, BlockPos from,
        BlockPos middle, BlockPos to, Direction side) {
        UUID goal = LPTestHelper.pipeAt(helper, to, CoreRoutedPipe.class).getRouter().getId();
        var level = helper.getLevel();
        Direction in = Direction.WEST;
        var sent = new CompoundTag();
        sent.put("entityitem", parcel(level, parcel, goal, false, in, null, 0));
        sent.putByte("from", (byte) Direction.UP.ordinal());
        sent.putByte("mode", (byte) 0);
        add(saved.get(from), "sendqueue", sent);
        Direction on = exit(helper, middle, to);
        add(saved.get(middle), "travelingEntities", parcel(level, parcel, goal, false, in, on, 0.1F));
        add(saved.get(middle), "travelingEntities", parcel(level, parcel, goal, false, in, on, 0.99F));
        add(saved.get(to), "travelingEntities", parcel(level, parcel, goal, true, in, side, 0.1F));
        // These two reach the store with the first move they make.
        add(saved.get(to), "travelingEntities", parcel(level, parcel, goal, true, in, side, 0.99F));
        add(saved.get(to), "travelingEntities", parcel(level, parcel, goal, true, in, side, 0.95F));
        for (BlockPos pos : List.of(middle, to)) {
            var waiting = (CompoundTag) parcel.save(level.registryAccess());
            waiting.put("travelling", parcel(level, parcel, goal, false, in, null, 0));
            add(saved.get(pos), "buffercontents", waiting);
        }
    }

    /**
     * Makes a supplier look at its store at once. By itself it may do so when everything has arrived already, and
     * would not notice then that it had miscounted what was on its way.
     */
    static void lookNow(GameTestHelper helper, BlockPos pos) {
        var pipe = LPTestHelper.pipeAt(helper, pos, CoreRoutedPipe.class);
        if (!(pipe.getLogisticsModule() instanceof ModuleActiveSupplier module)) {
            pipe.throttledUpdateEntity();
            return;
        }
        try {
            Field offset = CoreRoutedPipe.class.getDeclaredField("delayOffset");
            offset.setAccessible(true);
            int before = offset.getInt(pipe);
            offset.setInt(pipe, 100 - (int) (helper.getLevel().getGameTime() % 100));
            module.tick();
            offset.setInt(pipe, before);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Direction exit(GameTestHelper helper, BlockPos from, BlockPos to) {
        var target = LPTestHelper.pipeAt(helper, to, CoreRoutedPipe.class).getRouter();
        var exit = LPTestHelper.pipeAt(helper, from, CoreRoutedPipe.class).getRouter()
            .getExitFor(target.getSimpleID(), true, ItemIdentifier.get(new ItemStack(Items.COBBLESTONE)));
        if (exit == null) {
            throw LPTestHelper.failure("No route from %s to %s", from, to);
        }
        return exit.exitOrientation;
    }

    private static void add(CompoundTag data, String key, CompoundTag entry) {
        ListTag list = data.getList(key, Tag.TAG_COMPOUND);
        list.add(entry);
        data.put(key, list);
    }

    private static CompoundTag parcel(Level level, ItemStack stack, UUID goal, boolean arrived, Direction input,
        Direction output, float position) {
        var info = new ItemRoutingInformation();
        info.destinationUUID = goal;
        info.arrived = arrived;
        info.transportMode = IRoutedItem.TransportMode.Active;
        info.setItem(ItemIdentifierStack.getFromStack(stack));
        var item = new LPTravelingItem.LPTravelingItemServer(info);
        item.input = input;
        item.output = output;
        item.setPosition(position);
        item.setSpeed(0.1F);
        var data = new CompoundTag();
        item.writeToNBT(data, level.registryAccess());
        return data;
    }

    /**
     * The server stops with a parcel in every place where one can be. The supplier knows of all of them when
     * it looks at its barrel, and gets exactly what it wants.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void parcelsEverywhereItems(GameTestHelper helper) {
        BlockPos sourcePos = new BlockPos(1, 1, 2);
        BlockPos targetPos = new BlockPos(4, 1, 4);
        var source = placeEnds(helper, new PipeItemsSupplierLogistics(LPItems.PIPE_SUPPLIER.get()));
        source.setItem(0, new ItemStack(Items.COBBLESTONE, 64));
        source.setItem(1, new ItemStack(Items.COBBLESTONE, 64));
        LPTestHelper.placeBarrel(helper, targetPos);
        helper.startSequence()
            .thenWaitUntil(() -> exit(helper, new BlockPos(6, 1, 3), SUPPLIER))
            .thenExecute(() -> {
                var supplier = LPTestHelper.pipeAt(helper, SUPPLIER, CoreRoutedPipe.class);
                ((ModuleActiveSupplier) supplier.getLogisticsModule()).inventory
                    .setItem(0, new ItemStack(Items.COBBLESTONE, 96));
                restart(helper, pos -> false, saved -> putEverywhere(helper, saved, new ItemStack(Items.COBBLESTONE, 8),
                    new BlockPos(1, 1, 1), new BlockPos(6, 1, 3), SUPPLIER, Direction.SOUTH));
            })
            .thenIdle(12)
            .thenExecuteFor(25, () -> lookNow(helper, SUPPLIER))
            .thenWaitUntil(() -> assertBarrel(helper, targetPos, Items.COBBLESTONE, 96))
            .thenIdle(500)
            .thenExecute(() -> {
                assertBarrel(helper, targetPos, Items.COBBLESTONE, 96);
                assertBarrel(helper, sourcePos, Items.COBBLESTONE, 128 - (96 - PLACES * 8));
                assertNothingDropped(helper);
            })
            .thenSucceed();
    }

    /**
     * The same for the pipe that fills a tank from buckets.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void parcelsEverywhereBuckets(GameTestHelper helper) {
        BlockPos sourcePos = new BlockPos(1, 1, 2);
        BlockPos targetPos = new BlockPos(4, 1, 4);
        var source = placeEnds(helper, new PipeItemsFluidSupplier(LPItems.PIPE_FLUID_SUPPLIER.get()));
        for (int i = 0; i < 12; i++) {
            source.setItem(i, new ItemStack(Items.WATER_BUCKET));
        }
        LPTestHelper.placeTank(helper, targetPos, Fluids.WATER, 0);
        helper.startSequence()
            .thenWaitUntil(() -> exit(helper, new BlockPos(6, 1, 3), SUPPLIER))
            .thenExecute(() -> {
                LPTestHelper.pipeAt(helper, SUPPLIER, PipeItemsFluidSupplier.class).getDummyInventory()
                    .setItem(0, new ItemStack(Items.WATER_BUCKET, 12));
                restart(helper, pos -> false, saved -> putEverywhere(helper, saved, new ItemStack(Items.WATER_BUCKET),
                    new BlockPos(1, 1, 1), new BlockPos(6, 1, 3), SUPPLIER, Direction.SOUTH));
            })
            .thenIdle(12)
            .thenExecuteFor(25, () -> lookNow(helper, SUPPLIER))
            .thenWaitUntil(() -> LPTestHelper.assertTank(tank(helper, targetPos), Fluids.WATER, 12_000, "Supplier"))
            .thenIdle(500)
            .thenExecute(() -> {
                LPTestHelper.assertTank(tank(helper, targetPos), Fluids.WATER, 12_000, "Supplier");
                assertBarrel(helper, sourcePos, Items.WATER_BUCKET, PLACES);
            })
            .thenSucceed();
    }

    /**
     * The same for a fluid.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void parcelsEverywhereFluid(GameTestHelper helper) {
        BlockPos sourcePos = new BlockPos(1, 1, 2);
        BlockPos targetPos = new BlockPos(4, 1, 4);
        placeFluidSupplierLine(helper);
        var supplier = LPTestHelper.pipeAt(helper, SUPPLIER, PipeFluidSupplierMk2.class);
        supplier.changeFluidAmount(-12_000, null);
        helper.startSequence()
            .thenWaitUntil(() -> exit(helper, new BlockPos(6, 1, 3), SUPPLIER))
            .thenExecute(() -> {
                supplier.changeFluidAmount(12_000, null);
                restart(helper, pos -> false, saved -> putEverywhere(helper, saved, water(1000),
                    new BlockPos(1, 1, 1), new BlockPos(6, 1, 3), SUPPLIER, Direction.SOUTH));
            })
            .thenIdle(12)
            .thenExecuteFor(25, () -> lookNow(helper, SUPPLIER))
            .thenWaitUntil(() -> LPTestHelper.assertTank(tank(helper, targetPos), Fluids.WATER, 12_000, "Supplier"))
            .thenIdle(500)
            .thenExecute(() -> {
                LPTestHelper.assertTank(tank(helper, targetPos), Fluids.WATER, 12_000, "Supplier");
                LPTestHelper.assertTank(tank(helper, sourcePos), Fluids.WATER, 16_000 - (12_000 - PLACES * 1000),
                    "Provider");
                assertNothingHeld(helper, SUPPLIER, FluidIdentifier.get(Fluids.WATER));
            })
            .thenSucceed();
    }

    /**
     * A supplier saved by 0.0.1.8 or earlier with a parcel it had given up: it goes into the tank, and counts as
     * stock, so that only the rest is ordered.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void heldFluidIsUsed(GameTestHelper helper) {
        BlockPos sourcePos = new BlockPos(1, 1, 2);
        BlockPos targetPos = new BlockPos(4, 1, 4);
        placeFluidSupplierLine(helper);
        tank(helper, sourcePos).tank.getFluid().setAmount(2000);
        LPTestHelper.placeTank(helper, targetPos, Fluids.WATER, 9000);
        helper.startSequence()
            .thenIdle(5)
            .thenExecute(() -> restart(helper, pos -> false,
                saved -> addHeld(helper, saved.get(SUPPLIER), water(2000))))
            .thenIdle(60)
            .thenExecute(() -> {
                LPTestHelper.assertTank(tank(helper, targetPos), Fluids.WATER, 11_000, "Supplier");
                assertNothingHeld(helper, SUPPLIER, FluidIdentifier.get(Fluids.WATER));
            })
            .thenWaitUntil(() -> LPTestHelper.assertTank(tank(helper, targetPos), Fluids.WATER, 12_000, "Supplier"))
            .thenIdle(300)
            .thenExecute(() -> {
                LPTestHelper.assertTank(tank(helper, targetPos), Fluids.WATER, 12_000, "Supplier");
                LPTestHelper.assertTank(tank(helper, sourcePos), Fluids.WATER, 1000, "Provider");
            })
            .thenSucceed();
    }

    /**
     * There is room for a part only: the rest waits, counts as stock, and goes in as the tank empties. Lava
     * held by the same pipe, which does not want any, stays out of the tank and holds nothing up.
     */
    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = SUPPLIER_TIMEOUT)
    public static void heldFluidInParts(GameTestHelper helper) {
        BlockPos sourcePos = new BlockPos(1, 1, 2);
        BlockPos targetPos = new BlockPos(4, 1, 4);
        FluidIdentifier water = FluidIdentifier.get(Fluids.WATER);
        placeFluidSupplierLine(helper);
        LPTestHelper.placeTank(helper, targetPos, Fluids.WATER, 11_500);
        helper.startSequence()
            .thenIdle(5)
            .thenExecute(() -> restart(helper, pos -> false, saved -> {
                addHeld(helper, saved.get(SUPPLIER), water(2000));
                addHeld(helper, saved.get(SUPPLIER), container(Fluids.LAVA, 3000));
            }))
            .thenIdle(60)
            .thenExecute(() -> {
                LPTestHelper.assertTank(tank(helper, targetPos), Fluids.WATER, 12_000, "Supplier");
                helper.assertValueEqual(held(helper, SUPPLIER, water), 1500, "mB of water held");
                tank(helper, targetPos).tank.drain(1500, IFluidHandler.FluidAction.EXECUTE);
            })
            // Long enough for the supplier to have looked at its tank.
            .thenIdle(900)
            .thenExecute(() -> {
                LPTestHelper.assertTank(tank(helper, targetPos), Fluids.WATER, 12_000, "Supplier");
                LPTestHelper.assertTank(tank(helper, sourcePos), Fluids.WATER, 16_000, "Provider");
                assertNothingHeld(helper, SUPPLIER, water);
                helper.assertValueEqual(held(helper, SUPPLIER, FluidIdentifier.get(Fluids.LAVA)), 3000, "mB of lava held");
                tank(helper, targetPos).tank.drain(5000, IFluidHandler.FluidAction.EXECUTE);
            })
            .thenWaitUntil(() -> LPTestHelper.assertTank(tank(helper, targetPos), Fluids.WATER, 12_000, "Supplier"))
            .thenSucceed();
    }

    private static final BlockPos SUPPLIER = new BlockPos(4, 1, 3);

    /**
     * A barrel with a provider and the long line of pipes to {@code supplier}.
     */
    private static BarrelBlockEntity placeEnds(GameTestHelper helper, CoreRoutedPipe supplier) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        var source = LPTestHelper.placeBarrel(helper, new BlockPos(1, 1, 2));
        LPTestHelper.placePipe(helper, new BlockPos(1, 1, 1), new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        placeLongLine(helper);
        LPTestHelper.placePipe(helper, SUPPLIER, supplier);
        return source;
    }

    static int held(GameTestHelper helper, BlockPos pos, FluidIdentifier fluid) {
        var transport = LPTestHelper.pipeAt(helper, pos, CoreRoutedPipe.class).transport;
        return transport.getStrandedAmount(fluid) + transport.getWaitingAmount(fluid);
    }

    static void assertNothingHeld(GameTestHelper helper, BlockPos pos, FluidIdentifier fluid) {
        helper.assertValueEqual(held(helper, pos, fluid), 0, "mB held by the pipe");
    }

    static void addHeld(GameTestHelper helper, CompoundTag data, ItemStack container) {
        add(data, "strandedFluids", (CompoundTag) container.save(helper.getLevel().registryAccess()));
    }

    private static ItemStack water(int amount) {
        return container(Fluids.WATER, amount);
    }

    private static ItemStack container(Fluid fluid, int amount) {
        return SimpleServiceLocator.logisticsFluidManager.getFluidContainer(
            FluidIdentifier.get(fluid).makeFluidIdentifierStack(amount), LPRegistries.access()).makeNormalStack();
    }

    private static CompoundTag withOtherIds(CompoundTag data, Map<UUID, UUID> ids) {
        String text = data.toString();
        for (var id : ids.entrySet()) {
            text = text.replace(id.getKey().toString(), id.getValue().toString())
                .replace(NbtUtils.createUUID(id.getKey()).toString(), NbtUtils.createUUID(id.getValue()).toString());
        }
        try {
            return TagParser.parseTag(text);
        } catch (CommandSyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Saves everything of this test, takes it away, and loads it again.
     */
    static void reloadArea(GameTestHelper helper) {
        Map<BlockPos, CompoundTag> saved = save(helper);
        saved.keySet().forEach(pos -> unload(helper, pos));
        saved.forEach((pos, data) -> load(helper, pos, data));
    }
}
