package logisticspipes.routing.order;

import javax.annotation.Nullable;

import logisticspipes.interfaces.routing.IAdditionalTargetInformation;
import logisticspipes.interfaces.routing.IRequestFluid;
import logisticspipes.routing.IRouter;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.item.ItemIdentifierStack;
import lombok.Getter;

public class LogisticsFluidOrder extends LogisticsOrder {

	/**
	 * @param destination null only for an extra, which nobody has asked for yet
	 */
	public LogisticsFluidOrder(FluidIdentifier fuild, Integer amount, @Nullable IRequestFluid destination, ResourceType type, IAdditionalTargetInformation info) {
		super(type, info);
		if (destination == null && type != ResourceType.EXTRA) {
			throw new NullPointerException();
		}
		fluid = fuild;
		this.amount = amount;
		this.destination = destination;
	}

	@Getter
	private final FluidIdentifier fluid;
	@Getter
	private int amount;
	@Nullable
	private final IRequestFluid destination;

	@Override
	public ItemIdentifierStack getAsDisplayItem() {
		return fluid.getItemIdentifier().makeStack(amount);
	}

	@Override
	@Nullable
	public IRouter getRouter() {
		return destination == null ? null : destination.getRouter();
	}

	@Override
	public void sendFailed() {
		if (destination != null) {
			destination.sendFailed(fluid, amount);
		}
	}

	@Override
	public void reduceAmountBy(int reduce) {
		amount -= reduce;
	}

	void raiseAmountBy(int raise) {
		amount = (int) Math.min((long) amount + raise, Integer.MAX_VALUE);
	}
}
