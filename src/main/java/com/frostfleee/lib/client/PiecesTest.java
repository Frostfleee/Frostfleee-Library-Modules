package com.frostfleee.lib.client;

import com.frostfleee.lib.physics.Body;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.phys.Vec3;

/**
 * Part of the self-test (SelfTest holds its clock at one step while this runs): bodies that came apart are handled piece
 * by piece. A zombie killed with Dismemberment on, a skeleton, a blaze and a breeze: the zombie's torso is carried away by
 * hand and the others' are put far off; then each remaining piece is looked at, held and lifted with the mouse buttons as
 * the game presses them. Only that piece may be outlined and only it may move. One bone sinks in lava alone, and at the
 * end of their time every piece leaves a puff of its own.
 */
final class PiecesTest {
	private static final String[] KINDS = {"zombie", "skeleton", "blaze", "breeze"};
	/** How many pieces each comes apart into, a resource pack's model (Entity Model Features) of it too. */
	private static final int[] PIECES = {6, 6, 13, 4};
	/** Ticks the whole of it may take, and one wait (a command to land, a body to be drawn). */
	private static final int MOST_TICKS = 2400, MOST_WAIT = 100;
	/** How far away the torsos are put, or carried, in blocks. */
	private static final double FAR = 40.0, CARRY = 12.0;

	/** For each body (by its entity id), how many puffs it has left; counted in self-test runs only. */
	static final Map<Integer, Integer> PUFFS = new HashMap<>();

	private static boolean done;
	/** What went wrong, for the result line; empty when everything was right. */
	static final List<String> wrong = new ArrayList<>();
	static String report = "not run";

	private static int ticks, stage, inStage;
	private static double x, y, z, homeX, homeY, homeZ;
	private static final PhysicsRagdoll[] bodies = new PhysicsRagdoll[KINDS.length];
	private static final List<int[]> todo = new ArrayList<>();
	private static int at, held, sunkBone = -1;
	private static double[][] before;
	/** Where the parts were a tick ago, and for how many ticks no other piece of the body has moved. */
	private static double[][] lastTick;
	private static int stillFor;
	/** How long they must lie still before a piece is taken hold of, and how far they may then move, in blocks. */
	private static final int STILL_TICKS = 10;
	private static final double MAY_MOVE = 0.05;
	private static double[] hover;
	private static final Map<Integer, Integer> expected = new HashMap<>();

	private PiecesTest() {
	}

	static boolean passed() {
		return done && wrong.isEmpty();
	}

	private static void next(int to) {
		stage = to;
		inStage = 0;
	}

	private static void fail(String what) {
		wrong.add(what);
		SelfTest.log("pieces: WRONG: " + what);
	}

	/** Every client tick, also those on which the test waits for the server: the player hovers where they were put. */
	static void keepInPlace(Minecraft minecraft) {
		if (hover != null) {
			minecraft.player.setPos(hover[0], hover[1], hover[2]);
			minecraft.player.setDeltaMovement(Vec3.ZERO);
		}
	}

