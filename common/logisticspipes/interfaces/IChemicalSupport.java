package logisticspipes.interfaces;

import java.util.Collection;
import java.util.List;
import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import logisticspipes.utils.FluidIdentifierStack;

/**
 * What the pipes have to ask Mekanism about its chemicals. A chemical is known here by its registry id
 * alone, so nothing outside the Mekanism integration touches a class of that mod.
 */
public interface IChemicalSupport {

	/**
	 * Used without Mekanism. A chemical in a world that was saved with it keeps its id and amount.
	 */
	IChemicalSupport NONE = new IChemicalSupport() {};

	/**
	 * The chemical tanks of the block at {@code pos}, as its side settings show them on {@code side}, or
	 * null when there are none.
	 */
	@Nullable
	default ITankUtil getTankUtil(Level level, BlockPos pos, @Nullable Direction side) {
		return null;
	}

	/**
	 * The chemical inside an item, such as a filled chemical tank.
	 */
	@Nullable
	default ResourceLocation getChemicalInItem(ItemStack stack) {
		return null;
	}

	/**
	 * The chemical that {@code ingredient}, taken from a recipe viewer, stands for.
	 */
	@Nullable
	default ResourceLocation getChemicalOf(Object ingredient) {
		return null;
	}

	/**
	 * Every chemical there is.
	 */
	default Collection<ResourceLocation> getAllChemicals() {
		return List.of();
	}

	default Component getName(ResourceLocation chemical) {
		return Component.literal(chemical.toString());
	}

	/**
	 * The colour of the chemical, opaque.
	 */
	default int getColor(ResourceLocation chemical) {
		return 0xFFFFFFFF;
	}

	default boolean isRadioactive(ResourceLocation chemical) {
		return false;
	}

	/**
	 * Lets a radioactive chemical out into the world, the way Mekanism does it for its own broken tanks.
	 */
	default void releaseRadiation(Level level, BlockPos pos, FluidIdentifierStack chemical) {}
}
