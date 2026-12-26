package logisticspipes.data.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import me.ramidzkh.mekae2.AMItems;
import me.ramidzkh.mekae2.ae2.MekanismKey;

import logisticspipes.LPConstants;
import logisticspipes.integrations.mekanism.MekanismChemicals;
import logisticspipes.pipes.PipeFluidProvider;
import logisticspipes.pipes.PipeFluidUtil;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.request.RequestTree;
import logisticspipes.utils.FluidIdentifier;

/**
 * The scenarios of {@link AE2FluidTests} with a chemical, which an AE2 network holds with Applied Mekanistics.
 * {@link LPGameTests} registers this class only when that mod is loaded.
 */
@PrefixGameTestTemplate(false)
public final class AE2ChemicalTests {

    private static final AE2FluidTests.Kind HYDROGEN = kind("hydrogen");
    private static final FluidIdentifier WASTE = ChemicalTests.chemical("nuclear_waste");

    private AE2ChemicalTests() {
    }

    private static AE2FluidTests.Kind kind(String name) {
        FluidIdentifier chemical = ChemicalTests.chemical(name);
        return new AE2FluidTests.Kind(chemical, key(chemical), AMItems.CHEMICAL_CELL_1K.get().getDefaultInstance(),
            (helper, pos, amount) -> ChemicalTests.placeStore(helper, pos, chemical, amount),
            (helper, pos) -> ChemicalTests.amount(helper, pos, chemical));
    }

