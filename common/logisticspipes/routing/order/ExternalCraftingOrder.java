package logisticspipes.routing.order;

import javax.annotation.Nullable;

import logisticspipes.interfaces.routing.IAdditionalTargetInformation;
import logisticspipes.interfaces.routing.IRequestItems;
import logisticspipes.inventory.IExternalCrafter;
import logisticspipes.request.resources.DictResource;
import lombok.Getter;
import lombok.Setter;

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
	/**
	 * The request handed to the system; null after a reload, until the provider takes the order
	 * back.
	 */
	@Getter
	@Setter
	@Nullable
	private IExternalCrafter.Job job;
	/**
	 * Whether the system had taken the request on before the world was saved.
	 */
	private final boolean acceptedBeforeSave;
	/**
	 * What the system needs to find the request again, as saved with the world.
	 */
	@Nullable
	private final String savedReference;
	/**
	 * The game time at which the request was first found ended with nothing to send, or -1.
	 */
	private long endedAt = -1;

	public ExternalCraftingOrder(DictResource item, IRequestItems destination,
			@Nullable IAdditionalTargetInformation info, int ownerSlot, @Nullable IExternalCrafter.Job job,
			boolean acceptedBeforeSave, @Nullable String savedReference) {
		super(item, destination, ResourceType.CRAFTING, info);
		this.ownerSlot = ownerSlot;
		this.job = job;
		this.acceptedBeforeSave = acceptedBeforeSave;
		this.savedReference = savedReference;
	}

	/**
	 * Whether the system has taken the request on, be it still making it or not.
	 */
	public boolean isAccepted() {
		if (job == null) {
			return acceptedBeforeSave;
		}
		return job.state() == IExternalCrafter.State.ACCEPTED || job.state() == IExternalCrafter.State.ENDED;
	}

	/**
	 * Whether the system turned the request down.
	 */
	public boolean hasFailed() {
		return job != null && job.state() == IExternalCrafter.State.FAILED;
	}

	/**
	 * What the system needs to find the request again after a reload, or null when it cannot.
	 */
	@Nullable
	public String getReference() {
		return job == null ? savedReference : job.reference();
	}

	/**
	 * Notes that the request has ended and left nothing to send, and says for how many ticks that has
	 * been so.
	 */
	public long markEnded(long gameTime) {
		if (endedAt < 0) {
			endedAt = gameTime;
		}
		return gameTime - endedAt;
	}

	public void clearEnded() {
		endedAt = -1;
	}
}
