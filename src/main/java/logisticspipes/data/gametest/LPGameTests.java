package logisticspipes.data.gametest;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;

import appeng.api.ids.AEConstants;

/**
 * Registers the GameTests that NeoForge does not find by itself. Test classes marked
 * {@code @GameTestHolder} are picked up from the mod's scan data; the AE2 tests are not marked, since
 * NeoForge would then load them whether AE2 is installed or not, and they are added here only when it
 * is. {@code AEConstants.MOD_ID} is a compile-time constant, so reading it loads nothing of AE2.
 *
 * <p>Run them with {@code ./gradlew runGameTestServer}; every test is built on
 * {@code data/logisticspipes/structure/test/platform_9x9.nbt}.</p>
 */
public final class LPGameTests {

    private LPGameTests() {
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(LPGameTests::onRegisterGameTests);
    }

    private static void onRegisterGameTests(RegisterGameTestsEvent event) {
        if (ModList.get().isLoaded(AEConstants.MOD_ID)) {
            event.register(AE2BridgeTests.class);
        }
    }
}
