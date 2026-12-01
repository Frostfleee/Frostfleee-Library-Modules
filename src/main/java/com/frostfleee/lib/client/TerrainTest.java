package com.frostfleee.lib.client;

import com.frostfleee.lib.physics.Body;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;

/**
 * RAGDOLL_TERRAIN=1 (with the self-test on): instead of the self-test, creepers die against terrain (Ragdoll Deaths GitHub
 * issue 4: "creepers next to terrain break weirdly"). Six setups side by side, each with a creeper touching it: a wall,
 * an inside corner, a staircase, a slab floor ending at the stage, a fence, and a one-block pillar the creeper stands on.
 * The first row is killed with no blow, the second by a hit from the player that throws it into its setup. Every body is
 * followed each tick: parts inside blocks, the biggest jump a part makes in one tick, how fast its parts still move at
 * the end, and how far its parts get from its torso.
 */
final class TerrainTest {
	static final boolean ENABLED = System.getenv("RAGDOLL_TERRAIN") != null;
	/** RAGDOLL_TERRAIN_MOB=cow: the same scene with another mob, to compare. */
	private static final String MOB = System.getenv("RAGDOLL_TERRAIN_MOB") == null ? "creeper" : System.getenv("RAGDOLL_TERRAIN_MOB");

	private static final String[] SETUPS = {"wall", "corner", "stairs", "slab", "fence", "pillar"};
	private static int px, pz;
	/** Per creeper entity id: its setup and row ("wall/kill"). */
	private static final java.util.Map<Integer, String> NAMES = new java.util.HashMap<>();
	private static final java.util.Map<PhysicsRagdoll, Track> TRACKS = new java.util.IdentityHashMap<>();

	private static final class Track {
		final String name;
		int ticks;
		int maxInside;
		double maxJump;
		int jumps;
		double endSpeed;
		double maxSpan;
		double startSpan = -1.0;
		double[] last;
		final java.util.Map<String, Double> swing = new java.util.TreeMap<>();
		final java.util.Map<String, Double> endSwing = new java.util.TreeMap<>();
		double maxGap;
		final java.util.Set<String> insideParts = new java.util.TreeSet<>();

		Track(String name) {
			this.name = name;
		}
	}

	private TerrainTest() {
	}

	static void step(Minecraft minecraft, MinecraftServer server, int inWorld) {
		switch (inWorld) {
			case 1 -> SelfTest.log("in world (terrain run)");
			case 60 -> {
				px = minecraft.player.getBlockX();
				pz = minecraft.player.getBlockZ();
				SelfTest.run(server, "gamerule doMobLoot false", "gamerule mob_drops false", "time set noon", "weather clear", "difficulty easy", "gamemode creative @a");
				SelfTest.run(server, String.format(java.util.Locale.ROOT, "fill %d 200 %d %d 200 %d minecraft:stone", px - 16, pz - 16, px + 16, pz + 34),
						String.format(java.util.Locale.ROOT, "fill %d 201 %d %d 206 %d minecraft:air", px - 16, pz - 16, px + 16, pz + 34),
						String.format(java.util.Locale.ROOT, "tp @p %d.5 201 %d.5 180 15", px, pz + 2));
				build(server, -1, pz - 6);
			}
			case 90 -> summonRow(server, pz - 6, -1);
			case 120 -> {
				SelfTest.run(server, String.format(java.util.Locale.ROOT, "kill @e[type=minecraft:" + MOB + ",x=%d,y=201,z=%d,distance=..12]", px, pz - 6));
			}
			case 123, 126, 129, 133, 138, 145, 160, 200 -> {
				Compat.screenshot();
				SelfTest.log("screenshot taken");
			}
			case 330 -> {
				report("kill");
				build(server, 1, pz + 22);
				SelfTest.run(server, String.format(java.util.Locale.ROOT, "tp @p %d.5 201 %d.5 0 15", px, pz + 14));
			}
			case 360 -> summonRow(server, pz + 22, 1);
			case 390 -> {
				for (int i = 0; i < SETUPS.length; i++) {
					SelfTest.run(server, String.format(java.util.Locale.ROOT, "damage @e[type=minecraft:" + MOB + ",x=%.1f,y=201,z=%.1f,distance=..1.5,limit=1] 100 minecraft:player_attack by @p",
							setupX(i) + 0.5, pz + 22.5));
				}
			}
			case 393, 396, 399, 403, 408, 415, 430, 470 -> {
				Compat.screenshot();
				SelfTest.log("screenshot taken");
			}
			case 600 -> {
				report("hit");
				SelfTest.log("TERRAIN RESULT done");
				minecraft.stop();
			}
			default -> {
			}
		}
		if (inWorld == 119 || inWorld == 389) {
			// Which creeper is which, by where it stands.
			boolean north = inWorld == 119;
			for (net.minecraft.world.entity.Entity entity : minecraft.level.entitiesForRendering()) {
				if (!EntityFilter.idOf(entity.getType()).equals("minecraft:" + MOB)) {
					continue;
				}
				int rowZ = north ? pz - 6 : pz + 22;
				if (Math.abs(entity.getZ() - (rowZ + 0.5)) > 1.5) {
					continue;
				}
				for (int i = 0; i < SETUPS.length; i++) {
					if (Math.abs(entity.getX() - (setupX(i) + 0.5)) < 1.5) {
						NAMES.put(entity.getId(), SETUPS[i] + (north ? "/kill" : "/hit"));
					}
				}
			}
		}
		if ((inWorld > 120 && inWorld < 330) || inWorld > 390) {
			follow();
		}
	}

