package com.frostfleee.lib.client;

import com.frostfleee.lib.core.RagdollConfig;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class ConfigStore {
	// The settings belong to Ragdoll Deaths, which turns the death ragdolls on; the file keeps its name.
	private static final String FILE_NAME = "ragdolldeaths.json";

	/** The settings while no mod has turned the death ragdolls on: the defaults, switched off. */
	private static final RagdollConfig OFF = off();

	private static volatile RagdollConfig current = OFF;
	private static Path directory;

	private ConfigStore() {
	}

	/** Turns the death ragdolls on, with their settings file in this folder, and loads it. */
	static void enable(Path configDirectory) {
		directory = configDirectory;
		load();
	}

	/** Whether a mod has turned the death ragdolls on. */
	public static boolean enabled() {
		return directory != null;
	}

	private static RagdollConfig off() {
		RagdollConfig config = RagdollConfig.defaults();
		config.enabled = false;
		return config;
	}

	public static RagdollConfig get() {
		return current;
	}

	public static void load() {
		if (directory == null) {
			return;
		}
		if (SelfTest.ENABLED) {
			RagdollClient.LOGGER.info("SELFTEST settings loaded from the file (on {})", Thread.currentThread().getName());
		}
		Path path = path();
		if (Files.notExists(path)) {
			current = RagdollConfig.defaults();
			write(path, current);
			return;
		}

		try {
			current = RagdollConfig.parse(Files.readString(path));
			write(path, current);
		} catch (IOException | JsonParseException e) {
			RagdollClient.LOGGER.warn("Could not read {}, using defaults until it is fixed: {}", path, e.getMessage());
			current = RagdollConfig.defaults();
		}
	}

	/** Applies new settings immediately and writes them to disk. */
	public static void save(RagdollConfig config) {
		if (directory == null) {
			return;
		}
		current = config.sanitize();
		write(path(), current);
	}

	private static Path path() {
		return directory.resolve(FILE_NAME);
	}

	private static void write(Path path, RagdollConfig config) {
		try {
			Files.createDirectories(path.getParent());
			Files.writeString(path, config.toJson());
		} catch (IOException e) {
			RagdollClient.LOGGER.warn("Could not write {}: {}", path, e.getMessage());
		}
	}
}
