package com.frostfleee.lib.rig;

import com.frostfleee.lib.Lib;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every rig the library knows, read once from {@code frostfleeelib/rigs.json} inside the jar. A baby with a model of
 * its own (from Minecraft 1.21.5) has its own rig under the id followed by {@code #baby}.
 */
public final class RigBook {
	public static final String FILE = "/frostfleeelib/rigs.json";
	public static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
	private static volatile Map<String, Rig> rigs;

	/** Entities of other mods shaped like a player (Ragdoll Stuff's player corpse): they get the player's rig. */
	private static final java.util.Set<String> PLAYERS = java.util.concurrent.ConcurrentHashMap.newKeySet();

	static {
		PLAYERS.add("minecraft:player");
	}

	private RigBook() {
	}

	/** This entity has a player's shape: without its own rig it would be a body of a single box. */
	public static void shapedLikeAPlayer(String id) {
		PLAYERS.add(id);
	}

	/** The measured rig for the mob, the adult's for a baby that has none of its own, or null when there is none. */
	public static Rig find(String id, boolean baby) {
		Map<String, Rig> all = all();
		// A player cannot be summoned to be measured; a mannequin (Minecraft 1.21.9 and later) has the same model.
		if (PLAYERS.contains(id)) {
			id = all.containsKey("minecraft:mannequin") ? "minecraft:mannequin" : "minecraft:zombie";
		}
		Rig rig = baby ? all.get(id + "#baby") : null;
		return rig != null ? rig : all.get(id);
	}

	/**
	 * The measured rig, with knees and elbows (two parts to each arm and leg, hinged) when asked for and the mob has
	 * them, else the plain one.
	 */
	public static Rig find(String id, boolean baby, boolean knees) {
		if (knees) {
			String measured = PLAYERS.contains(id) ? (all().containsKey("minecraft:mannequin#knees") ? "minecraft:mannequin" : "minecraft:zombie") : id;
			Rig rig = find(measured + "#knees", baby);
			if (rig != null) {
				return rig;
			}
		}
		return find(id, baby);
	}

	public static Map<String, Rig> all() {
		Map<String, Rig> loaded = rigs;
		if (loaded == null) {
			loaded = load();
			rigs = loaded;
		}
		return loaded;
	}

	private static Map<String, Rig> load() {
		Map<String, Rig> out = new LinkedHashMap<>();
		try (InputStream in = RigBook.class.getResourceAsStream(FILE)) {
			if (in == null) {
				Lib.LOGGER.warn("No rigs in the library jar ({}): every mob gets a single box", FILE);
				return out;
			}
			try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
				List<Rig> list = GSON.fromJson(reader, new TypeToken<List<Rig>>() { }.getType());
				for (Rig rig : list) {
					out.put(rig.id(), rig);
				}
			}
		} catch (Exception e) {
			Lib.LOGGER.error("Could not read the rigs in {}", FILE, e);
		}
		return out;
	}
}
