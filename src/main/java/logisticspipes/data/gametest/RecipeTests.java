package logisticspipes.data.gametest;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;

import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import logisticspipes.LPConstants;
import logisticspipes.blocks.LogisticsSolidBlock;
import logisticspipes.world.item.LPItems;
import logisticspipes.world.item.crafting.ProgrammerRecipe;
import logisticspipes.world.level.block.LPBlocks;
import logisticspipes.world.level.block.entity.LogisticsProgramCompilerBlockEntity;

/**
 * What a player needs to get hold of the mod's things: recipes that load and craft, a program in the
 * Program Compiler for every recipe that asks for one, and blocks that drop themselves.
 */
@GameTestHolder(LPConstants.ID)
@PrefixGameTestTemplate(false)
public final class RecipeTests {

    private RecipeTests() {
    }

    /**
     * Every fluid pipe and the RF Power Provider has a recipe.
     */
    @GameTest(template = LPTestHelper.PLATFORM)
    public static void fluidAndPowerRecipes(GameTestHelper helper) {
        Set<ResourceLocation> crafted = new HashSet<>();
        for (RecipeHolder<CraftingRecipe> holder : recipes(helper)) {
            crafted.add(result(helper, holder));
        }
        List<ItemLike> wanted = List.of(LPItems.PIPE_FLUID_BASIC, LPItems.PIPE_FLUID_TERMINUS,
            LPItems.PIPE_FLUID_REQUEST, LPItems.PIPE_FLUID_PROVIDER, LPItems.PIPE_FLUID_SUPPLIER,
            LPItems.PIPE_FLUID_SUPPLIER_MK2, LPItems.PIPE_FLUID_SATELLITE, LPItems.PIPE_FLUID_INSERTION,
            LPItems.PIPE_FLUID_EXTRACTOR, LPItems.FLUID_CONTAINER, LPItems.ITEM_POWER_PROVIDER_RF,
            LPItems.UPGRADE_POWER_RF, LPItems.UPGRADE_POWER_TRANSPORTATION, LPItems.UPGRADE_FLUID_CRAFTING);
        assertNone(wanted.stream().map(item -> BuiltInRegistries.ITEM.getKey(item.asItem()))
            .filter(item -> !crafted.contains(item)).toList(), "Without a recipe");
        helper.succeed();
    }

    /**
     * Every shaped recipe of the mod gives its result when its ingredients are laid out, and no other
     * recipe answers to the same grid.
     */
    @GameTest(template = LPTestHelper.PLATFORM)
    public static void recipesCraft(GameTestHelper helper) {
        var level = helper.getLevel();
        List<String> wrong = new ArrayList<>();
        for (RecipeHolder<CraftingRecipe> holder : recipes(helper)) {
            if (!(holder.value() instanceof ShapedRecipe recipe)) {
                continue;
            }
            List<ItemStack> grid = new ArrayList<>();
            for (Ingredient ingredient : recipe.getIngredients()) {
                if (ingredient.isEmpty()) {
                    grid.add(ItemStack.EMPTY);
                } else if (ingredient.getItems().length == 0 || ingredient.getItems()[0].is(Items.BARRIER)) {
                    wrong.add(holder.id() + " (an ingredient that is nothing)");
                    grid.add(ItemStack.EMPTY);
                } else {
                    grid.add(ingredient.getItems()[0].copyWithCount(1));
                }
            }
            CraftingInput input = CraftingInput.of(recipe.getWidth(), recipe.getHeight(), grid);
            var matches = level.getRecipeManager().getRecipesFor(RecipeType.CRAFTING, input, level);
            if (matches.size() != 1 || !matches.getFirst().id().equals(holder.id())) {
                wrong.add(holder.id() + " (its grid matches " + matches.stream().map(RecipeHolder::id).toList() + ")");
            } else if (!ItemStack.matches(recipe.assemble(input, level.registryAccess()),
                recipe.getResultItem(level.registryAccess()))) {
                wrong.add(holder.id() + " (crafts something else)");
            }
        }
        assertNone(wrong, "Recipes that do not work");
        helper.succeed();
    }

    /**
     * Whatever is made with a Logistics Programmer can be chosen in the Program Compiler, and the
     * compiler offers nothing that cannot be made.
     */
    @GameTest(template = LPTestHelper.PLATFORM)
    public static void programsMatchRecipes(GameTestHelper helper) {
        Set<ResourceLocation> programs = new TreeSet<>();
        LogisticsProgramCompilerBlockEntity.programByCategory.values().forEach(programs::addAll);
        Set<ResourceLocation> needed = new TreeSet<>();
        for (RecipeHolder<CraftingRecipe> holder : recipes(helper)) {
            if (holder.value() instanceof ProgrammerRecipe) {
                needed.add(result(helper, holder));
            }
        }
        List<String> wrong = new ArrayList<>();
        needed.stream().filter(item -> !programs.contains(item)).forEach(item -> wrong.add(item + " has no program"));
        programs.stream().filter(item -> !needed.contains(item)).forEach(item -> wrong.add(item + " has no recipe"));
        assertNone(wrong, "Programs and recipes that do not match");
        helper.succeed();
    }

    /**
     * Every machine block drops itself when it is mined with an iron pickaxe.
     */
    @GameTest(template = LPTestHelper.PLATFORM)
    public static void blocksDropThemselves(GameTestHelper helper) {
        BlockPos pos = new BlockPos(4, 1, 4);
        ItemStack pickaxe = new ItemStack(Items.IRON_PICKAXE);
        List<String> wrong = new ArrayList<>();
        for (var entry : LPBlocks.entries()) {
            if (!(entry.get() instanceof LogisticsSolidBlock block)) {
                continue;
            }
            helper.setBlock(pos, block);
            var state = helper.getBlockState(pos);
            if (!pickaxe.isCorrectToolForDrops(state)) {
                wrong.add(entry.getId() + " (not mined with an iron pickaxe)");
            }
            List<ItemStack> drops = Block.getDrops(state, helper.getLevel(), helper.absolutePos(pos),
                helper.getBlockEntity(pos), null, pickaxe);
            if (drops.size() != 1 || !drops.getFirst().is(block.asItem()) || drops.getFirst().getCount() != 1) {
                wrong.add(entry.getId() + " (drops " + drops + ")");
            }
        }
        assertNone(wrong, "Blocks that do not drop themselves");
        helper.succeed();
    }

    /* Helpers */

    private static List<RecipeHolder<CraftingRecipe>> recipes(GameTestHelper helper) {
        return helper.getLevel().getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING).stream()
            .filter(holder -> holder.id().getNamespace().equals(LPConstants.ID))
            .toList();
    }

    private static ResourceLocation result(GameTestHelper helper, RecipeHolder<CraftingRecipe> holder) {
        return BuiltInRegistries.ITEM.getKey(
            holder.value().getResultItem(helper.getLevel().registryAccess()).getItem());
    }

    private static void assertNone(List<?> wrong, String what) {
        if (!wrong.isEmpty()) {
            throw LPTestHelper.failure("%s: %s", what, wrong);
        }
    }
}
