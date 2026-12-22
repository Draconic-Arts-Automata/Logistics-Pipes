package logisticspipes.inventory;

/**
 * A request a system has taken on, looked up there every now and then to see whether it is still being
 * made: neither Applied Energistics 2 nor Refined Storage tells us when a job ends or is cancelled.
 */
public abstract class FollowedJob implements IExternalCrafter.Job {

    /**
     * How many polls, about one a tick, go by between two looks at the system: a look can go through
     * all of its jobs.
     */
    private static final int POLLS_PER_LOOK = 20;

    private int pollsLeft = POLLS_PER_LOOK;
    private IExternalCrafter.State state = IExternalCrafter.State.ACCEPTED;

    /**
     * Whether the system is still making it; true as well when the system cannot be asked right now.
     */
    protected abstract boolean isRunning();

    @Override
    public final IExternalCrafter.State poll() {
        if (--pollsLeft <= 0) {
            pollsLeft = POLLS_PER_LOOK;
            state = isRunning() ? IExternalCrafter.State.ACCEPTED : IExternalCrafter.State.ENDED;
        }
        return state;
    }

    @Override
    public final IExternalCrafter.State state() {
        return state;
    }

    /**
     * Does nothing: the system has taken it on, and keeps what it makes.
     */
    @Override
    public final void cancel() {
    }
}
