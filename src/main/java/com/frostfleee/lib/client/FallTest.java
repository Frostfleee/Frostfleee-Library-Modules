package com.frostfleee.lib.client;

import com.frostfleee.lib.physics.Body;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;

/**
 * RAGDOLL_FALL=1 (with the self-test on): instead of the self-test, mobs die in the air and their bodies fall about 55
 * blocks onto rough stone (ridges and steps), at the 35 to 45 blocks a second the self-test's bodies that fall off its
 * stage reach. In the library gate's Fabric 26.1.x game of 2026-12-07 one of those, a skeleton, hit a hill under the stage
 * and was seen with an arm inside the stone, 3.3 blocks from its torso. Four rounds of 20 mobs, each round over its own
 * patch of ground; every body is followed each tick: the ticks it has a part inside a block, the longest run of them,
 * and whether it still has one when the round ends.
 */
final class FallTest {
	static final boolean ENABLED = System.getenv("RAGDOLL_FALL") != null;

	private static final String[] MOBS = {"skeleton", "zombie", "skeleton", "enderman", "horse"};
	private static final int ROUNDS = 4, ROUND_TICKS = 200, FIRST = 100, GROUND = 147, DROP = 204;
	private static int px, pz;
	private static final java.util.Map<PhysicsRagdoll, Track> TRACKS = new java.util.IdentityHashMap<>();
	private static int bodies, everInside, stuckAtEnd, longest;
	private static final StringBuilder STUCK = new StringBuilder();

	private static final class Track {
		final String name;
		final int round;
		int ticks, insideTicks, run, longestRun, firstInside = -1;
		double fastest;
		boolean broken;

		Track(String name, int round) {
			this.name = name;
			this.round = round;
		}
	}

	private FallTest() {
	}

	/** The west edge of a round's patch of ground: four patches side by side, 28 blocks apart. */
	private static int patchX(int round) {
		return px - 56 + round * 28;
	}

	static void step(Minecraft minecraft, MinecraftServer server, int inWorld) {
		if (inWorld == 1) {
			SelfTest.log("in world (fall run)");
		}
		if (inWorld == 60) {
			px = minecraft.player.getBlockX();
			pz = minecraft.player.getBlockZ();
			SelfTest.run(server, "gamerule doMobLoot false", "gamerule mob_drops false", "time set noon", "weather clear", "difficulty easy", "gamemode creative @a");
			// The player on a small floor high up, looking at the patches from the north.
			SelfTest.run(server, f("fill %d 210 %d %d 210 %d minecraft:stone", px - 2, pz - 12, px + 2, pz - 8), f("tp @p %d.5 211 %d.5 0 40", px, pz - 10));
			for (int round = 0; round < ROUNDS; round++) {
				build(server, patchX(round));
			}
		}
		for (int round = 0; round < ROUNDS; round++) {
			int start = FIRST + round * ROUND_TICKS;
			if (inWorld == start) {
				summon(server, patchX(round));
			} else if (inWorld == start + 3) {
				// Killed while they fall, a little: their bodies fall the rest of the way.
				SelfTest.run(server, f("kill @e[type=!minecraft:player,x=%d,y=%d,z=%d,dx=20,dy=20,dz=20]", patchX(round) - 2, DROP - 10, pz - 2));
			} else if (inWorld == start + 2) {
				name(minecraft, round);
			}
		}
		if (inWorld > FIRST) {
			follow(inWorld);
		}
		if (inWorld == FIRST + ROUNDS * ROUND_TICKS + 20) {
			for (Track track : TRACKS.values()) {
				end(track);
			}
			SelfTest.log(f("FALL RESULT: %d bodies, %d had a part inside a block, the longest %d ticks in a row, %d still inside at the end%s", bodies, everInside, longest,
					stuckAtEnd, STUCK.length() == 0 ? "" : ":" + STUCK));
			minecraft.stop();
		}
	}