	/** Once a client tick until it returns true. */
	static boolean tick(Minecraft minecraft, MinecraftServer server) {
		if (done) {
			return true;
		}
		if (++ticks > MOST_TICKS) {
			fail("took too long, at stage " + stage + " piece " + at);
			return finish(minecraft, server);
		}
		inStage++;
		if (stage == 1 || stage == 2) {
			// All of them in view: a body is built on the first frame its mob is drawn dying.
			SelfTest.face(minecraft, x, y + 0.5, z + 12.0);
		}
		switch (stage) {
			case 0 -> {
				homeX = minecraft.player.getX();
				homeY = minecraft.player.getY();
				homeZ = minecraft.player.getZ();
				x = Math.floor(homeX) + 0.5;
				y = 270.0;
				z = Math.floor(homeZ) + 0.5;
				SelfTest.tune(c -> c.dismemberment = true);
				SelfTest.tune(c -> c.lavaSink = true);
				SelfTest.tune(c -> c.bodyLifetimeTicks = 12000);
				SelfTest.run(server, String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", block(x) - 14, 269, block(z) - 4, block(x) + 14, 269, block(z) + 14),
						// A walled block of lava at one corner.
						String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", block(x) + 11, 270, block(z) + 9, block(x) + 13, 270, block(z) + 11),
						String.format(Locale.ROOT, "setblock %d %d %d minecraft:lava", block(x) + 12, 270, block(z) + 10));
				SelfTest.jump(minecraft, server, x, y, z);
				next(1);
			}
			case 1 -> {
				if (inStage == 10) {
					for (int i = 0; i < KINDS.length; i++) {
						SelfTest.run(server, String.format(Locale.ROOT, "summon minecraft:%s %.1f %.1f %.1f {NoAI:1b,Tags:[\"pieces\"]}", KINDS[i], x - 9.0 + i * 6.0, y, z + 12.0));
					}
				} else if (inStage == 25) {
					SelfTest.run(server, "kill @e[tag=pieces]");
					next(2);
				}
			}
			case 2 -> {
				find();
				boolean all = true;
				for (PhysicsRagdoll ragdoll : bodies) {
					all &= ragdoll != null && ragdoll.island.apart();
				}
				// Long enough for the skeleton to land and break, and for the pieces to lie still.
				if (all && inStage > 60 || inStage > 200) {
					for (int i = 0; i < KINDS.length; i++) {
						if (i == 0 && bodies[i] == null) {
							SelfTest.log("pieces: the bodies here: " + PhysicsHost.INSTANCE.ragdolls().stream().map(r -> EntityFilter.idOf(r.entity.getType()) + " at " + r.entity.position()
									+ " built " + r.built() + " failed " + r.failed + " remote " + (r.remote != null)).toList() + "; the player at " + minecraft.player.position() + ", the mobs near "
									+ minecraft.level.getEntities(minecraft.player, minecraft.player.getBoundingBox().inflate(40.0)).stream().map(m -> m.getType().toShortString() + " at " + m.position()).toList());
						}
						if (bodies[i] == null || !bodies[i].island.apart()) {
							fail("the " + KINDS[i] + (bodies[i] == null ? " has no body" : " did not come apart"));
						} else if (java.util.Arrays.stream(bodies[i].island.groups()).distinct().count() != PIECES[i]) {
							fail("the " + KINDS[i] + " came apart into " + java.util.Arrays.stream(bodies[i].island.groups()).distinct().count() + " pieces, not " + PIECES[i]);
						}
					}
					if (!wrong.isEmpty()) {
						return finish(minecraft, server);
					}
					layOut();
					next(3);
				}
			}
			case 3 -> {
				if (inStage == 40) {
					// The zombie's torso, taken hold of by hand.
					todo.add(new int[] {0, bodies[0].torso});
					aimAt(minecraft, bodies[0], bodies[0].torso);
					next(4);
				}
			}
			// Looking at a piece until it is the target and outlined.
			case 4 -> {
				PhysicsRagdoll ragdoll = bodies[todo.get(at)[0]];
				int piece = todo.get(at)[1];
				aimAt(minecraft, ragdoll, piece);
				int[] groups = ragdoll.island.groups();
				boolean aimed = BodyHandling.target() == ragdoll.entity.getId() && BodyHandling.targetPart() >= 0 && groups[BodyHandling.targetPart()] == piece;
				if (inStage == 4) {
					BodyOutline.outlinedPieces.clear();
				}
				// The piece let go before this one tumbles for a while after it lands (half a second on, one still had half a
				// block to go): how far the others move is measured once they all lie still.
				double[][] now = places(ragdoll);
				stillFor = inStage > 1 && farthest(ragdoll, piece, lastTick, now) < 0.002 ? stillFor + 1 : 0;
				lastTick = now;
				if (inStage > 6 && aimed && stillFor >= STILL_TICKS && !BodyOutline.outlinedPieces.isEmpty() || inStage > MOST_WAIT) {
					if (stillFor < STILL_TICKS) {
						fail("the other pieces of " + name(ragdoll, piece) + " never lay still");
					}
					if (!aimed) {
						fail(name(ragdoll, piece) + " cannot be looked at (target " + BodyHandling.target() + " part " + BodyHandling.targetPart() + ")");
						advance(minecraft);
						return false;
					}
					outlined(ragdoll, piece, "looked at");
					before = places(ragdoll);
					minecraft.options.keyAttack.setDown(true);
					((com.frostfleee.lib.mixin.MinecraftInputInvoker) minecraft).frostfleeelib$startAttack();
					if (!BodyHandling.holds(ragdoll.entity.getId())) {
						fail(name(ragdoll, piece) + " cannot be held");
					}
					BodyOutline.outlinedPieces.clear();
					next(at == 0 ? 6 : 5);
				}
			}
			// Held and lifted: the player rises, and only this piece comes along.
			case 5 -> {
				PhysicsRagdoll ragdoll = bodies[todo.get(at)[0]];
				int piece = todo.get(at)[1];
				hover[1] += 0.12;
				if (inStage >= 12 && !BodyOutline.outlinedPieces.isEmpty() || inStage > MOST_WAIT) {
					outlined(ragdoll, piece, "held");
					moved(ragdoll, piece, 0.5);
					held++;
					advance(minecraft);
				}
			}
			// The torso held while the player goes off with it.
			case 6 -> {
				PhysicsRagdoll ragdoll = bodies[0];
				hover[0] -= 0.4;
				if (inStage == 3) {
					BodyOutline.outlinedPieces.clear();
				}
				if (inStage >= CARRY / 0.4) {
					outlined(ragdoll, ragdoll.torso, "carried");
					moved(ragdoll, ragdoll.torso, CARRY * 0.8);
					held++;
					// The other three bodies' torsos far away as well, off the platform.
					for (int i = 1; i < bodies.length; i++) {
						bodies[i].movePieceForTest(bodies[i].torso, FAR, 0.0, 0.0);
					}
					// One bone into the lava: it sinks and goes alone.
					int[] groups = bodies[1].island.groups();
					for (int i = 1; i < groups.length; i++) {
						if (groups[i] == i) {
							sunkBone = i;
							break;
						}
					}
					Body bone = bodies[1].bodies[sunkBone];
					bodies[1].movePieceForTest(sunkBone, block(x) + 12.5 - bone.x, 270.9 - bone.y, block(z) + 10.5 - bone.z);
					for (int i = 0; i < bodies.length; i++) {
						int[] pieces = bodies[i].island.groups();
						for (int k = 0; k < pieces.length; k++) {
							if (pieces[k] == k && k != bodies[i].torso && !(i == 1 && k == sunkBone)) {
								todo.add(new int[] {i, k});
							}
						}
					}
					advance(minecraft);
				}
			}
			// Let go: the piece falls back, and the next one is looked at.
			case 7 -> {
				if (inStage == 2) {
					if (BodyHandling.holds(bodies[todo.get(at)[0]].entity.getId())) {
						fail(name(bodies[todo.get(at)[0]], todo.get(at)[1]) + " was not let go");
					}
					at++;
					next(at < todo.size() ? 4 : 8);
				}
			}
			// The bone in the lava is gone, and nothing else; drawn and measured from the nearest piece.
			case 8 -> {
				PhysicsRagdoll skeleton = bodies[1];
				if (skeleton.bodies[sunkBone].gone || inStage > 300) {
					int gone = 0;
					for (Body b : skeleton.bodies) {
						gone += b.gone ? 1 : 0;
					}
					if (gone != 1 || !skeleton.bodies[sunkBone].gone || PUFFS.getOrDefault(skeleton.entity.getId(), 0) != 1) {
						fail("a bone in lava: " + gone + " parts gone, " + PUFFS.getOrDefault(skeleton.entity.getId(), 0) + " puffs");
					}
					if (!PhysicsHost.INSTANCE.ragdolls().contains(skeleton)) {
						fail("the whole skeleton went with one bone");
					}
					Vec3 eye = minecraft.player.getEyePosition();
					for (int i = 0; i < bodies.length; i++) {
						double near = bodies[i].nearestTo(eye.x, eye.y, eye.z).distanceTo(eye), middle = bodies[i].bounds().getCenter().distanceTo(eye);
						if (near > 20.0 || i > 0 && middle < near) {
							fail(String.format(Locale.ROOT, "the %s is measured %.1f blocks away (its middle %.1f)", KINDS[i], near, middle));
						}
						int left = 0;
						int[] groups = bodies[i].island.groups();
						for (int k = 0; k < groups.length; k++) {
							left += groups[k] == k && !bodies[i].bodies[k].gone ? 1 : 0;
						}
						expected.put(bodies[i].entity.getId(), left + PUFFS.getOrDefault(bodies[i].entity.getId(), 0));
					}
					// Their time is up.
					SelfTest.tune(c -> c.bodyLifetimeTicks = 1);
					next(9);
				}
			}
			case 9 -> {
				if (inStage == 10) {
					StringBuilder puffs = new StringBuilder();
					for (int i = 0; i < bodies.length; i++) {
						int id = bodies[i].entity.getId(), had = PUFFS.getOrDefault(id, 0);
						puffs.append(i == 0 ? "" : ", ").append(KINDS[i]).append(' ').append(had);
						if (had != expected.get(id) || had < 3) {
							fail("the " + KINDS[i] + " left " + had + " puffs for " + expected.get(id) + " pieces");
						}
					}
					report = held + " pieces held each on its own, puffs: " + puffs;
					SelfTest.tune(c -> c.bodyLifetimeTicks = 600);
					return finish(minecraft, server);
				}
			}
			default -> {
			}
		}
		return false;
	}

