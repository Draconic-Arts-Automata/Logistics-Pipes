package logisticspipes.interfaces.routing;

import java.util.Collection;

import logisticspipes.utils.FluidIdentifier;

/**
 * Makes fluids or chemicals to order.
 */
public interface ICraftFluids extends ICraft, IProvideFluids, IRequestItems {

	Collection<FluidIdentifier> getCraftedFluids();
}
