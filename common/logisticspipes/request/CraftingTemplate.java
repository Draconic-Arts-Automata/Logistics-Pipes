package logisticspipes.request;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import logisticspipes.interfaces.routing.IAdditionalTargetInformation;
import logisticspipes.interfaces.routing.IProvideFluids;
import logisticspipes.interfaces.routing.IProvideItems;
import logisticspipes.interfaces.routing.IRequestItems;
import logisticspipes.request.resources.IResource;
import logisticspipes.routing.FluidLogisticsExtraPromise;
import logisticspipes.routing.LogisticsExtraPromise;
import logisticspipes.utils.FluidIdentifierStack;
import logisticspipes.utils.item.ItemIdentifierStack;
import logisticspipes.utils.tuples.Pair;

/**
 * What the templates of items and of fluids have in common: the ingredients and the byproducts of one run
 * of a recipe.
 */
abstract class CraftingTemplate implements IReqCraftingTemplate {

	private final List<Pair<IResource, IAdditionalTargetInformation>> required = new ArrayList<>(9);
	private final List<IResource> undeliverable = new ArrayList<>(0);
	private final List<ItemIdentifierStack> byproducts = new ArrayList<>(1);
	private final List<FluidIdentifierStack> fluidByproducts = new ArrayList<>(1);
	private final IRequestItems maker;
	private final int priority;

	CraftingTemplate(IRequestItems maker, int priority) {
		this.maker = maker;
		this.priority = priority;
	}

	/**
	 * What one run makes, as an item; a fluid as its container.
	 */
	abstract ItemIdentifierStack getResult();

	@Override
	public void addRequirement(IResource requirement, IAdditionalTargetInformation info) {
		required.add(new Pair<>(requirement, info));
	}

	/**
	 * Adds an ingredient the crafter has nowhere to send to, so that it cannot craft at all: better to
	 * refuse the order and say so than to craft without the ingredient.
	 */
	@Override
	public void addUndeliverable(IResource requirement) {
		undeliverable.add(requirement);
	}

	@Override
	public int getMaxCraftingSets(int wanted) {
		return undeliverable.isEmpty() ? wanted : 0;
	}

	@Override
	public List<IResource> getMissingFor(int sets) {
		return undeliverable.stream().map(resource -> resource.clone(sets)).collect(Collectors.toList());
	}

	@Override
	public void addByproduct(ItemIdentifierStack stack) {
		byproducts.add(stack);
	}

	@Override
	public void addFluidByproduct(FluidIdentifierStack stack) {
		fluidByproducts.add(stack);
	}

	@Override
	public int getPriority() {
		return priority;
	}

	@Override
	public int compareTo(ICraftingTemplate o) {
		int c = o.comparePriority(priority);
		if (c == 0) {
			c = o.compareStack(getResult());
		}
		if (c == 0) {
			c = o.compareCrafter(maker);
		}
		return c;
	}

	@Override
	public int comparePriority(int priority) {
		return priority - this.priority;
	}

	@Override
	public int compareStack(ItemIdentifierStack stack) {
		return stack.compareTo(getResult());
	}

	@Override
	public int compareCrafter(IRequestItems crafter) {
		return crafter.compareTo(maker);
	}

	@Override
	public int getResultStackSize() {
		return getResult().getStackSize();
	}

	@Override
	public List<IExtraPromise> getByproducts(int workSets) {
		List<IExtraPromise> extras = new ArrayList<>(byproducts.size() + fluidByproducts.size());
		for (ItemIdentifierStack stack : byproducts) {
			extras.add(new LogisticsExtraPromise(stack.getItem(), stack.getStackSize() * workSets,
					(IProvideItems) getCrafter(), false));
		}
		for (FluidIdentifierStack stack : fluidByproducts) {
			extras.add(new FluidLogisticsExtraPromise(stack.getFluid(), stack.getAmount() * workSets,
					(IProvideFluids) getCrafter(), false));
		}
		return extras;
	}

	@Override
	public List<Pair<IResource, IAdditionalTargetInformation>> getComponents(int nCraftingSetsNeeded) {
		List<Pair<IResource, IAdditionalTargetInformation>> stacks = new ArrayList<>(required.size());
		for (Pair<IResource, IAdditionalTargetInformation> stack : required) {
			stacks.add(new Pair<>(stack.getValue1().clone(nCraftingSetsNeeded), stack.getValue2()));
		}
		return stacks;
	}
}
