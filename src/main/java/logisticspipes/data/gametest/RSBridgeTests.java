package logisticspipes.data.gametest;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluids;

import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import com.refinedmods.refinedstorage.api.network.Network;
import com.refinedmods.refinedstorage.api.network.autocrafting.AutocraftingNetworkComponent;
import com.refinedmods.refinedstorage.api.network.impl.node.patternprovider.PatternProviderNetworkNode;
import com.refinedmods.refinedstorage.api.network.node.container.NetworkNodeContainer;
import com.refinedmods.refinedstorage.api.network.storage.StorageNetworkComponent;
import com.refinedmods.refinedstorage.common.api.RefinedStorageApi;
import com.refinedmods.refinedstorage.common.autocrafting.CraftingPatternState;
import com.refinedmods.refinedstorage.common.autocrafting.autocrafter.AutocrafterBlockEntity;
import com.refinedmods.refinedstorage.common.autocrafting.patterngrid.PatternGridBlockEntity;
import com.refinedmods.refinedstorage.common.autocrafting.patterngrid.PatternType;
import com.refinedmods.refinedstorage.common.content.DataComponents;
import com.refinedmods.refinedstorage.common.support.resource.FluidResource;
import com.refinedmods.refinedstorage.common.support.resource.ItemResource;

import logisticspipes.LPConstants;
import logisticspipes.integrations.refinedstorage.RSInterfaceInventoryHandler;
import logisticspipes.integrations.refinedstorage.RSNetworks;
import logisticspipes.inventory.IExternalCrafter;
import logisticspipes.pipes.PipeFluidProvider;
import logisticspipes.pipes.PipeFluidRequestLogistics;
import logisticspipes.pipes.PipeItemsBasicLogistics;
import logisticspipes.pipes.PipeItemsProviderLogistics;
import logisticspipes.pipes.PipeItemsRequestLogistics;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.request.RequestTree;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.item.ItemIdentifier;
import logisticspipes.world.item.LPItems;
import network.rs485.logisticspipes.inventory.ProviderMode;

/**
 * Logistics Pipes reading a Refined Storage network and ordering from its autocrafting.
 *
 * <p>This class touches Refined Storage, so like {@link AE2BridgeTests} it carries no
 * {@code @GameTestHolder}: {@link LPGameTests} registers it only when Refined Storage is loaded. The
 * same scenarios as the 26.1 line's {@code RSBridgeTests}.</p>
 */
@PrefixGameTestTemplate(false)
public final class RSBridgeTests {

    private static final int TIMEOUT = 1200;

    /** The Interface of the network {@link #placePlanksNetwork} builds. */
    private static final BlockPos RS_INTERFACE = new BlockPos(2, 1, 2);
    /** The provider pipe facing it. */
    private static final BlockPos PROVIDER = new BlockPos(2, 1, 1);

    private RSBridgeTests() {
    }

