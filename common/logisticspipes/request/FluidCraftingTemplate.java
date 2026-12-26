package logisticspipes.request;

import logisticspipes.interfaces.routing.ICraftFluids;
import logisticspipes.request.resources.FluidResource;
import logisticspipes.request.resources.IResource;
import logisticspipes.routing.FluidLogisticsPromise;
import logisticspipes.routing.order.IOrderInfoProvider.ResourceType;
import logisticspipes.utils.FluidIdentifierStack;
import logisticspipes.utils.item.ItemIdentifierStack;

/**
 * A recipe that makes a fluid or a chemical, with amounts in mB.
 */
public class FluidCraftingTemplate extends CraftingTemplate {

	private final FluidIdentifierStack result;
	private final ICraftFluids crafter;

	public FluidCraftingTemplate(FluidIdentifierStack result, ICraftFluids crafter, int priority) {
		super(crafter, priority);
		this.result = result;
		this.crafter = crafter;
	}

	@Override
	ItemIdentifierStack getResult() {
		return result.getFluid().getItemIdentifier().makeStack(result.getAmount());
	}

	@Override
	public FluidLogisticsPromise generatePromise(int nResultSets) {
		FluidLogisticsPromise promise = new FluidLogisticsPromise();
		promise.liquid = result.getFluid();
		promise.amount = result.getAmount() * nResultSets;
		promise.sender = crafter;
		promise.type = ResourceType.CRAFTING;
		return promise;
	}

	@Override
	public ICraftFluids getCrafter() {
		return crafter;
	}

	@Override
	public boolean canCraft(IResource type) {
		return type instanceof FluidResource fluid && fluid.getFluid().equals(result.getFluid());
	}

	@Override
	public IResource getResultItem() {
		return new FluidResource(result.getFluid(), result.getAmount(), null);
	}
}
