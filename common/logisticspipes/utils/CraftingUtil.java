package logisticspipes.utils;

import org.jetbrains.annotations.Nullable;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.resources.ResourceLocation;
import logisticspipes.proxy.LPRegistries;
import logisticspipes.LogisticsPipes;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;
import java.util.Collection;
import java.util.Collections;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

public class CraftingUtil {

    private static final Set<ResourceLocation> FAILING_RECIPES = ConcurrentHashMap.newKeySet();

    /**
     * Whether {@code recipe} makes something of {@code input}. A recipe that fails to answer does not, so
     * that no recipe of another mod can break the block that asked.
     */
    public static boolean matches(RecipeHolder<CraftingRecipe> recipe, CraftingInput input, @Nullable Level level) {
        if (level == null) {
            return false;
        }
        try {
            return recipe.value().matches(input, level);
        } catch (RuntimeException | LinkageError e) {
            logFailure(recipe, e);
            return false;
        }
    }

    /**
     * What {@code recipe} makes of {@code input}, nothing when it fails.
     */
    public static ItemStack assemble(RecipeHolder<CraftingRecipe> recipe, CraftingInput input) {
        try {
            return recipe.value().assemble(input, LPRegistries.access());
        } catch (RuntimeException | LinkageError e) {
            logFailure(recipe, e);
            return ItemStack.EMPTY;
        }
    }

    private static void logFailure(RecipeHolder<CraftingRecipe> recipe, Throwable e) {
        if (FAILING_RECIPES.add(recipe.id())) {
            LogisticsPipes.LOG.error("The recipe {} fails and is left out", recipe.id(), e);
        }
    }

    public static Collection<RecipeHolder<CraftingRecipe>> getRecipeList() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return Collections.emptyList();
        }

        return server.getRecipeManager()
                .getAllRecipesFor(RecipeType.CRAFTING);
    }
}
