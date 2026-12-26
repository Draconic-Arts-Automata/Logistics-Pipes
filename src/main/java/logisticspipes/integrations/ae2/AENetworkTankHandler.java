package logisticspipes.integrations.ae2;

import java.util.stream.Stream;
import javax.annotation.Nullable;

import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import it.unimi.dsi.fastutil.objects.Object2LongMap;

import logisticspipes.interfaces.ISpecialTankUtilProvider;
import logisticspipes.interfaces.ITankUtil;
import logisticspipes.inventory.IExternalCrafter;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.FluidIdentifierStack;
import logisticspipes.utils.NetworkTankUtil;

/**
 * Exposes the fluids, and with Applied Mekanistics the chemicals, of an Applied Energistics network to the fluid pipes, the counterpart of
 * {@code AEInterfaceInventoryHandler} on the item side.
 */
public class AENetworkTankHandler implements ISpecialTankUtilProvider {

    @Override
    public boolean init() {
        return true;
    }

    @Override
    public boolean isType(BlockEntity blockEntity, @Nullable Direction dir) {
        return AE2Networks.findStorage(blockEntity, dir) != null;
    }

    @Nullable
    @Override
    public ITankUtil getTankUtilFor(BlockEntity blockEntity, @Nullable Direction dir) {
        MEStorage storage = AE2Networks.findStorage(blockEntity, dir);
        if (storage == null) {
            return null;
        }
        return new AETankUtil(storage, AE2Networks.actionSource(blockEntity),
            AE2Networks.findActiveGrid(blockEntity, dir), blockEntity, dir);
    }

    private static final class AETankUtil extends NetworkTankUtil {

        private final MEStorage storage;
        private final IActionSource source;
        /**
         * The network behind the interface, which every interface of it shows alike; null when it is not
         * active.
         */
        @Nullable
        private final IGrid grid;
        private final BlockEntity blockEntity;
        @Nullable
        private final Direction side;

        private AETankUtil(MEStorage storage, IActionSource source, @Nullable IGrid grid, BlockEntity blockEntity,
            @Nullable Direction side) {
            this.storage = storage;
            this.source = source;
            this.grid = grid;
            this.blockEntity = blockEntity;
            this.side = side;
        }

        @Nullable
        @Override
        public Object getSharedStorageKey() {
            return grid;
        }

        @Nullable
        @Override
        public IExternalCrafter getExternalCrafter() {
            Level level = blockEntity.getLevel();
            return grid == null || level == null ? null
                : new AECrafter(grid, level, source, blockEntity.getBlockPos(), side);
        }

        @Override
        protected Stream<FluidIdentifierStack> stored() {
            Stream.Builder<FluidIdentifierStack> out = Stream.builder();
            for (Object2LongMap.Entry<AEKey> entry : storage.getAvailableStacks()) {
                FluidIdentifier fluid = entry.getLongValue() <= 0 ? null : AEKeys.fluidOf(entry.getKey());
                if (fluid != null) {
                    out.add(fluid.makeFluidIdentifierStack((int) Math.min(entry.getLongValue(), Integer.MAX_VALUE)));
                }
            }
            return out.build();
        }

        @Override
        protected int insert(FluidIdentifier fluid, int amount, boolean simulate) {
            AEKey key = AEKeys.of(fluid);
            return key == null ? 0 : (int) storage.insert(key, amount,
                simulate ? Actionable.SIMULATE : Actionable.MODULATE, source);
        }

        @Override
        protected int extract(FluidIdentifier fluid, int amount, boolean simulate) {
            AEKey key = AEKeys.of(fluid);
            return key == null ? 0 : (int) storage.extract(key, amount,
                simulate ? Actionable.SIMULATE : Actionable.MODULATE, source);
        }

        @Override
        protected long storedAmount(FluidIdentifier fluid) {
            AEKey key = AEKeys.of(fluid);
            return key == null ? 0L : storage.getAvailableStacks().get(key);
        }
    }
}