    /**
     * Two provider pipes on two Interfaces of one Refined Storage network count its stock once.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void countedOnce(GameTestHelper helper) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        LPTestHelper.placePipe(helper, new BlockPos(1, 1, 1), new PipeItemsBasicLogistics(LPItems.PIPE_BASIC.get()));
        LPTestHelper.placePipe(helper, new BlockPos(2, 1, 1),
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        var requester = LPTestHelper.placePipe(helper, new BlockPos(3, 1, 1),
            new PipeItemsRequestLogistics(LPItems.PIPE_REQUEST.get()));
        LPTestHelper.placePipe(helper, new BlockPos(4, 1, 1),
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        BlockPos rsInterface = new BlockPos(2, 1, 2);
        helper.setBlock(rsInterface, block("interface"));
        helper.setBlock(new BlockPos(4, 1, 2), block("interface"));
        // Interfaces -> cables -> controller. The storage is an external storage on top of the
        // controller, facing (north, its default) a barrel of dirt: a disk only gets its storage once
        // it has been through a player's hands.
        helper.setBlock(new BlockPos(2, 1, 3), block("cable"));
        helper.setBlock(new BlockPos(3, 1, 3), block("creative_controller"));
        helper.setBlock(new BlockPos(4, 1, 3), block("cable"));
        helper.setBlock(new BlockPos(3, 2, 3), block("external_storage"));
        LPTestHelper.placeBarrel(helper, new BlockPos(3, 2, 2), new ItemStack(Items.DIRT, 64));

        helper.startSequence()
            .thenWaitUntil(() -> {
                long dirt = storage(helper, rsInterface).get(ItemResource.ofItemStack(new ItemStack(Items.DIRT)));
                helper.assertTrue(dirt == 64, "The RS network sees " + dirt + " dirt");
            })
            .thenWaitUntil(() -> {
                int dirt = SimpleServiceLocator.logisticsManager
                    .getAvailableItems(requester.getRouter().getIRoutersByCost())
                    .getOrDefault(ItemIdentifier.get(Items.DIRT), 0);
                helper.assertValueEqual(dirt, 64, "dirt the network can request");
            })
            .thenIdle(40)
            .thenExecute(() -> {
                int dirt = SimpleServiceLocator.logisticsManager
                    .getAvailableItems(requester.getRouter().getIRoutersByCost())
                    .getOrDefault(ItemIdentifier.get(Items.DIRT), 0);
                helper.assertValueEqual(dirt, 64, "dirt the network can request");
            })
            .thenSucceed();
    }

    /**
     * Two fluid provider pipes on two Interfaces of one Refined Storage network offer its water once and
     * promise no more than there is.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void fluidCountedOnce(GameTestHelper helper) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        LPTestHelper.placePipe(helper, new BlockPos(1, 1, 1), new PipeItemsBasicLogistics(LPItems.PIPE_BASIC.get()));
        var first = LPTestHelper.placePipe(helper, new BlockPos(2, 1, 1),
            new PipeFluidProvider(LPItems.PIPE_FLUID_PROVIDER.get()));
        var target = LPTestHelper.placeTank(helper, new BlockPos(3, 1, 0), Fluids.EMPTY, 0);
        var requester = LPTestHelper.placePipe(helper, new BlockPos(3, 1, 1),
            new PipeFluidRequestLogistics(LPItems.PIPE_FLUID_REQUEST.get()));
        var second = LPTestHelper.placePipe(helper, new BlockPos(4, 1, 1),
            new PipeFluidProvider(LPItems.PIPE_FLUID_PROVIDER.get()));
        BlockPos rsInterface = new BlockPos(2, 1, 2);
        helper.setBlock(rsInterface, block("interface"));
        helper.setBlock(new BlockPos(4, 1, 2), block("interface"));
        helper.setBlock(new BlockPos(2, 1, 3), block("cable"));
        helper.setBlock(new BlockPos(3, 1, 3), block("creative_controller"));
        helper.setBlock(new BlockPos(4, 1, 3), block("cable"));
        helper.setBlock(new BlockPos(3, 2, 3), block("external_storage"));
        LPTestHelper.placeTank(helper, new BlockPos(3, 2, 2), Fluids.WATER, 4000);
        FluidIdentifier water = FluidIdentifier.get(Fluids.WATER);

        helper.startSequence()
            .thenWaitUntil(() -> {
                long stored = storage(helper, rsInterface).get(new FluidResource(Fluids.WATER));
                helper.assertTrue(stored == 4000, "The RS network sees " + stored + " mB of water");
                LPTestHelper.assertRouted(requester, first);
                LPTestHelper.assertRouted(requester, second);
                LPTestHelper.assertPowered(requester);
                LPTestHelper.assertPowered(first);
                LPTestHelper.assertPowered(second);
            })
            .thenIdle(40)
            .thenExecute(() -> {
                helper.assertValueEqual(LPTestHelper.availableFluid(requester, Fluids.WATER), 4000, "mB offered");
                helper.assertValueEqual(RequestTree.requestFluidPartial(water, 10_000, requester, null), 4000,
                    "mB promised");
            })
            .thenWaitUntil(() -> LPTestHelper.assertTank(target, Fluids.WATER, 4000, "Requester"))
            .thenSucceed();
    }

    /**
     * A request for planks the Refined Storage network has none of, but a pattern and the logs for, is
     * crafted there and delivered.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void craftsForLp(GameTestHelper helper) {
        PlanksNetwork network = placePlanksNetwork(helper, 4);

        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper, network, 4))
            .thenExecute(() -> helper.assertTrue(
                LPTestHelper.request(network.requester(), new ItemStack(Items.OAK_PLANKS, 8)),
                "The request for 8 planks should have been accepted"))
            .thenWaitUntil(() -> LPTestHelper.assertCount(network.target(), Items.OAK_PLANKS, 8, "Requester"))
            .thenExecute(() -> {
                LPTestHelper.assertCount(network.stock(), Items.OAK_LOG, 2, "RS storage");
                LPTestHelper.assertCount(network.stock(), Items.OAK_PLANKS, 0, "RS storage");
            })
            .thenSucceed();
    }

    /**
     * Two orders for the same item, the second placed while the network is still crafting the first:
     * it crafts for both, and both are delivered.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void twoOrdersAtOnce(GameTestHelper helper) {
        PlanksNetwork network = placePlanksNetwork(helper, 4);

        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper, network, 4))
            .thenExecute(() -> {
                helper.assertTrue(LPTestHelper.request(network.requester(), new ItemStack(Items.OAK_PLANKS, 8)),
                    "The first request for 8 planks should have been accepted");
                helper.assertFalse(autocrafting(helper).getStatuses().isEmpty(),
                    "The RS network should be crafting the first order");
                helper.assertTrue(LPTestHelper.request(network.requester(), new ItemStack(Items.OAK_PLANKS, 8)),
                    "The second request for 8 planks should have been accepted");
            })
            .thenWaitUntil(() -> LPTestHelper.assertCount(network.target(), Items.OAK_PLANKS, 16, "Requester"))
            .thenExecute(() -> LPTestHelper.assertCount(network.stock(), Items.OAK_LOG, 0, "RS storage"))
            .thenSucceed();
    }

    /**
     * An order for more than there are ingredients for is refused, and nothing is started for it: an
     * order taken on in part would wait forever for the rest.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void refusesShortOrder(GameTestHelper helper) {
        PlanksNetwork network = placePlanksNetwork(helper, 2);

        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper, network, 2))
            .thenExecute(() -> {
                var handler = new RSInterfaceInventoryHandler().getUtilForTile(
                    LPTestHelper.blockEntity(helper, RS_INTERFACE, BlockEntity.class), null, ProviderMode.DEFAULT);
                IExternalCrafter crafter = handler == null ? null : handler.getExternalCrafter();
                if (crafter == null) {
                    throw LPTestHelper.failure("No RS autocrafting behind the interface at %s", RS_INTERFACE);
                }
                var job = crafter.startCrafting(ItemIdentifier.get(Items.OAK_PLANKS), 12);
                helper.assertValueEqual(job.poll(), IExternalCrafter.State.FAILED,
                    "the order for 12 planks from 2 logs");
                helper.assertTrue(autocrafting(helper).getStatuses().isEmpty(),
                    "The RS network should not have started crafting");
            })
            .thenSucceed();
    }

    /**
     * A task cancelled in Refined Storage takes the order down with it: nobody will make the planks, so
     * the order must not wait for them.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void cancelledTask(GameTestHelper helper) {
        PlanksNetwork network = placePlanksNetwork(helper, 4);

        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper, network, 4))
            .thenExecute(() -> {
                helper.assertTrue(LPTestHelper.request(network.requester(), new ItemStack(Items.OAK_PLANKS, 8)),
                    "The request for 8 planks should have been accepted");
                assertCraftingOrders(helper, 1);
                autocrafting(helper).cancelAll();
            })
            .thenWaitUntil(() -> assertCraftingOrders(helper, 0))
            .thenExecute(() -> {
                LPTestHelper.assertCount(network.stock(), Items.OAK_LOG, 4, "RS storage");
                LPTestHelper.assertCount(network.target(), Items.OAK_PLANKS, 0, "Requester");
            })
            .thenSucceed();
    }

    /**
     * The same for an order read back from the saved world, whose task was cancelled before the
     * provider took the order up again.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = TIMEOUT)
    public static void cancelledAfterReload(GameTestHelper helper) {
        PlanksNetwork network = placePlanksNetwork(helper, 4);

        helper.startSequence()
            .thenWaitUntil(() -> assertReady(helper, network, 4))
            .thenExecute(() -> {
                helper.assertTrue(LPTestHelper.request(network.requester(), new ItemStack(Items.OAK_PLANKS, 8)),
                    "The request for 8 planks should have been accepted");
                LPTestHelper.reload(helper, PROVIDER);
                autocrafting(helper).cancelAll();
            })
            .thenWaitUntil(() -> assertCraftingOrders(helper, 1))
            .thenWaitUntil(() -> assertCraftingOrders(helper, 0))
            .thenExecute(() -> LPTestHelper.assertCount(network.target(), Items.OAK_PLANKS, 0, "Requester"))
            .thenSucceed();
    }

    /* Refined Storage helpers */

