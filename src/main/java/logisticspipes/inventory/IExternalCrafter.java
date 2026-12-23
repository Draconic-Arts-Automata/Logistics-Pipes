package logisticspipes.inventory;

import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

import logisticspipes.utils.item.ItemIdentifier;

/**
 * An autocrafting system behind an inventory, such as an Applied Energistics 2 network behind an ME
 * Interface, that a provider can ask to make what it does not have. What it makes is expected to
 * show up in that same inventory, where the provider picks it up.
 */
public interface IExternalCrafter {

    /**
     * Everything the system knows how to make right now.
     */
    Set<ItemIdentifier> getCraftables();

    boolean canCraft(ItemIdentifier item);

    /**
     * Works out, without starting anything, how many of {@code amount} the system can make with
     * what it has now. Called on the server thread, while a request is being worked out.
     */
    Calculation calculate(ItemIdentifier item, int amount);

    /**
     * Asks the system to make {@code amount} of {@code item}. The answer may take a few ticks, so
     * the returned job has to be polled.
     */
    Job startCrafting(ItemIdentifier item, int amount);

    /**
     * Takes a request up again that the system had taken on before the world was saved.
     *
     * @param reference what {@link Job#reference} said of it
     */
    Job resumeCrafting(ItemIdentifier item, String reference);

    /**
     * The outcome of {@link #calculate}.
     *
     * @param craftable how many the system can make, at most the amount asked for
     * @param missing   what the system lacks to make the whole amount; empty when it can, or when
     *                  it did not say
     */
    record Calculation(int craftable, Map<ItemIdentifier, Integer> missing) {

        /**
         * The answer when the system could not be asked: assume it can, and let the job say.
         */
        public static Calculation assumeCraftable(int amount) {
            return new Calculation(amount, Map.of());
        }
    }

    /**
     * A request handed to the system.
     */
    interface Job {

        /**
         * Moves the request along and says where it stands. Called on the server thread.
         */
        State poll();

        /**
         * Where the request stood at the last {@link #poll}, without moving it along.
         */
        State state();

        /**
         * Withdraws the request if the system has not taken it on yet.
         */
        void cancel();

        /**
         * What {@link #resumeCrafting} needs to find the request again after a reload, or null when
         * it cannot be followed.
         */
        @Nullable
        default String reference() {
            return null;
        }
    }

    /**
     * A request whose outcome is already settled: turned down, or taken on by a system that gives no
     * way to follow it.
     */
    enum SettledJob implements Job {
        ACCEPTED(State.ACCEPTED),
        FAILED(State.FAILED);

        private final State state;

        SettledJob(State state) {
            this.state = state;
        }

        @Override
        public State poll() {
            return state;
        }

        @Override
        public State state() {
            return state;
        }

        @Override
        public void cancel() {
        }
    }

    enum State {
        /**
         * The system is still working out whether it can make it.
         */
        PENDING,
        /**
         * The system took the request on; the result will show up in the inventory.
         */
        ACCEPTED,
        /**
         * The system is no longer making it: it is done, or was cancelled, and the system does not
         * always say which. What was made is in the inventory, and nothing more will come.
         */
        ENDED,
        /**
         * The system cannot make it, for instance because ingredients are missing.
         */
        FAILED
    }
}