	private static int setupX(int i) {
		return px - 10 + i * 4;
	}

	/** Builds the six setups in a row at z, each on the far side of its creeper (dz -1: north of it, 1: south). */
	private static void build(MinecraftServer server, int dz, int z) {
		int back = z + dz;
		for (int i = 0; i < SETUPS.length; i++) {
			int x = setupX(i);
			String facing = dz < 0 ? "south" : "north";
			String[] commands = switch (SETUPS[i]) {
				case "wall" -> new String[] {f("fill %d 201 %d %d 203 %d minecraft:stone", x - 1, back, x + 1, back)};
				case "corner" -> new String[] {f("fill %d 201 %d %d 203 %d minecraft:stone", x - 1, back, x + 1, back),
						f("fill %d 201 %d %d 203 %d minecraft:stone", x + 1, z, x + 1, back)};
				case "stairs" -> new String[] {f("fill %d 201 %d %d 201 %d minecraft:stone_stairs[facing=%s]", x - 1, back, x + 1, back, dz < 0 ? "north" : "south"),
						f("fill %d 202 %d %d 202 %d minecraft:stone_stairs[facing=%s]", x - 1, back + dz, x + 1, back + dz, dz < 0 ? "north" : "south"),
						f("fill %d 201 %d %d 201 %d minecraft:stone", x - 1, back + dz, x + 1, back + dz)};
				case "slab" -> new String[] {f("fill %d 201 %d %d 201 %d minecraft:stone_slab[type=bottom]", x - 1, z, x + 1, back)};
				case "fence" -> new String[] {f("fill %d 201 %d %d 201 %d minecraft:oak_fence", x - 1, back, x + 1, back)};
				case "pillar" -> new String[] {f("setblock %d 201 %d minecraft:stone", x, z)};
				default -> new String[0];
			};
			SelfTest.run(server, commands);
			SelfTest.log("setup " + SETUPS[i] + " at " + x + " " + z + " facing " + facing);
		}
	}

	/**
	 * Each creeper with its hitbox touching its setup (0.31 from the face, the hitbox being 0.6 wide): where a mob walking
	 * into a wall stops. dz is the side its setup is on (-1 north, 1 south).
	 */
	private static void summonRow(MinecraftServer server, int z, int dz) {
		double flushZ = dz < 0 ? z + 0.31 : z + 0.69;
		for (int i = 0; i < SETUPS.length; i++) {
			double x = setupX(i) + 0.5, cz = flushZ, y = 201.0;
			switch (SETUPS[i]) {
				case "slab" -> {
					y = 201.5;
					cz = z + 0.5;
				}
				case "pillar" -> {
					y = 202.0;
					cz = z + 0.5;
				}
				case "corner" -> x = setupX(i) + 0.69;
				default -> {
				}
			}
			SelfTest.run(server, f("summon minecraft:" + MOB + " %.2f %.1f %.2f {NoAI:1b}", x, y, cz));
		}
	}

	private static String f(String format, Object... args) {
		return String.format(java.util.Locale.ROOT, format, args);
	}

