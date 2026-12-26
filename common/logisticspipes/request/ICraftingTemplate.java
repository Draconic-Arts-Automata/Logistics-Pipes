package logisticspipes.request;

import java.util.List;

import logisticspipes.interfaces.routing.IAdditionalTargetInformation;
import logisticspipes.interfaces.routing.ICraft;
import logisticspipes.interfaces.routing.IRequestItems;
import logisticspipes.request.resources.IResource;
import logisticspipes.utils.item.ItemIdentifierStack;
import logisticspipes.utils.tuples.Pair;

public interface ICraftingTemplate extends Comparable<ICraftingTemplate> {

	List<Pair<IResource, IAdditionalTargetInformation>> getComponents(int nCraftingSets);

	List<IExtraPromise> getByproducts(int workSets);

	int getResultStackSize();

	IPromise generatePromise(int nCraftingSetsNeeded);

	ICraft getCrafter();

	int getPriority();

	boolean canCraft(IResource requestType);

	IResource getResultItem();

	int comparePriority(int priority);

	int compareStack(ItemIdentifierStack stack);

	int compareCrafter(IRequestItems crafter);

	/**
	 * How many of {@code wanted} crafting sets the crafter can actually make, for a crafter that
	 * brings its own ingredients and so can run short of them outside the network.
	 */
	default int getMaxCraftingSets(int wanted) {
		return wanted;
	}

	/**
	 * What the crafter itself lacks to make {@code sets} crafting sets, shown as missing when a
	 * request fails. Only for crafters that bring their own ingredients.
	 */
	default List<IResource> getMissingFor(int sets) {
		return List.of();
	}
}
