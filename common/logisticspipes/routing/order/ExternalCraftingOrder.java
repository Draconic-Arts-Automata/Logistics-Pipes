package logisticspipes.routing.order;

import javax.annotation.Nullable;

import logisticspipes.interfaces.routing.IAdditionalTargetInformation;
import logisticspipes.interfaces.routing.IRequestItems;
import logisticspipes.request.resources.DictResource;
import lombok.Getter;

/**
 * A crafting order a provider handed on to an autocrafting system behind its inventory, such as an
 * Applied Energistics 2 network.
 */
public class ExternalCraftingOrder extends LogisticsItemOrder {

	/**
	 * The slot of the provider module the order belongs to, telling it apart from those of the other
	 * modules sharing the pipe's orders.
	 */
	@Getter
	private final int ownerSlot;
	@Getter
	private final ExternalRequest request;

	public ExternalCraftingOrder(DictResource item, IRequestItems destination,
			@Nullable IAdditionalTargetInformation info, int ownerSlot, ExternalRequest request) {
		super(item, destination, ResourceType.CRAFTING, info);
		this.ownerSlot = ownerSlot;
		this.request = request;
	}
}
