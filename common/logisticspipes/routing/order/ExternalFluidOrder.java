package logisticspipes.routing.order;

import javax.annotation.Nullable;

import logisticspipes.interfaces.routing.IAdditionalTargetInformation;
import logisticspipes.interfaces.routing.IRequestFluid;
import logisticspipes.utils.FluidIdentifier;
import lombok.Getter;

/**
 * An order for a fluid or chemical that a provider handed on to an autocrafting system behind its tank.
 */
public class ExternalFluidOrder extends LogisticsFluidOrder {

	@Getter
	private final ExternalRequest request;

	public ExternalFluidOrder(FluidIdentifier fluid, int amount, IRequestFluid destination,
			@Nullable IAdditionalTargetInformation info, ExternalRequest request) {
		super(fluid, amount, destination, ResourceType.CRAFTING, info);
		this.request = request;
	}
}