	private static boolean finish(Minecraft minecraft, MinecraftServer server) {
		minecraft.options.keyAttack.setDown(false);
		hover = null;
		SelfTest.tune(c -> c.dismemberment = false);
		SelfTest.jump(minecraft, server, homeX, homeY, homeZ);
		SelfTest.log("pieces: " + report + (wrong.isEmpty() ? "" : "; WRONG: " + wrong) + " (" + ticks + " ticks)");
		done = true;
		return true;
	}

	private static void advance(Minecraft minecraft) {
		minecraft.options.keyAttack.setDown(false);
		next(7);
	}

	private static int block(double at) {
		return (int) Math.floor(at);
	}

	private static void find() {
		for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
			if (!ragdoll.built() || ragdoll.failed || ragdoll.remote != null || ragdoll.entity.getY() < 265.0) {
				continue;
			}
			for (int i = 0; i < KINDS.length; i++) {
				if (("minecraft:" + KINDS[i]).equals(EntityFilter.idOf(ragdoll.entity.getType()))) {
					bodies[i] = ragdoll;
				}
			}
		}
	}

	/** Every piece in a place of its own, two blocks from the next, so that none hides another: a row of them per body. */
	private static void layOut() {
		for (int i = 0; i < bodies.length; i++) {
			int[] groups = bodies[i].island.groups();
			int row = 0;
			for (int k = 0; k < groups.length; k++) {
				if (groups[k] == k) {
					Body b = bodies[i].bodies[k];
					bodies[i].movePieceForTest(k, x - 12.0 + (row % 11) * 2.0 - b.x, y + 0.8 - b.y, z + i * 2.4 + (row / 11) * 1.2 - b.z);
					row++;
				}
			}
		}
	}

	/** The player hovers a little above and beside the piece, looking at it. */
	private static void aimAt(Minecraft minecraft, PhysicsRagdoll ragdoll, int piece) {
		Body b = ragdoll.bodies[piece];
		if (hover == null || inStage <= 1) {
			hover = new double[] {b.x, b.y + 2.2 - minecraft.player.getEyeHeight(), b.z - 0.5};
			minecraft.player.setPos(hover[0], hover[1], hover[2]);
		}
		SelfTest.face(minecraft, b.x, b.y, b.z);
	}

	private static void outlined(PhysicsRagdoll ragdoll, int piece, String when) {
		if (BodyOutline.outlinedPieces.size() != 1 || !BodyOutline.outlinedPieces.contains(piece)) {
			fail(name(ragdoll, piece) + " " + when + ", but outlined were the pieces " + BodyOutline.outlinedPieces);
		}
	}

	private static double[][] places(PhysicsRagdoll ragdoll) {
		double[][] out = new double[ragdoll.bodies.length][];
		for (int i = 0; i < out.length; i++) {
			Body b = ragdoll.bodies[i];
			out[i] = new double[] {b.x, b.y, b.z};
		}
		return out;
	}

	/** Whether this part may be moving while another piece is held: a torso put off the platform falls, and the bone in the lava sinks. */
	private static boolean onItsWay(PhysicsRagdoll ragdoll, int part) {
		return ragdoll.island.groups()[part] == ragdoll.island.groups()[ragdoll.torso] || ragdoll == bodies[1] && part == sunkBone;
	}

	/** How far the part that moved most went between the two, of the pieces that should lie still. */
	private static double farthest(PhysicsRagdoll ragdoll, int piece, double[][] from, double[][] to) {
		double most = 0.0;
		for (int i = 0; i < to.length; i++) {
			if (ragdoll.island.groups()[i] != piece && !onItsWay(ragdoll, i)) {
				most = Math.max(most, Math.sqrt(Math.pow(to[i][0] - from[i][0], 2) + Math.pow(to[i][1] - from[i][1], 2) + Math.pow(to[i][2] - from[i][2], 2)));
			}
		}
		return most;
	}

	/** The piece moved at least this far since {@link #before}, and no other piece of the platform's did. */
	private static void moved(PhysicsRagdoll ragdoll, int piece, double least) {
		int[] groups = ragdoll.island.groups();
		for (int i = 0; i < ragdoll.bodies.length; i++) {
			Body b = ragdoll.bodies[i];
			double far = Math.sqrt((b.x - before[i][0]) * (b.x - before[i][0]) + (b.y - before[i][1]) * (b.y - before[i][1]) + (b.z - before[i][2]) * (b.z - before[i][2]));
			if (i == piece && far < least) {
				fail(String.format(Locale.ROOT, "%s held moved only %.2f blocks", name(ragdoll, piece), far));
			} else if (groups[i] != piece && !onItsWay(ragdoll, i) && far > MAY_MOVE) {
				fail(String.format(Locale.ROOT, "%s held, and %s moved %.2f blocks", name(ragdoll, piece), name(ragdoll, i), far));
			}
		}
	}

	private static String name(PhysicsRagdoll ragdoll, int part) {
		return EntityFilter.idOf(ragdoll.entity.getType()).replace("minecraft:", "") + " part " + part + " (" + ragdoll.roles[part] + ")";
	}
}
