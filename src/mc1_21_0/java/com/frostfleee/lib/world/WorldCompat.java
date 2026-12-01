package com.frostfleee.lib.world;

import net.minecraft.world.level.Level;

/** The few server-side game calls that changed name between versions. This copy is for src/mc1_21_0. */
public final class WorldCompat {
	private WorldCompat() {
	}

	/** The lowest block height of the level. */
	public static int minY(Level level) {
		return level.getMinBuildHeight();
	}
}
