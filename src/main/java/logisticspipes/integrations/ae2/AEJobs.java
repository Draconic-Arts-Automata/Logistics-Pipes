package logisticspipes.integrations.ae2;

import java.util.UUID;
import java.util.concurrent.ConcurrentMap;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.CraftingJobStatus;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.google.common.collect.MapMaker;

import logisticspipes.inventory.FollowedJob;

/**
 * Follows the jobs handed to Applied Energistics 2, to notice when one is done or cancelled.
 *
 * <p>AE2 only tells a machine that is part of the grid, and gives a job submitted without one no name.
 * A job is recognised by its output instead: the crafting CPU keeps the very stack object of the plan,
 * and after a reload another one of its own for as long as the job runs. {@link #CLAIMS} holds which
 * order each belongs to, so that two like orders do not take the same job for theirs.</p>
 */
final class AEJobs {

    /**
     * The orders by the output object of their job. Weak keys are compared by identity, and go with
     * the job.
     */
    private static final ConcurrentMap<GenericStack, UUID> CLAIMS = new MapMaker().weakKeys().makeMap();

    private AEJobs() {
    }

    /**
     * Follows the job just submitted for {@code plan}, or returns null when no CPU owns up to it, as a
     * CPU of another mod might not.
     */
    @Nullable
    static FollowedJob follow(ICraftingPlan plan, IGrid grid, Level level, BlockPos interfacePos,
        @Nullable Direction side) {
        GenericStack output = plan.finalOutput();
        for (ICraftingCPU cpu : grid.getCraftingService().getCpus()) {
            if (outputOf(cpu) == output && output.what() instanceof AEItemKey key) {
                UUID order = UUID.randomUUID();
                CLAIMS.put(output, order);
                CpuJob job = new CpuJob(order, key, output.amount(), level, interfacePos, side);
                job.cpu = cpu;
                job.output = output;
                return job;
            }
        }
        return null;
    }

    /**
     * Follows a job from before a reload, or returns null when {@code reference} is not one of ours.
     */
    @Nullable
    static FollowedJob resume(AEItemKey key, String reference, Level level, BlockPos interfacePos,
        @Nullable Direction side) {
        String[] parts = reference.split("/");
        if (parts.length != 2) {
            return null;
        }
        try {
            return new CpuJob(UUID.fromString(parts[0]), key, Long.parseLong(parts[1]), level, interfacePos, side);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Nullable
    private static GenericStack outputOf(ICraftingCPU cpu) {
        CraftingJobStatus status = cpu.getJobStatus();
        return status == null ? null : status.crafting();
    }

    private static final class CpuJob extends FollowedJob {

        private final UUID order;
        private final AEItemKey key;
        private final long amount;
        private final Level level;
        private final BlockPos interfacePos;
        @Nullable
        private final Direction side;
        /** The CPU running the job and the output it keeps for it; null until found after a reload. */
        @Nullable
        private ICraftingCPU cpu;
        @Nullable
        private GenericStack output;

        private CpuJob(UUID order, AEItemKey key, long amount, Level level, BlockPos interfacePos,
            @Nullable Direction side) {
            this.order = order;
            this.key = key;
            this.amount = amount;
            this.level = level;
            this.interfacePos = interfacePos;
            this.side = side;
        }

        @Override
        protected boolean isRunning() {
            BlockEntity blockEntity = level.isLoaded(interfacePos) ? level.getBlockEntity(interfacePos) : null;
            IGrid grid = blockEntity == null ? null : AE2Networks.findActiveGrid(blockEntity, side);
            if (grid == null) {
                return true; // unloaded or without power: there is no telling
            }
            ICraftingCPU cpu = this.cpu;
            if (cpu == null) {
                return find(grid);
            }
            if (outputOf(cpu) != output) {
                return false;
            }
            // When the grid does not have it, it is offline or replaced: a CPU whose chunk was unloaded
            // comes back as another object, and the old one keeps its copy of the job for good.
            return grid.getCraftingService().getCpus().contains(cpu) || find(grid) || !isReplaced(cpu);
        }

        /**
         * Looks for the job among those of the grid, and claims it.
         */
        private boolean find(IGrid grid) {
            for (ICraftingCPU candidate : grid.getCraftingService().getCpus()) {
                GenericStack crafting = outputOf(candidate);
                if (crafting == null || crafting.amount() != amount || !key.equals(crafting.what())) {
                    continue;
                }
                UUID owner = CLAIMS.putIfAbsent(crafting, order);
                if (owner == null || owner.equals(order)) {
                    cpu = candidate;
                    output = crafting;
                    return true;
                }
            }
            return false;
        }

        /**
         * Whether {@code cpu} is a leftover of one that was taken apart, while its place is loaded.
         */
        private boolean isReplaced(ICraftingCPU cpu) {
            return cpu instanceof CraftingCPUCluster cluster && cluster.isDestroyed()
                && level.isLoaded(cluster.getBoundsMin());
        }

        @Override
        public String reference() {
            return order + "/" + amount;
        }
    }
}
