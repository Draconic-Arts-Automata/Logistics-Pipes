package logisticspipes.integrations.entangled;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.entity.BlockEntity;

import com.supermartijn642.entangled.EntangledBlockEntity;

import logisticspipes.pipes.basic.LogisticsTileGenericPipe;
import logisticspipes.proxy.specialconnection.LinkDoorConnection;

/**
 * Joins two routing pipes through a pair of Entangled blocks, so they route to each other as if they
 * were neighbors, across any distance and between dimensions.
 *
 * <p>An Entangled block passes everything put into it on to the block it is bound to. Bound to a
 * routing pipe, it is a door into that pipe; two of them, each next to a routing pipe and bound to the
 * other one's pipe, make a link:</p>
 *
 * <pre>
 *   [pipe A][Entangled, bound to B]   ...   [Entangled, bound to A][pipe B]
 * </pre>
 *
 * <p>The block is bound to the pipe itself, not to a block next to one: that way there is exactly one
 * place an item put in can go, which is what keeping its routing information needs. Bound to an
 * inventory instead, the item would stop in it, and whatever pipe took it out later would know nothing
 * of it.</p>
 *
 * <p>An Entangled block is a door when:</p>
 *
 * <ul>
 *   <li>it has a single pipe next to it, connected to it, and that is a routing pipe (not a fluid pipe)
 *   without a sneaky upgrade, which would put items in through another face;</li>
 *   <li>it is bound to another routing pipe (not a fluid pipe) that is loaded and ticking;</li>
 *   <li>that pipe is connected on the face items come in through. Entangled hands an item over through
 *   the same face it was put in at, so with pipe A's block on A's east, pipe B takes it in on its west
 *   face: the simplest way is to put the two blocks on opposite faces of their pipes, as above.</li>
 * </ul>
 */
public class EntangledConnection extends LinkDoorConnection {

    @Override
    public boolean isType(BlockEntity tile) {
        return tile instanceof EntangledBlockEntity;
    }

    @Nullable
    @Override
    protected Door findDoor(BlockEntity linkBlock) {
        if (!(linkBlock instanceof EntangledBlockEntity entangled) || !entangled.isBoundAndValid()) {
            return null;
        }
        NearEnd near = nearEnd(entangled);
        MinecraftServer server = entangled.getLevel() == null ? null : entangled.getLevel().getServer();
        BlockPos pos = entangled.getBoundBlockPos();
        if (near == null || server == null || pos == null || entangled.getBoundDimensionIdentifier() == null) {
            return null;
        }
        LogisticsTileGenericPipe far = routingPipeAt(server.getLevel(entangled.getBoundDimensionIdentifier()), pos);
        if (far == null || far == near.pipe() || !far.isPipeConnectedCached(near.face())) {
            return null;
        }
        return new Door(near.pipe(), far);
    }
}
