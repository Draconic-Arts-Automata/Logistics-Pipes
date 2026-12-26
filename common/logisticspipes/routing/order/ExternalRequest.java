package logisticspipes.routing.order;

import java.util.function.Function;
import java.util.function.Supplier;
import javax.annotation.Nullable;

import logisticspipes.inventory.IExternalCrafter;
import logisticspipes.utils.item.ItemIdentifier;
import net.minecraft.SharedConstants;

/**
 * What a provider asked of an autocrafting system behind its inventory or tank, such as an Applied
 * Energistics 2 network, for one of its orders.
 */
public final class ExternalRequest {

	/**
	 * How long an order whose request is no longer being made waits for something to send before it fails:
	 * a moment, for a network that is just being put together again.
	 */
	private static final int ENDED_PATIENCE_TICKS = 5 * SharedConstants.TICKS_PER_SECOND;

	/**
	 * The request handed to the system; null after a reload, until the provider takes the order
	 * back.
	 */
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

	public ExternalRequest(IExternalCrafter.Job job) {
		this.job = job;
		this.acceptedBeforeSave = false;
		this.savedReference = null;
	}

	/**
	 * A request read back from the saved world.
	 */
	ExternalRequest(boolean acceptedBeforeSave, @Nullable String savedReference) {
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
	 * Withdraws the request if the system has not taken it on yet.
	 */
	public void cancel() {
		if (job != null) {
			job.cancel();
		}
	}

	/**
	 * The request in the system. One read back from the saved world has none yet: when the system had
	 * taken it on, it is looked up there, since the system saves its jobs too; otherwise it is handed to
	 * the system again once that is ready, or failed when it does not come back.
	 *
	 * @param crafterFor finds the system that can make something
	 * @param anyCrafter finds any system there is: a pattern may be gone since, and the system still be
	 *                   making this one
	 * @param givenUp    whether the system has had time enough to come back
	 * @return the request, or null while the order has to wait for the system
	 */
	@Nullable
	public IExternalCrafter.Job findJob(ItemIdentifier item, int amount,
			Function<ItemIdentifier, IExternalCrafter> crafterFor, Supplier<IExternalCrafter> anyCrafter,
			boolean givenUp) {
		if (job != null) {
			return job;
		}
		if (acceptedBeforeSave && savedReference == null) {
			job = IExternalCrafter.SettledJob.ACCEPTED;
			return job;
		}
		IExternalCrafter crafter = crafterFor.apply(item);
		if (acceptedBeforeSave) {
			if (crafter == null) {
				crafter = anyCrafter.get();
			}
			if (crafter != null) {
				job = crafter.resumeCrafting(item, savedReference);
			}
		} else if (crafter != null) {
			job = crafter.startCrafting(item, amount);
		} else if (givenUp) {
			job = IExternalCrafter.SettledJob.FAILED;
		}
		return job;
	}

	/**
	 * Whether nothing more will come for the order: the system is no longer making it, because it was
	 * cancelled there or because someone else took the result, and there has been nothing to send for a
	 * while.
	 */
	public boolean hasRunDry(IExternalCrafter.State state, boolean nothingToSend, long gameTime) {
		if (state != IExternalCrafter.State.ENDED || !nothingToSend) {
			endedAt = -1;
			return false;
		}
		if (endedAt < 0) {
			endedAt = gameTime;
		}
		return gameTime - endedAt >= ENDED_PATIENCE_TICKS;
	}
}
