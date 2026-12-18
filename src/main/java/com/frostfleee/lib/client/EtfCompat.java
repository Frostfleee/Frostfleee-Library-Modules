package com.frostfleee.lib.client;

import java.lang.reflect.Method;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/**
 * Entity Texture Features (and the OptiFine random textures it reads from resource packs): a mob can show one of a
 * pack's variants of its texture ({@code zombie4.png} instead of {@code zombie.png}). ETF swaps the variant in where the
 * game asks for the mob's own texture; a hurt mob's or a body's painted copy (blood, lava burns) has a name of its own,
 * which ETF leaves alone, so the copy must be painted on the variant from the start, or the mob turns back into the
 * game's look when it is hurt or dies (Ragdoll Deaths GitHub issue 11).
 *
 * <p>Through ETF's public API, by reflection: ETF is not needed, and any failure leaves the game's texture.
 */
public final class EtfCompat {
	private static final String API = "traben.entity_texture_features.ETFApi";
	private static Method variantOf;
	private static boolean looked;
	/** For the self-test: how many times a body or a hurt mob was given a pack's variant instead of the game's texture. */
	public static long swapped;

	private EtfCompat() {
	}

	/** Whether Entity Texture Features is here with its variant texture API, once a body or a hurt mob was drawn (for the self-test). */
	public static boolean available() {
		return variantOf != null;
	}

	/** The texture this mob shows instead of {@code base} by a pack's variants, or {@code base}. */
	@SuppressWarnings("unchecked")
	public static <T> T variant(LivingEntity entity, T base) {
		if (entity == null || base == null) {
			return base;
		}
		Method method = find(base.getClass());
		if (method == null) {
			return base;
		}
		try {
			Object variant = method.invoke(null, entity, base);
			if (variant != null && base.getClass().isInstance(variant) && !variant.equals(base)) {
				swapped++;
				return (T) variant;
			}
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			variantOf = null;
			RagdollClient.LOGGER.warn("Entity Texture Features' variant textures could not be read; hurt mobs and bodies use the game's textures", e);
		}
		return base;
	}

	/** ETF's getCurrentETFVariantTextureOfEntity(Entity, texture id), or null without ETF. */
	private static Method find(Class<?> texture) {
		if (looked) {
			return variantOf;
		}
		looked = true;
		try {
			Class<?> api = Class.forName(API, false, EtfCompat.class.getClassLoader());
			for (Method method : api.getMethods()) {
				Class<?>[] parameters = method.getParameterTypes();
				if (method.getName().equals("getCurrentETFVariantTextureOfEntity") && parameters.length == 2 && parameters[0] == Entity.class
						&& parameters[1].isAssignableFrom(texture)) {
					variantOf = method;
					RagdollClient.LOGGER.info("Entity Texture Features found: hurt mobs and bodies keep their texture variants");
					break;
				}
			}
			if (variantOf == null) {
				RagdollClient.LOGGER.warn("Entity Texture Features found, but not its variant texture API; hurt mobs and bodies use the game's textures");
			}
		} catch (ClassNotFoundException | LinkageError e) {
			// No ETF.
		}
		return variantOf;
	}
}