    private static AEKey key(FluidIdentifier chemical) {
        return MekanismKey.of(MekanismChemicals.toStack(chemical.makeFluidIdentifierStack(1)));
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = AE2FluidTests.TIMEOUT)
    public static void chemicalFromAe2(GameTestHelper helper) {
        AE2FluidTests.fromAe2(helper, HYDROGEN);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = AE2FluidTests.TIMEOUT)
    public static void chemicalFromAe2NotEnough(GameTestHelper helper) {
        AE2FluidTests.fromAe2NotEnough(helper, HYDROGEN);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = AE2FluidTests.TIMEOUT)
    public static void chemicalFromAe2Cancelled(GameTestHelper helper) {
        AE2FluidTests.fromAe2Cancelled(helper, HYDROGEN);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = AE2FluidTests.TIMEOUT)
    public static void chemicalFromAe2Reload(GameTestHelper helper) {
        AE2FluidTests.fromAe2Reload(helper, HYDROGEN);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = AE2FluidTests.TIMEOUT)
    public static void itemFromAe2LacksChemical(GameTestHelper helper) {
        AE2FluidTests.itemFromAe2Lacks(helper, HYDROGEN);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = AE2FluidTests.TIMEOUT)
    public static void chemicalForAe2(GameTestHelper helper) {
        AE2FluidTests.forAe2(helper, HYDROGEN);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = AE2FluidTests.TIMEOUT)
    public static void chemicalForAe2Crafted(GameTestHelper helper) {
        AE2FluidTests.forAe2Crafted(helper, HYDROGEN);
    }

    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = AE2FluidTests.TIMEOUT)
    public static void chemicalNotAskedBack(GameTestHelper helper) {
        AE2FluidTests.notAskedBack(helper, HYDROGEN);
    }

    /**
     * An AE2 network has a pattern for nuclear waste, and the network has some in a barrel: neither is offered
     * the other's to craft, and the cell of the AE2 network does not take any.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = AE2FluidTests.TIMEOUT)
    public static void radioactiveStaysOutOfAe2Crafting(GameTestHelper helper) {
        AE2FluidTests.Kind waste = kind("nuclear_waste");
        AE2FluidTests.placeCraftingNetwork(helper, waste);
        BlockPos barrel = AE2FluidTests.REQUESTER.above();
        ChemicalTests.placeStore(helper, barrel, WASTE, 1000);
        BlockPos bridge = new BlockPos(5, 1, 1);
        helper.setBlock(AE2FluidTests.REQUESTER, Blocks.AIR);
        FluidTests.placeProvider(helper, AE2FluidTests.REQUESTER);
        var requester = FluidTests.placeRequester(helper, bridge);
        BlockPos other = bridge.south();
        AE2FluidTests.placeNetwork(helper, waste, other, other.south(), other.south().east());
        helper.startSequence()
            .thenWaitUntil(() -> {
                var fromBarrel = LPTestHelper.pipeAt(helper, AE2FluidTests.REQUESTER, PipeFluidProvider.class);
                var fromAe = LPTestHelper.pipeAt(helper, AE2FluidTests.PROVIDER, PipeFluidProvider.class);
                LPTestHelper.assertRouted(requester, fromBarrel);
                LPTestHelper.assertRouted(requester, fromAe);
                LPTestHelper.assertPowered(requester);
                AE2BridgeTests.assertGridReady(helper, AE2FluidTests.INTERFACE);
                AE2BridgeTests.assertGridReady(helper, other);
                helper.assertTrue(AE2BridgeTests.grid(AE2FluidTests.INTERFACE, helper).getCraftingService()
                    .isCraftable(key(WASTE)), "The pattern is not there yet");
                helper.assertTrue(AE2FluidTests.available(requester, WASTE) > 0, "The barrel is not offered yet");
            })
            .thenIdle(150)
            .thenExecute(() -> {
                helper.assertFalse(SimpleServiceLocator.logisticsFluidManager
                    .getCraftableFluids(requester.getRouter().getIRoutersByCost()).contains(WASTE),
                    "Waste is listed as craftable");
                AE2FluidTests.assertOffered(helper, other, key(WASTE), false);
                int there = AE2FluidTests.available(requester, WASTE);
                AE2FluidTests.insert(helper, AE2FluidTests.INTERFACE, AEItemKey.of(Items.IRON_INGOT), 16);
                helper.assertFalse(RequestTree.requestFluid(WASTE, there + 1000, requester, null),
                    "More waste than there is was granted");
                var cell = PipeFluidUtil.INSTANCE.getTankUtilForTE(helper.getBlockEntity(other), Direction.NORTH);
                helper.assertValueEqual(cell.fill(WASTE.makeFluidIdentifierStack(100), true), 0, "mB of waste taken");
                helper.assertFalse(cell.canHold(WASTE), "An AE2 network without a barrel has no place for waste");
            })
            .thenSucceed();
    }

    /**
     * A chemical in the cells of an AE2 network is supplied to a tank, and one from a tank is put into it.
     */
    @GameTest(templateNamespace = LPConstants.ID, template = LPTestHelper.PLATFORM, timeoutTicks = AE2FluidTests.TIMEOUT)
    public static void chemicalStoredInAe2(GameTestHelper helper) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        FluidTests.placeBasicPipe(helper, new BlockPos(1, 1, 1));
        AE2FluidTests.placeNetwork(helper, HYDROGEN, AE2FluidTests.INTERFACE, new BlockPos(2, 1, 3),
            new BlockPos(1, 1, 3));
        var provider = FluidTests.placeProvider(helper, AE2FluidTests.PROVIDER);
        BlockPos tank = AE2FluidTests.REQUESTER.north();
        HYDROGEN.placer().place(helper, tank, 0);
        var requester = FluidTests.placeRequester(helper, AE2FluidTests.REQUESTER);
        var network = new Object() {
            void fill(int amount) {
                var util = PipeFluidUtil.INSTANCE.getTankUtilForTE(helper.getBlockEntity(AE2FluidTests.INTERFACE),
                    Direction.NORTH);
                helper.assertValueEqual(util.fill(HYDROGEN.fluid().makeFluidIdentifierStack(amount), true), amount,
                    "mB put in");
            }
        };
        helper.startSequence()
            .thenWaitUntil(() -> {
                AE2BridgeTests.assertGridReady(helper, AE2FluidTests.INTERFACE);
                LPTestHelper.assertRouted(requester, provider);
                LPTestHelper.assertPowered(requester);
                LPTestHelper.assertPowered(provider);
            })
            .thenExecute(() -> network.fill(5000))
            .thenWaitUntil(() -> LPTestHelper.assertInterestedIn(provider, HYDROGEN.fluid().getItemIdentifier()))
            .thenExecute(() -> {
                AE2FluidTests.assertStored(helper, AE2FluidTests.INTERFACE, HYDROGEN.key(), 5000);
                helper.assertValueEqual(AE2FluidTests.available(requester, HYDROGEN.fluid()), 5000, "mB offered");
                helper.assertTrue(RequestTree.requestFluid(HYDROGEN.fluid(), 3500, requester, null),
                    "The request was refused");
            })
            .thenWaitUntil(() -> HYDROGEN.assertTank(helper, tank, 3500, "target"))
            .thenExecute(() -> AE2FluidTests.assertStored(helper, AE2FluidTests.INTERFACE, HYDROGEN.key(), 1500))
            .thenSucceed();
    }
}