    /**
     * Fails unless the provider pipe has {@code expected} orders waiting on the network's autocrafting.
     */
    private static void assertCraftingOrders(GameTestHelper helper, int expected) {
        helper.assertValueEqual(LPTestHelper.craftingOrders(helper, PROVIDER), expected,
            "crafting orders of the provider");
    }

    /**
     * A request pipe with {@code target} next to it, and a provider pipe on a Refined Storage network
     * that keeps its items in {@code stock}.
     */
    private record PlanksNetwork(PipeItemsProviderLogistics provider, PipeItemsRequestLogistics requester,
        BarrelBlockEntity target, BarrelBlockEntity stock) {
    }

    /**
     * A Refined Storage network that holds {@code logs} oak logs and can craft them into planks, and a
     * Logistics Pipes network taking from it.
     */
    private static PlanksNetwork placePlanksNetwork(GameTestHelper helper, int logs) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        LPTestHelper.placePipe(helper, new BlockPos(1, 1, 1), new PipeItemsBasicLogistics(LPItems.PIPE_BASIC.get()));
        var provider = LPTestHelper.placePipe(helper, new BlockPos(2, 1, 1),
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        var requester = LPTestHelper.placePipe(helper, new BlockPos(3, 1, 1),
            new PipeItemsRequestLogistics(LPItems.PIPE_REQUEST.get()));
        var target = LPTestHelper.placeBarrel(helper, new BlockPos(3, 1, 0));
        // Interface -> cable -> controller, as in countedOnce, with an Autocrafter on its other side.
        helper.setBlock(RS_INTERFACE, block("interface"));
        helper.setBlock(new BlockPos(2, 1, 3), block("cable"));
        helper.setBlock(new BlockPos(3, 1, 3), block("creative_controller"));
        helper.setBlock(new BlockPos(3, 2, 3), block("external_storage"));
        var stock = LPTestHelper.placeBarrel(helper, new BlockPos(3, 2, 2), new ItemStack(Items.OAK_LOG, logs));
        BlockPos autocrafter = new BlockPos(4, 1, 3);
        helper.setBlock(autocrafter, block("autocrafter"));
        insertPattern(helper, autocrafter, craftingPattern(new ItemStack(Items.OAK_LOG)));
        return new PlanksNetwork(provider, requester, target, stock);
    }

