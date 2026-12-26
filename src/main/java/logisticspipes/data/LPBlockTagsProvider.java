package logisticspipes.data;

import java.util.concurrent.CompletableFuture;

import net.minecraft.core.HolderLookup;
import net.minecraft.data.PackOutput;
import net.minecraft.tags.BlockTags;

import net.neoforged.neoforge.common.data.BlockTagsProvider;
import net.neoforged.neoforge.common.data.ExistingFileHelper;
import net.neoforged.neoforge.registries.DeferredHolder;

import logisticspipes.LPConstants;
import logisticspipes.blocks.LogisticsSolidBlock;
import logisticspipes.world.level.block.LPBlocks;

/**
 * The machine blocks are mined with a pickaxe, of iron or better.
 */
public class LPBlockTagsProvider extends BlockTagsProvider {

    public LPBlockTagsProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> lookupProvider,
        ExistingFileHelper existingFileHelper) {
        super(output, lookupProvider, LPConstants.ID, existingFileHelper);
    }

    @Override
    protected void addTags(HolderLookup.Provider provider) {
        LPBlocks.entries().stream()
            .map(DeferredHolder::get)
            .filter(block -> block instanceof LogisticsSolidBlock)
            .forEach(block -> {
                tag(BlockTags.MINEABLE_WITH_PICKAXE).add(block);
                tag(BlockTags.NEEDS_IRON_TOOL).add(block);
            });
    }
}
