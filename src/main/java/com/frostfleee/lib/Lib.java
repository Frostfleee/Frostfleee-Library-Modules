package com.frostfleee.lib;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The library's id and log, safe to use on a client and on a dedicated server alike. */
public final class Lib {
	public static final String MOD_ID = "frostfleeelib";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private Lib() {
	}

	/**
	 * Whether a mod with this id is installed in this game (or on this server), on any loader: asked of Fabric's or
	 * Quilt's loader, or of NeoForge's or Forge's mod list, whichever is there.
	 */
	public static boolean isModLoaded(String id) {
		try {
			Class<?> loader = Class.forName("net.fabricmc.loader.api.FabricLoader");
			Object instance = loader.getMethod("getInstance").invoke(null);
			return (Boolean) loader.getMethod("isModLoaded", String.class).invoke(instance, id);
		} catch (ClassNotFoundException e) {
			// not Fabric or Quilt
		} catch (ReflectiveOperationException | RuntimeException e) {
			LOGGER.warn("Could not ask the loader whether {} is installed: {}", id, e.toString());
			return false;
		}
		for (String name : new String[] {"net.neoforged.fml.ModList", "net.minecraftforge.fml.ModList"}) {
			try {
				Class<?> list = Class.forName(name);
				java.lang.reflect.Method isLoaded = list.getMethod("isLoaded", String.class);
				// Forge 26 made the mod list static (no ModList.get()); NeoForge and Forge 1.21.x have the instance.
				Object instance = java.lang.reflect.Modifier.isStatic(isLoaded.getModifiers()) ? null : list.getMethod("get").invoke(null);
				return (Boolean) isLoaded.invoke(instance, id);
			} catch (ClassNotFoundException e) {
				// not this loader
			} catch (ReflectiveOperationException | RuntimeException e) {
				LOGGER.warn("Could not ask the loader whether {} is installed: {}", id, e.toString());
				return false;
			}
		}
		return false;
	}
}
