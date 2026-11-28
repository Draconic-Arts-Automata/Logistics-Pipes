package logisticspipes.data.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import logisticspipes.LPConstants;
import logisticspipes.pipes.PipeItemsBasicLogistics;
import logisticspipes.pipes.PipeItemsProviderLogistics;
import logisticspipes.pipes.PipeItemsRequestLogistics;
import logisticspipes.world.item.LPItems;

/**
 * A request pipe asks for part of what a provider pipe has, and gets exactly that much. The
 * baseline the other tests build on: a network that routes, is powered and delivers.
 */
@GameTestHolder(LPConstants.ID)
@PrefixGameTestTemplate(false)
public final class ProviderToRequestTests {

    private ProviderToRequestTests() {
    }

    @GameTest(template = LPTestHelper.PLATFORM, timeoutTicks = 400)
    public static void providerToRequest(GameTestHelper helper) {
        LPTestHelper.placePowerJunction(helper, new BlockPos(0, 1, 1));
        var providerBarrel = LPTestHelper.placeBarrel(helper, new BlockPos(2, 1, 2),
            new ItemStack(Items.COBBLESTONE, 64));
        var requesterBarrel = LPTestHelper.placeBarrel(helper, new BlockPos(3, 1, 2));
        LPTestHelper.placePipe(helper, new BlockPos(1, 1, 1), new PipeItemsBasicLogistics(LPItems.PIPE_BASIC.get()));
        var provider = LPTestHelper.placePipe(helper, new BlockPos(2, 1, 1),
            new PipeItemsProviderLogistics(LPItems.PIPE_PROVIDER.get()));
        var requester = LPTestHelper.placePipe(helper, new BlockPos(3, 1, 1),
            new PipeItemsRequestLogistics(LPItems.PIPE_REQUEST.get()));

        helper.startSequence()
            .thenWaitUntil(() -> LPTestHelper.assertRouted(requester, provider))
            .thenExecute(() -> helper.assertTrue(LPTestHelper.request(requester, new ItemStack(Items.COBBLESTONE, 16)),
                "The request for 16 cobblestone should have been accepted"))
            .thenWaitUntil(() -> LPTestHelper.assertCount(requesterBarrel, Items.COBBLESTONE, 16, "Requester"))
            .thenExecute(() -> LPTestHelper.assertCount(providerBarrel, Items.COBBLESTONE, 48, "Provider"))
            .thenSucceed();
    }
}
