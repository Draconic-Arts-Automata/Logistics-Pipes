package logisticspipes.integrations.refinedstorage;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import com.refinedmods.refinedstorage.api.network.Network;
import com.refinedmods.refinedstorage.api.network.autocrafting.AutocraftingNetworkComponent;
import com.refinedmods.refinedstorage.api.network.node.NetworkNode;
import com.refinedmods.refinedstorage.api.network.node.container.NetworkNodeContainer;
import com.refinedmods.refinedstorage.api.network.storage.StorageNetworkComponent;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.common.api.support.network.NetworkNodeContainerProvider;
import com.refinedmods.refinedstorage.common.iface.InterfaceBlockEntity;
import com.refinedmods.refinedstorage.neoforge.api.RefinedStorageNeoForgeApi;

/**
 * Finds the Refined Storage network behind a block, shared by the item and fluid handlers.
 *
 * <p>Every class here touches {@code com.refinedmods} types, so it must only be loaded once RS is
 * known to be present -- see {@code SpecialInventoryHandlerManager}.</p>
 */
public final class RSNetworks {

    /**
     * Named rather than {@link Actor#EMPTY} so RS attributes the change to us in its resource
     * tracking, which is what the "last modified by" column in a Grid shows.
     */
    public static final Actor ACTOR = () -> "Logistics Pipes";

    private RSNetworks() {
    }

    /**
     * The storage of the network {@code blockEntity} belongs to, or null when there is none to talk to.
     */
    @Nullable
    public static StorageNetworkComponent findStorage(BlockEntity blockEntity, @Nullable Direction dir) {
        Network network = findNetwork(blockEntity, dir);
        return network == null ? null : network.getComponent(StorageNetworkComponent.class);
    }

    /**
     * The network behind an Interface, or null when there is none it is connected to. Only Interfaces
     * count: other RS devices are not a way into the network for pipes.
     */
    @Nullable
    public static Network findNetwork(BlockEntity blockEntity, @Nullable Direction dir) {
        if (!(blockEntity instanceof InterfaceBlockEntity)) {
            return null;
        }
        Level level = blockEntity.getLevel();
        if (level == null) {
            return null;
        }
        NetworkNodeContainerProvider provider = RSNetworks.findProvider(blockEntity, level, dir);
        if (provider == null) {
            return null;
        }
        for (NetworkNodeContainer container : provider.getContainers()) {
            NetworkNode node = container.getNode();
            if (node == null) {
                continue;
            }
            Network network = node.getNetwork();
            // Not connected to anything yet: nothing to expose rather than an empty network.
            if (network != null && network.getComponent(StorageNetworkComponent.class) != null) {
                return network;
            }
        }
        return null;
    }

    /**
     * The autocrafting of the network behind the Interface at {@code pos}, or null while there is none
     * to talk to.
     */
    @Nullable
    static AutocraftingNetworkComponent findAutocrafting(Level level, BlockPos pos, @Nullable Direction dir) {
        BlockEntity blockEntity = level.isLoaded(pos) ? level.getBlockEntity(pos) : null;
        Network network = blockEntity == null ? null : findNetwork(blockEntity, dir);
        return network == null ? null : network.getComponent(AutocraftingNetworkComponent.class);
    }

    @Nullable
    private static NetworkNodeContainerProvider findProvider(BlockEntity blockEntity, Level level,
        @Nullable Direction dir) {
        // The five-argument overload: the short one looks the state and block entity up through
        // getChunk(), a blocking chunk load, and this runs from the pipe adjacency scan.
        NetworkNodeContainerProvider provider = level.getCapability(
            RefinedStorageNeoForgeApi.INSTANCE.getNetworkNodeContainerProviderCapability(),
            blockEntity.getBlockPos(), blockEntity.getBlockState(), blockEntity, dir);
        if (provider != null || dir == null) {
            return provider;
        }
        // Capability providers frequently register for the null context only, in which case the
        // side-specific lookup above finds nothing even though the block does host a node.
        return level.getCapability(
            RefinedStorageNeoForgeApi.INSTANCE.getNetworkNodeContainerProviderCapability(),
            blockEntity.getBlockPos(), blockEntity.getBlockState(), blockEntity, null);
    }
}
