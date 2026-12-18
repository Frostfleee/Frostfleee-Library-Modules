package com.frostfleee.lib.core;

import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Supplier;

/**
 * Ragdoll Deaths' settings where the death bodies are simulated, on either side: the one place a server that runs the
 * corpses (Ragdoll Stuff) reads them from, so every corpse follows Ragdoll Deaths' settings and never Ragdoll Stuff's
 * (those are for its living ragdolls).
 *
 * <p>In the game (single player too) they are Ragdoll Deaths' live settings, so a change on its settings screen applies
 * at once. On a dedicated server, where Ragdoll Deaths has no screen, they are read from the server's own
 * {@code config/ragdolldeaths.json}, written with the defaults the first time. Without Ragdoll Deaths they are the
 * defaults, switched off.
 */
public final class DeathSettings {
	private static final String FILE_NAME = "ragdolldeaths.json";
	private static final RagdollConfig OFF = off();

	private static volatile Supplier<RagdollConfig> live;
	private static volatile RagdollConfig fromFile;

	private DeathSettings() {
	}

	private static RagdollConfig off() {
		RagdollConfig config = RagdollConfig.defaults();
		config.enabled = false;
		return config;
	}

	/** Ragdoll Deaths in the game: the settings are its live ones from now on. */
	public static void follow(Supplier<RagdollConfig> settings) {
		live = settings;
	}

	/**
	 * A dedicated server with Ragdoll Deaths: reads {@code ragdolldeaths.json} from this folder (written with the defaults
	 * when it is missing). Returns a line for the log.
	 */
	public static String loadFile(Path configDirectory) {
		Path path = configDirectory.resolve(FILE_NAME);
		try {
			if (Files.notExists(path)) {
				RagdollConfig defaults = RagdollConfig.defaults();
				Files.createDirectories(configDirectory);
				Files.writeString(path, defaults.toJson());
				fromFile = defaults;
				return "Ragdoll Deaths' settings: " + path + " written with the defaults";
			}
			fromFile = RagdollConfig.parse(Files.readString(path));
			return "Ragdoll Deaths' settings read from " + path;
		} catch (IOException | JsonParseException e) {
			fromFile = RagdollConfig.defaults();
			return "Could not read " + path + ", using Ragdoll Deaths' defaults: " + e.getMessage();
		}
	}

	/** Whether Ragdoll Deaths' settings are here (in the game, or read on this server). */
	public static boolean available() {
		return live != null || fromFile != null;
	}

	/** The settings: live in the game, from the file on a dedicated server, the defaults switched off without either. */
	public static RagdollConfig get() {
		Supplier<RagdollConfig> settings = live;
		if (settings != null) {
			return settings.get();
		}
		RagdollConfig file = fromFile;
		return file != null ? file : OFF;
	}
}
