package com.frostfleee.lib.client;

import java.nio.file.Path;
import java.util.function.Function;
import net.minecraft.client.gui.screens.Screen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The library's client startup. Each loader's entrypoint calls {@link #init()}, then forwards its client events to
 * RagdollTracker.
 *
 * <p>The client death ragdolls stay off until a mod turns them on with {@link #enableDeathRagdolls}: Ragdoll Deaths
 * does, while a mod that only uses the physics leaves them off, and the game keeps its own deaths.
 */
public final class RagdollClient {
	public static final String MOD_ID = com.frostfleee.lib.Lib.MOD_ID;
	public static final Logger LOGGER = com.frostfleee.lib.Lib.LOGGER;

	/** Makes the settings screen of the mod that turned the death ragdolls on, for the self-test; null if it has none. */
	static Function<Screen, Screen> settingsScreen;

	private RagdollClient() {
	}

	public static void init() {
		EmfCompat.init();
		// The library's own self-test runs the death ragdolls without Ragdoll Deaths.
		if ((SelfTest.ENABLED || RigDump.ENABLED) && !ConfigStore.enabled()) {
			enableDeathRagdolls(Path.of("config"), null);
		}
	}

	/**
	 * Turns on the client death ragdolls, with their settings kept in {@code ragdolldeaths.json} in the given folder.
	 *
	 * @param settings makes the settings screen over a parent screen, or null if the mod has none
	 */
	public static void enableDeathRagdolls(Path configDirectory, Function<Screen, Screen> settings) {
		if (settings != null) {
			settingsScreen = settings;
		}
		ConfigStore.enable(configDirectory);
		// The corpses a server in this game runs (Ragdoll Stuff, single player) follow these same live settings.
		com.frostfleee.lib.core.DeathSettings.follow(ConfigStore::get);
	}

	/** Called when the client switches to another level, or leaves one. */
	public static void onLevelChange() {
		RagdollTracker.INSTANCE.clear();
		BodyHandling.reset();
		ConfigStore.load();
	}
}
