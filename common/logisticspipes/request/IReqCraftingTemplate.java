package logisticspipes.request;

import logisticspipes.interfaces.routing.IAdditionalTargetInformation;
import logisticspipes.request.resources.IResource;
import logisticspipes.utils.FluidIdentifierStack;
import logisticspipes.utils.item.ItemIdentifierStack;

public interface IReqCraftingTemplate extends ICraftingTemplate {

	void addRequirement(IResource requirement, IAdditionalTargetInformation info);

	void addUndeliverable(IResource requirement);

	void addByproduct(ItemIdentifierStack byproductItem);

	void addFluidByproduct(FluidIdentifierStack byproduct);
}
