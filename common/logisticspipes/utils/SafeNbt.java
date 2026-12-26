package logisticspipes.utils;

import java.util.function.Supplier;

import logisticspipes.LogisticsPipes;

/**
 * Loads and saves a block in parts that cannot take each other down.
 *
 * <p>Minecraft throws a block entity away when loading or saving it fails, with everything in it. One
 * item another mod no longer understands is no reason for that: the part it is in is skipped and logged,
 * and all the others are kept.</p>
 */
public final class SafeNbt {

	private SafeNbt() {}

	/**
	 * @param what names the part and where it is, for the log
	 */
	public static void part(Supplier<String> what, Runnable part) {
		try {
			part.run();
		} catch (RuntimeException | LinkageError e) {
			LogisticsPipes.LOG.error("Could not load or save {}; everything else is kept", what.get(), e);
		}
	}
}