	private static void follow() {
		for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
			if (!ragdoll.built()) {
				continue;
			}
			String name = NAMES.get(ragdoll.entity.getId());
			if (name == null) {
				continue;
			}
			Track track = TRACKS.computeIfAbsent(ragdoll, r -> new Track(name));
			track.ticks++;
			Body torso = ragdoll.bodies[ragdoll.torso];
			double span = 0.0;
			double[] now = new double[ragdoll.bodies.length * 3];
			double speed = 0.0;
			for (int k = 0; k < ragdoll.bodies.length; k++) {
				Body b = ragdoll.bodies[k];
				now[k * 3] = b.x;
				now[k * 3 + 1] = b.y;
				now[k * 3 + 2] = b.z;
				span = Math.max(span, Math.sqrt((b.x - torso.x) * (b.x - torso.x) + (b.y - torso.y) * (b.y - torso.y) + (b.z - torso.z) * (b.z - torso.z)));
				speed = Math.max(speed, Math.sqrt(b.vx * b.vx + b.vy * b.vy + b.vz * b.vz));
				if (track.last != null && track.ticks > 3) {
					double dx = b.x - track.last[k * 3], dy = b.y - track.last[k * 3 + 1], dz = b.z - track.last[k * 3 + 2];
					double jump = Math.sqrt(dx * dx + dy * dy + dz * dz);
					track.maxJump = Math.max(track.maxJump, jump);
					if (jump > 0.5) {
						track.jumps++;
					}
				}
			}
			if (track.startSpan < 0.0) {
				track.startSpan = span;
			}
			track.maxSpan = Math.max(track.maxSpan, span);
			if (track.ticks > 3) {
				track.maxInside = Math.max(track.maxInside, ragdoll.partsInsideBlocks());
				for (int k = 0; k < ragdoll.bodies.length; k++) {
					if (inside(ragdoll, ragdoll.bodies[k])) {
						if (track.insideParts.isEmpty()) {
							ragdoll.dumpOnce(track.name + " part " + k + " inside a block at body tick " + track.ticks);
						}
						track.insideParts.add(k + ":" + role(ragdoll, k));
					}
				}
			}
			java.util.List<Body> list = java.util.Arrays.asList(ragdoll.bodies);
			for (var joint : ragdoll.island.joints) {
				String key = role(ragdoll, list.indexOf(joint.b)) + list.indexOf(joint.b);
				track.swing.merge(key, Math.toDegrees(joint.swingAngle()), Math::max);
				track.endSwing.put(key, Math.toDegrees(joint.swingAngle()));
				track.maxGap = Math.max(track.maxGap, joint.separation());
			}
			// the speed once it should lie still (a body lasts about 100 ticks here; from tick 60 on counts)
			if (track.ticks > 60) {
				track.endSpeed = Math.max(track.endSpeed, speed);
			}
			track.last = now;
		}
	}

	private static String role(PhysicsRagdoll ragdoll, int k) {
		return ragdoll.roles != null && k >= 0 && k < ragdoll.roles.length ? ragdoll.roles[k].name() : "?";
	}

	private static boolean inside(PhysicsRagdoll ragdoll, Body b) {
		var level = ragdoll.entity.level();
		var pos = net.minecraft.core.BlockPos.containing(b.x, b.y, b.z);
		var shape = level.getBlockState(pos).getCollisionShape(level, pos);
		for (var box : shape.toAabbs()) {
			if (box.deflate(0.03).contains(b.x - pos.getX(), b.y - pos.getY(), b.z - pos.getZ())) {
				return true;
			}
		}
		return false;
	}

	private static void report(String row) {
		for (Track track : TRACKS.values()) {
			if (!track.name.endsWith("/" + row)) {
				continue;
			}
			SelfTest.log(String.format(java.util.Locale.ROOT, "terrain %s: %d ticks, most parts inside blocks %d, biggest jump %.2f (%d over 0.5), speed at the end %.2f, span %.2f -> at most %.2f",
					track.name, track.ticks, track.maxInside, track.maxJump, track.jumps, track.endSpeed, track.startSpan, track.maxSpan)
					+ String.format(java.util.Locale.ROOT, ", joint gap at most %.3f, parts inside %s, most swing (degrees) ", track.maxGap, track.insideParts)
					+ track.swing.entrySet().stream().map(e -> e.getKey() + " " + Math.round(e.getValue()) + "/" + Math.round(track.endSwing.get(e.getKey())))
							.collect(java.util.stream.Collectors.joining(", ")));
		}
		for (String setup : SETUPS) {
			String name = setup + "/" + row;
			if (TRACKS.values().stream().noneMatch(t -> t.name.equals(name))) {
				SelfTest.log("terrain " + name + ": no body");
			}
		}
	}
}
