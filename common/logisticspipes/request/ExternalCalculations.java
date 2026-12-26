package logisticspipes.request;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import logisticspipes.inventory.IExternalCrafter;
import logisticspipes.request.resources.FluidResource;
import logisticspipes.request.resources.IResource;
import logisticspipes.request.resources.ItemResource;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.item.ItemIdentifier;
import logisticspipes.utils.item.ItemIdentifierStack;

/**
 * What an autocrafting system answered during one request. The request tree asks the same question more
 * than once while it balances crafters.
 */
public final class ExternalCalculations {

	private final IExternalCrafter crafter;
	private final ItemIdentifier wanted;
	private final Map<Integer, IExternalCrafter.Calculation> answers = new HashMap<>();
	private Map<ItemIdentifier, Integer> lastMissing = Map.of();

	public ExternalCalculations(IExternalCrafter crafter, ItemIdentifier wanted) {
		this.crafter = crafter;
		this.wanted = wanted;
	}

	/**
	 * How much of {@code amount} the system can make.
	 */
	public int getCraftable(int amount) {
		IExternalCrafter.Calculation calculation = answers.computeIfAbsent(amount,
				asked -> crafter.calculate(wanted, asked));
		if (calculation.craftable() < amount) {
			lastMissing = calculation.missing();
		}
		return calculation.craftable();
	}

	/**
	 * What the system said it lacks for the amount it was last short of, as a terminal says.
	 */
	public List<IResource> getMissing() {
		return lastMissing.entrySet().stream()
				.map(entry -> ExternalCalculations.resource(entry.getKey(), entry.getValue()))
				.collect(Collectors.toList());
	}

	private static IResource resource(ItemIdentifier item, int amount) {
		FluidIdentifier fluid = item.isFluidContainer() ? FluidIdentifier.get(item) : null;
		return fluid != null ? new FluidResource(fluid, amount, null)
				: new ItemResource(new ItemIdentifierStack(item, amount), null);
	}
}