	/** Rough stone 16 blocks square: a floor at GROUND, ridges along x of 0 to 4 blocks, steps along z across them. */
	private static void build(MinecraftServer server, int x0) {
		int z0 = pz;
		// Air around it first (in two fills: one fill changes at most 32768 blocks).
		int middle = (GROUND - 6 + DROP + 6) / 2;
		SelfTest.run(server, f("fill %d %d %d %d %d %d minecraft:air", x0 - 4, GROUND - 6, z0 - 4, x0 + 20, middle, z0 + 20),
				f("fill %d %d %d %d %d %d minecraft:air", x0 - 4, middle + 1, z0 - 4, x0 + 20, DROP + 6, z0 + 20),
				f("fill %d %d %d %d %d %d minecraft:stone", x0, GROUND - 4, z0, x0 + 16, GROUND, z0 + 16));
		for (int i = 0; i <= 16; i++) {
			int h = (i * 3) % 5;
			if (h > 0) {
				SelfTest.run(server, f("fill %d %d %d %d %d %d minecraft:stone", x0 + i, GROUND + 1, z0, x0 + i, GROUND + h, z0 + 16));
			}
		}
		for (int j = 0; j <= 16; j += 3) {
			SelfTest.run(server, f("fill %d %d %d %d %d %d minecraft:stone", x0, GROUND + 1, z0 + j, x0 + 16, GROUND + 1 + j % 4, z0 + j));
		}
	}

	/** 20 mobs in the air over the patch, 4 blocks apart, a quarter turn each from the last. */
	private static void summon(MinecraftServer server, int x0) {
		int n = 0;
		for (int a = 0; a < 5; a++) {
			for (int b = 0; b < 4; b++) {
				String mob = MOBS[n % MOBS.length];
				SelfTest.run(server, f("summon minecraft:%s %.2f %d %.2f {NoAI:1b,Rotation:[%df,0f]}", mob, x0 + 1.3 + a * 3.6, DROP, pz + 1.7 + b * 4.1, (n * 90) % 360));
				n++;
			}
		}
	}

	private static final java.util.Map<Integer, String> NAMES = new java.util.HashMap<>();

	private static void name(Minecraft minecraft, int round) {
		int x0 = patchX(round);
		for (net.minecraft.world.entity.Entity entity : minecraft.level.entitiesForRendering()) {
			if (entity instanceof net.minecraft.world.entity.LivingEntity && entity != minecraft.player && entity.getX() >= x0 - 2 && entity.getX() <= x0 + 20) {
				NAMES.putIfAbsent(entity.getId(), "r" + round + " " + EntityFilter.idOf(entity.getType()).replace("minecraft:", "") + " at "
						+ Math.round(entity.getX() - x0) + "," + Math.round(entity.getZ() - pz));
			}
		}
	}

	private static void follow(int inWorld) {
		for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
			if (!ragdoll.built() || ragdoll.failed) {
				continue;
			}
			String name = NAMES.get(ragdoll.entity.getId());
			if (name == null) {
				continue;
			}
			Track track = TRACKS.computeIfAbsent(ragdoll, r -> {
				bodies++;
				return new Track(name, Integer.parseInt(name.substring(1, name.indexOf(' '))));
			});
			int roundEnd = FIRST + (track.round + 1) * ROUND_TICKS;
			if (inWorld > roundEnd) {
				continue;
			}
			track.ticks++;
			for (Body b : ragdoll.bodies) {
				track.fastest = Math.max(track.fastest, Math.sqrt(b.vx * b.vx + b.vy * b.vy + b.vz * b.vz) * 20.0);
			}
			for (var joint : ragdoll.island.joints) {
				track.broken |= joint.broken;
			}
			int inside = ragdoll.partsInsideBlocks();
			if (inside > 0) {
				if (track.firstInside < 0) {
					track.firstInside = track.ticks;
					ragdoll.dumpOnce(track.name + " part inside a block at body tick " + track.ticks);
				}
				track.insideTicks++;
				track.run++;
				track.longestRun = Math.max(track.longestRun, track.run);
			} else {
				track.run = 0;
			}
			if (inWorld == roundEnd) {
				end(track);
			}
		}
	}

	private static final java.util.Set<Track> ENDED = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

	private static void end(Track track) {
		if (!ENDED.add(track)) {
			return;
		}
		if (track.insideTicks > 0) {
			everInside++;
			longest = Math.max(longest, track.longestRun);
			SelfTest.log(f("fall %s: a part inside a block %d of %d ticks (first at %d, at most %d in a row, %s at the end), fastest %.1f blocks a second, a joint broken %s",
					track.name, track.insideTicks, track.ticks, track.firstInside, track.longestRun, track.run > 0 ? "still" : "not", track.fastest, track.broken));
		}
		if (track.run > 0) {
			stuckAtEnd++;
			STUCK.append(' ').append(track.name).append(';');
		}
	}

	private static String f(String format, Object... args) {
		return String.format(java.util.Locale.ROOT, format, args);
	}
}