    /**
     * A pattern for what {@code ingredient} alone crafts into, as a Pattern Grid would write it.
     */
    private static ItemStack craftingPattern(ItemStack ingredient) {
        ItemStack pattern = PatternGridBlockEntity.createPatternStack(PatternType.CRAFTING);
        pattern.set(DataComponents.INSTANCE.getCraftingPatternState(),
            new CraftingPatternState(false, CraftingInput.ofPositioned(1, 1, List.of(ingredient))));
        return pattern;
    }

    /**
     * Gives the Autocrafter at {@code pos} a pattern through its network node: this version of Refined
     * Storage keeps the block's pattern slots to itself.
     */
    private static void insertPattern(GameTestHelper helper, BlockPos pos, ItemStack stack) {
        var pattern = RefinedStorageApi.INSTANCE.getPattern(stack, helper.getLevel())
            .orElseThrow(() -> LPTestHelper.failure("RS does not take %s for a pattern", stack));
        for (NetworkNodeContainer container : LPTestHelper.blockEntity(helper, pos, AutocrafterBlockEntity.class)
            .getContainerProvider().getContainers()) {
            if (container.getNode() instanceof PatternProviderNetworkNode node) {
                node.setPattern(0, pattern);
                return;
            }
        }
        throw LPTestHelper.failure("The Autocrafter at %s has no pattern node", pos);
    }

    /**
     * Fails until the Refined Storage network sees its logs and its pattern, and the Logistics Pipes
     * network can order planks from it.
     */
    private static void assertReady(GameTestHelper helper, PlanksNetwork network, int logs) {
        long stored = storage(helper, RS_INTERFACE).get(ItemResource.ofItemStack(new ItemStack(Items.OAK_LOG)));
        helper.assertTrue(stored == logs, "The RS network sees " + stored + " logs");
        helper.assertTrue(autocrafting(helper).getOutputs()
                .contains(ItemResource.ofItemStack(new ItemStack(Items.OAK_PLANKS))),
            "The RS network has no pattern for planks yet");
        LPTestHelper.assertRouted(network.requester(), network.provider());
        LPTestHelper.assertPowered(network.requester());
        LPTestHelper.assertPowered(network.provider());
        LPTestHelper.assertInterestedIn(network.provider(), Items.OAK_PLANKS);
    }

    private static AutocraftingNetworkComponent autocrafting(GameTestHelper helper) {
        Network network = RSNetworks.findNetwork(LPTestHelper.blockEntity(helper, RS_INTERFACE, BlockEntity.class), null);
        if (network == null) {
            throw LPTestHelper.failure("No RS network behind the interface at %s", RS_INTERFACE);
        }
        return network.getComponent(AutocraftingNetworkComponent.class);
    }

    private static StorageNetworkComponent storage(GameTestHelper helper, BlockPos rsInterface) {
        StorageNetworkComponent storage = RSNetworks.findStorage(
            LPTestHelper.blockEntity(helper, rsInterface, BlockEntity.class), null);
        if (storage == null) {
            throw LPTestHelper.failure("No RS network behind the interface at %s", rsInterface);
        }
        return storage;
    }

    private static ResourceLocation rs(String path) {
        return ResourceLocation.fromNamespaceAndPath("refinedstorage", path);
    }

    private static Block block(String path) {
        return BuiltInRegistries.BLOCK.get(rs(path));
    }
}
