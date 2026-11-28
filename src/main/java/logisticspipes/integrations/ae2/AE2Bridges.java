package logisticspipes.integrations.ae2;

import logisticspipes.inventory.ExternalBridges;

/**
 * Sets up the bridge that lets AE2 networks ask Logistics Pipes networks for items. Only called once
 * AE2 is known to be loaded.
 */
public final class AE2Bridges {

    private AE2Bridges() {
    }

    public static void register() {
        ExternalBridges.register(AEBridge.FACTORY);
    }
}
