package logisticspipes.integrations.refinedstorage;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import com.refinedmods.refinedstorage.api.autocrafting.calculation.CancellationToken;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskId;
import com.refinedmods.refinedstorage.api.network.autocrafting.AutocraftingNetworkComponent;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.common.support.resource.ItemResource;

import logisticspipes.LogisticsPipes;
import logisticspipes.inventory.FollowedJob;
import logisticspipes.inventory.IExternalCrafter;
import logisticspipes.utils.item.ItemIdentifier;

/**
 * Hands requests to the autocrafting of a Refined Storage network, found through an Interface.
 *
 * <p>Like {@code AECrafter} for AE2: the task is started the way a player's request from a Grid is,
 * the network puts the result in its storage, and the provider facing the Interface picks it up.</p>
 *
 * <p>RS works out how many it can make on its own threads; a request waits a short while for the
 * answer and otherwise assumes it can, leaving the task to say otherwise when it is started.</p>
 */
final class RSCrafter implements IExternalCrafter {

    /**
     * The longest a request waits on the server thread for RS to say how many it can make.
     */
    private static final long ANSWER_MILLIS = 250;

    private final AutocraftingNetworkComponent autocrafting;
    /**
     * Finds the autocrafting behind the same Interface again, null while there is none: a network is
     * replaced by another whenever it is split or joined, and a task outlives that.
     */
    private final Supplier<AutocraftingNetworkComponent> current;

    RSCrafter(AutocraftingNetworkComponent autocrafting, Supplier<AutocraftingNetworkComponent> current) {
        this.autocrafting = autocrafting;
        this.current = current;
    }

    private static ResourceKey keyOf(ItemIdentifier item) {
        return ItemResource.ofItemStack(item.makeNormalStack(1));
    }

    @Override
    public Set<ItemIdentifier> getCraftables() {
        Set<ItemIdentifier> result = new HashSet<>();
        for (ResourceKey key : autocrafting.getOutputs()) {
            if (key instanceof ItemResource item) {
                result.add(ItemIdentifier.get(item.toItemStack()));
            }
        }
        return result;
    }

    @Override
    public boolean canCraft(ItemIdentifier item) {
        return autocrafting.getOutputs().contains(keyOf(item));
    }

    @Override
    public Calculation calculate(ItemIdentifier item, int amount) {
        if (amount <= 0 || !canCraft(item)) {
            return new Calculation(0, Map.of());
        }
        try {
            long max = autocrafting.getMaxAmount(keyOf(item), CancellationToken.NONE)
                .get(ANSWER_MILLIS, TimeUnit.MILLISECONDS);
            return new Calculation((int) Math.min(Math.max(max, 0), amount), Map.of());
        } catch (Exception e) {
            // Too slow, or the calculation broke: let the task say.
            return Calculation.assumeCraftable(amount);
        }
    }

    /**
     * Starts a task for the whole amount, or none at all.
     *
     * <p>Not with {@code ensureTask}, which Refined Storage has for devices that keep a stock up: it
     * counts what is being crafted already, for anyone, towards the amount, and settles for less when
     * ingredients are short. The order would then wait for items nobody is making.</p>
     */
    @Override
    public Job startCrafting(ItemIdentifier item, int amount) {
        if (amount <= 0) {
            return SettledJob.FAILED;
        }
        try {
            // Empty when ingredients are missing. No notification: that is for a player's own requests.
            var started = autocrafting.startTask(keyOf(item), amount, RSNetworks.ACTOR, false,
                CancellationToken.NONE);
            return started.isPresent() ? new TaskJob(started.get(), current) : SettledJob.FAILED;
        } catch (RuntimeException e) {
            LogisticsPipes.LOG.warn("Refined Storage could not start crafting {} x{}", item, amount, e);
            return SettledJob.FAILED;
        }
    }

    /**
     * Refined Storage saves its tasks, id and all, with the Autocrafter that runs them.
     */
    @Override
    public Job resumeCrafting(ItemIdentifier item, String reference) {
        try {
            return new TaskJob(new TaskId(UUID.fromString(reference)), current);
        } catch (IllegalArgumentException e) {
            return SettledJob.ACCEPTED;
        }
    }

    /**
     * A task of the network. It is gone from the network's list once it is done, and once it is
     * cancelled and has put its ingredients back.
     */
    private static final class TaskJob extends FollowedJob {

        private final TaskId id;
        private final Supplier<AutocraftingNetworkComponent> current;

        private TaskJob(TaskId id, Supplier<AutocraftingNetworkComponent> current) {
            this.id = id;
            this.current = current;
        }

        @Override
        protected boolean isRunning() {
            AutocraftingNetworkComponent autocrafting = current.get();
            return autocrafting == null
                || autocrafting.getStatuses().stream().anyMatch(status -> status.info().id().equals(id));
        }

        @Override
        public String reference() {
            return id.id().toString();
        }
    }
}
