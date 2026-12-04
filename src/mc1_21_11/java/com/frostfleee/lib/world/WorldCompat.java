package com.frostfleee.lib.world;

import net.minecraft.world.level.Level;

/** The few server-side game calls that changed name between versions. This copy is for src/mc1_21_11. */
public final class WorldCompat {
	private WorldCompat() {
	}

	/** The lowest block height of the level. */
	public static int minY(Level level) {
		return level.getMinY();
	}

	/** The same as the client's Mobs, for the server's corpses (Mobs also names client classes, which a server lacks). */
	public static boolean isSnowGolem(net.minecraft.world.entity.Entity entity) {
		return entity instanceof net.minecraft.world.entity.animal.golem.SnowGolem;
	}

	public static boolean snowGolemHasPumpkin(net.minecraft.world.entity.Entity entity) {
		return entity instanceof net.minecraft.world.entity.animal.golem.SnowGolem golem && golem.hasPumpkin();
	}

	public static boolean isSkeleton(net.minecraft.world.entity.Entity entity) {
		return entity instanceof net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
	}
}
