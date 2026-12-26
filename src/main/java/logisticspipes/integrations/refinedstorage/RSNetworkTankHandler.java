package logisticspipes.integrations.refinedstorage;

import java.util.Objects;
import java.util.stream.Stream;
import javax.annotation.Nullable;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;

import net.neoforged.neoforge.fluids.FluidStack;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.network.Network;
import com.refinedmods.refinedstorage.api.network.storage.StorageNetworkComponent;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.common.support.resource.FluidResource;

import logisticspipes.interfaces.ISpecialTankUtilProvider;
import logisticspipes.interfaces.ITankUtil;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.FluidIdentifierStack;
import logisticspipes.utils.NetworkTankUtil;

/**
 * Exposes the fluids of a Refined Storage network to the fluid pipes, the counterpart of
 * {@code RefinedStorageInventoryHandler} on the item side.
 *
 * <p>As there, {@link FluidResource} sits in RS's {@code common.support.resource} rather than under
 * {@code common.api}, so it is the one implementation-package type this depends on and the most
 * likely thing to break on an RS update.</p>
 */
public class RSNetworkTankHandler implements ISpecialTankUtilProvider {

    @Override
    public boolean init() {
        return true;
    }

    @Override
    public boolean isType(BlockEntity blockEntity, @Nullable Direction dir) {
        return RSNetworks.findStorage(blockEntity, dir) != null;
    }

    @Nullable
    @Override
    public ITankUtil getTankUtilFor(BlockEntity blockEntity, @Nullable Direction dir) {
        Network network = RSNetworks.findNetwork(blockEntity, dir);
        return network == null ? null : new RefinedStorageTankUtil(network);
    }

    private static final class RefinedStorageTankUtil extends NetworkTankUtil {

        private final Network network;
        private final StorageNetworkComponent storage;

        private RefinedStorageTankUtil(Network network) {
            this.network = network;
            this.storage = network.getComponent(StorageNetworkComponent.class);
        }

        @Override
        public Object getSharedStorageKey() {
            return network;
        }

        /**
         * Null for a chemical, which Refined Storage does not know.
         */
        @Nullable
        private static FluidResource toResource(FluidIdentifier fluid) {
            if (fluid.isChemical()) {
                return null;
            }
            FluidStack stack = fluid.makeFluidStack(1);
            return stack.isEmpty() ? null : new FluidResource(stack.getFluid(), stack.getComponentsPatch());
        }

        @Nullable
        private static FluidIdentifierStack toStack(FluidResource resource, int amount) {
            return FluidIdentifierStack.getFromStack(
                new FluidStack(resource.fluid().builtInRegistryHolder(), amount, resource.components()));
        }

        @Override
        protected Stream<FluidIdentifierStack> stored() {
            Stream.Builder<FluidIdentifierStack> out = Stream.builder();
            for (ResourceAmount entry : storage.getAll()) {
                if (!(entry.resource() instanceof FluidResource resource) || entry.amount() <= 0) {
                    continue;
                }
                out.add(RefinedStorageTankUtil.toStack(resource,
                    (int) Math.min(entry.amount(), Integer.MAX_VALUE)));
            }
            return out.build().filter(Objects::nonNull);
        }

        @Override
        protected int insert(FluidIdentifier fluid, int amount, boolean simulate) {
            FluidResource resource = RefinedStorageTankUtil.toResource(fluid);
            return resource == null ? 0 : (int) storage.insert(resource, amount,
                simulate ? Action.SIMULATE : Action.EXECUTE, RSNetworks.ACTOR);
        }

        @Override
        protected int extract(FluidIdentifier fluid, int amount, boolean simulate) {
            FluidResource resource = RefinedStorageTankUtil.toResource(fluid);
            return resource == null ? 0 : (int) storage.extract(resource, amount,
                simulate ? Action.SIMULATE : Action.EXECUTE, RSNetworks.ACTOR);
        }

        @Override
        protected long storedAmount(FluidIdentifier fluid) {
            FluidResource resource = RefinedStorageTankUtil.toResource(fluid);
            return resource == null ? 0L : storage.get(resource);
        }
    }
}
