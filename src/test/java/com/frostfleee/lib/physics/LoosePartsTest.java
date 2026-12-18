package com.frostfleee.lib.physics;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostfleee.lib.rig.Rig;
import com.frostfleee.lib.rig.RigBook;
import org.junit.jupiter.api.Test;

/**
 * Parts that came off a body (a skeleton's bones, a blaze's rods, limbs cut off by Dismemberment) lie on their own: a
 * player holding or shoving one of them moves nothing else. Holding one used to draw every part of the body round
 * with the grip, jointed or not, and a shove sent every part flying.
 */
class LoosePartsTest {
	private static ColliderProvider ground() {
		return (x0, y0, z0, x1, y1, z1, out) -> {
			for (int bx = (int) Math.floor(x0); bx <= (int) Math.floor(x1); bx++) {
				for (int bz = (int) Math.floor(z0); bz <= (int) Math.floor(z1); bz++) {
					if (y0 < 0) {
						out.add(bx, -1, bz, bx + 1, 0, bz + 1, 0.6, 0);
					}
				}
			}
		};
	}

	/** A zombie whose joints all came apart, each part lying 3 blocks from the next, settled on the ground. */
	private static Body[] apart(PhysicsWorld w) {
		w.colliders = ground();
		Rig.Placed placed = RigBook.find("minecraft:zombie", false).place(0.5, 0.0, 0.5, 0.0, 1.0, 70.0);
		w.add(placed.island());
		for (Joint joint : placed.island().joints) {
			placed.island().release(joint);
		}
		Body[] bodies = placed.bodies();
		for (int i = 0; i < bodies.length; i++) {
			bodies[i].x = 0.5 + i * 3.0;
			bodies[i].z = 0.5;
		}
		for (int step = 0; step < 20 * 4; step++) {
			w.step();
		}
		return bodies;
	}

	private static double[][] places(Body[] bodies) {
		double[][] at = new double[bodies.length][];
		for (int i = 0; i < bodies.length; i++) {
			at[i] = new double[] {bodies[i].x, bodies[i].y, bodies[i].z};
		}
		return at;
	}

	private static double moved(Body b, double[] at) {
		return Math.sqrt((b.x - at[0]) * (b.x - at[0]) + (b.y - at[1]) * (b.y - at[1]) + (b.z - at[2]) * (b.z - at[2]));
	}

	@Test
	void holdingOneLoosePartMovesNoOther() {
		PhysicsWorld w = new PhysicsWorld();
		Body[] bodies = apart(w);
		double[][] before = places(bodies);
		int held = 0;
		// Held a block and a half up and swung round 90 degrees over two seconds.
		for (int step = 0; step < 40; step++) {
			double turn = step / 40.0 * Math.PI / 2.0;
			Hold.pull(bodies, held, bodies[held].x, 1.5, bodies[held].z, turn);
			// As the game does on every carry.
			bodies[held].island.wake();
			w.step();
		}
		assertTrue(moved(bodies[held], before[held]) > 0.5, "the part held came up");
		for (int i = 0; i < bodies.length; i++) {
			if (i != held) {
				assertTrue(moved(bodies[i], before[i]) < 0.02, "part " + i + " moved " + moved(bodies[i], before[i]) + " while another was held");
			}
		}
	}

	@Test
	void shovingOneLoosePartMovesNoOther() {
		PhysicsWorld w = new PhysicsWorld();
		Body[] bodies = apart(w);
		double[][] before = places(bodies);
		int pushed = 1;
		Shove.give(bodies, pushed, 0.0, 0.0, 1.0);
		bodies[pushed].island.wake();
		for (int step = 0; step < 20; step++) {
			w.step();
		}
		assertTrue(moved(bodies[pushed], before[pushed]) > 0.5, "the part pushed went");
		for (int i = 0; i < bodies.length; i++) {
			if (i != pushed) {
				assertTrue(moved(bodies[i], before[i]) < 0.02, "part " + i + " moved " + moved(bodies[i], before[i]) + " when another was shoved");
			}
		}
	}

	/** 1.2.3: a torso carried far away locks nothing: every other part can still be held, and only it moves. */
	@Test
	void everyPartMovesOnItsOwnWithTheTorsoFarAway() {
		PhysicsWorld w = new PhysicsWorld();
		Body[] bodies = apart(w);
		bodies[0].x += 300.0;
		bodies[0].z += 120.0;
		for (int step = 0; step < 60; step++) {
			w.step();
		}
		for (int held = 1; held < bodies.length; held++) {
			double[][] before = places(bodies);
			for (int step = 0; step < 40; step++) {
				Hold.pull(bodies, held, before[held][0], 1.5, before[held][2], 0.0);
				bodies[held].island.wake();
				w.step();
			}
			assertTrue(bodies[held].y > 1.2, "part " + held + " came up to the hand: y " + bodies[held].y);
			for (int i = 0; i < bodies.length; i++) {
				if (i != held) {
					assertTrue(moved(bodies[i], before[i]) < 0.02, "part " + i + " moved " + moved(bodies[i], before[i]) + " while " + held + " was held");
				}
			}
			Hold.release(bodies, held);
			for (int step = 0; step < 90; step++) {
				w.step();
			}
			assertTrue(bodies[held].y < 0.8 && bodies[held].y > 0.0, "part " + held + " fell back onto the ground: y " + bodies[held].y);
		}
	}

	/** A skeleton in pieces, every bone standing on its end two blocks from the next, all of them at rest. */
	private static Body[] standing(PhysicsWorld w, double yaw) {
		w.colliders = ground();
		Rig.Placed placed = RigBook.find("minecraft:skeleton", false).place(0.5, 0.0, 0.5, 0.0, 1.0, 70.0);
		Island island = w.add(placed.island());
		for (Joint joint : island.joints) {
			island.release(joint);
		}
		Body[] bodies = placed.bodies();
		for (int i = 0; i < bodies.length; i++) {
			bodies[i].position(0.5 + i * 2.0, bodies[i].hy + 0.001, 0.5).rotation(0.0, Math.sin(yaw / 2.0), 0.0, Math.cos(yaw / 2.0));
		}
		for (int step = 0; step < 60 * 10 && !island.asleep; step++) {
			w.step();
		}
		assertTrue(island.asleep, "all of them at rest");
		return bodies;
	}

	/**
	 * Holding one bone for two minutes leaves the others exactly where they stand. A body slept only as a whole, so every
	 * bone was kept awake by the one held, and a thin one standing on its end crept 0.2 blocks and turned 84 degrees.
	 */
	@Test
	void aLongHoldDisturbsNoOtherPiece() {
		for (int k = 0; k < 6; k++) {
			PhysicsWorld w = new PhysicsWorld();
			Body[] bodies = standing(w, k * 0.4);
			double[][] before = places(bodies);
			double[] turned = new double[bodies.length];
			for (int i = 0; i < bodies.length; i++) {
				turned[i] = bodies[i].qy;
			}
			for (int step = 0; step < 60 * 120; step++) {
				w.worldStamp += step % 3 == 0 ? 1 : 0;
				Hold.pull(bodies, 1, before[1][0], 2.0, before[1][2], step * 0.01);
				bodies[1].island.wake(1);
				w.step();
			}
			assertTrue(bodies[1].y > 1.8, "the bone held is up");
			for (int i = 0; i < bodies.length; i++) {
				if (i != 1) {
					assertTrue(moved(bodies[i], before[i]) == 0.0 && bodies[i].qy == turned[i], "part " + i + " moved " + moved(bodies[i], before[i]));
				}
			}
		}
	}

	/** A piece let go and still tumbling falls the same way whether or not another is picked up meanwhile. */
	@Test
	void aFallingPieceFallsTheSameWhileAnotherIsHeld() {
		for (int k = 0; k < 40; k++) {
			double[][] with = null;
			for (boolean hold : new boolean[] {true, false}) {
				PhysicsWorld w = new PhysicsWorld();
				Body[] bodies = apart(w);
				double[][] from = places(bodies);
				for (int step = 0; step < 42; step++) {
					Hold.pull(bodies, 2, from[2][0], from[2][1] + step * 0.04, from[2][2], k * 0.02 * step);
					bodies[2].island.wake(2);
					w.step();
				}
				Hold.release(bodies, 2);
				for (int step = 0; step < 80; step++) {
					if (hold && step > 20) {
						Hold.pull(bodies, 3, from[3][0], from[3][1] + 1.0, from[3][2], 0.0);
						bodies[3].island.wake(3);
					}
					w.step();
				}
				if (hold) {
					with = places(bodies);
				} else {
					assertTrue(moved(bodies[2], with[2]) < 1.0e-9, "the falling part ended " + moved(bodies[2], with[2]) + " from where it does alone");
				}
			}
		}
	}

	/** A piece at rest is still there to bump into: one carried into it shoves it along, and it comes to rest again. */
	@Test
	void aPieceAtRestIsPushedByTheOneCarriedIntoIt() {
		PhysicsWorld w = new PhysicsWorld();
		Body[] bodies = apart(w);
		double[][] before = places(bodies);
		double x = before[2][0];
		for (int step = 0; step < 150; step++) {
			x = Math.min(x + 0.04, before[3][0] + 0.8);
			Hold.pull(bodies, 2, x, before[3][1] + 0.05, before[3][2], 0.0);
			bodies[2].island.wake(2);
			w.step();
		}
		assertTrue(moved(bodies[3], before[3]) > 0.2, "the part run into moved " + moved(bodies[3], before[3]));
		assertTrue(moved(bodies[4], before[4]) < 0.02, "the one past it did not");
		Hold.release(bodies, 2);
		for (int step = 0; step < 60 * 6; step++) {
			w.step();
		}
		assertTrue(bodies[0].island.asleep && !bodies[0].island.failed, "and then all of it rests");
	}

	/** A piece lying on another comes down when that one is taken away from under it. */
	@Test
	void aPieceOnTopFallsWhenTheOneUnderItIsTaken() {
		PhysicsWorld w = new PhysicsWorld();
		Body[] bodies = apart(w);
		// The head on the torso, which lies on the ground.
		int head = 1;
		bodies[head].position(bodies[0].x, bodies[0].y + 0.6, bodies[0].z).rotation(0.0, 0.0, 0.0, 1.0).velocity(0.0, 0.0, 0.0);
		bodies[head].island.wake();
		for (int step = 0; step < 60 * 10 && !bodies[0].island.asleep; step++) {
			w.step();
		}
		double high = bodies[head].y;
		assertTrue(high > 0.45, "it lies on top: y " + high);
		double x = bodies[0].x, z = bodies[0].z;
		for (int step = 0; step < 180; step++) {
			// Drawn away slowly, slower than what wakes a sleeping body.
			Hold.pull(bodies, 0, x, bodies[0].y, z + step * 0.008, 0.0);
			bodies[0].island.wake(0);
			w.step();
		}
		assertTrue(bodies[head].y < high - 0.05 || moved(bodies[head], new double[] {x, high, z}) > 0.3, "it did not stay in the air: y " + bodies[head].y + " after " + high);
		assertTrue(Math.abs(bodies[head].y - bodies[0].y) > 0.2 || bodies[head].y < 0.3, "it lies on something");
	}

	/** The block under a piece at rest is broken while another is held, or water rises round it: it falls, or floats up. */
	@Test
	void aPieceAtRestFeelsTheWorldChange() {
		for (boolean water : new boolean[] {false, true}) {
			PhysicsWorld w = new PhysicsWorld();
			Body[] bodies = apart(w);
			int hole = (int) Math.floor(bodies[3].x);
			boolean[] broken = {false};
			ColliderProvider real = w.colliders;
			w.colliders = (x0, y0, z0, x1, y1, z1, out) -> {
				if (!broken[0]) {
					real.collect(x0, y0, z0, x1, y1, z1, out);
					return;
				}
				for (int bx = (int) Math.floor(x0); bx <= (int) Math.floor(x1); bx++) {
					for (int bz = (int) Math.floor(z0); bz <= (int) Math.floor(z1); bz++) {
						if (y0 < 0 && Math.abs(bx - hole) > 1) {
							out.add(bx, -1, bz, bx + 1, 0, bz + 1, 0.6, 0);
						}
					}
				}
			};
			double[][] before = places(bodies);
			for (int step = 0; step < 120; step++) {
				if (step == 60) {
					assertTrue(bodies[3].resting, "it rests on its own while the other is held");
					broken[0] = !water;
					bodies[3].lift = water ? 40.0 : 0.0;
				}
				w.worldStamp += step % 3 == 0 ? 1 : 0;
				Hold.pull(bodies, 1, before[1][0], 1.5, before[1][2], 0.0);
				bodies[1].island.wake(1);
				w.step();
			}
			double rose = bodies[3].y - before[3][1];
			assertTrue(water ? rose > 0.5 : rose < -1.0, (water ? "floats up " : "falls ") + rose);
			assertTrue(moved(bodies[5], before[5]) < 0.02, "the others lie on");
		}
	}

	/** Two players each hold a piece of the same body: neither hold undoes the other, nor does letting one go. */
	@Test
	void twoPiecesAreHeldAtOnce() {
		PhysicsWorld w = new PhysicsWorld();
		Body[] bodies = apart(w);
		for (int step = 0; step < 60; step++) {
			Hold.pull(bodies, 1, bodies[1].x, 1.5, 0.5, 0.0);
			Hold.pull(bodies, 2, bodies[2].x, 2.5, 0.5, 0.0);
			bodies[1].island.wake();
			w.step();
		}
		assertTrue(Math.abs(bodies[1].y - 1.5) < 0.15 && Math.abs(bodies[2].y - 2.5) < 0.15, "both up: " + bodies[1].y + " and " + bodies[2].y);
		Hold.release(bodies, 1);
		assertTrue(bodies[2].gripped && !bodies[1].gripped, "letting one go leaves the other held");
	}

	/** The blocks looked at for a body in pieces are those near each piece, not everything between them. */
	@Test
	void onlyTheBlocksNearEachPieceAreLookedAt() {
		PhysicsWorld w = new PhysicsWorld();
		Body[] bodies = apart(w);
		bodies[0].x += 500.0;
		double[] widest = {0.0};
		ColliderProvider real = w.colliders;
		w.colliders = (x0, y0, z0, x1, y1, z1, out) -> {
			widest[0] = Math.max(widest[0], x1 - x0);
			real.collect(x0, y0, z0, x1, y1, z1, out);
		};
		bodies[0].island.wake();
		w.worldStamp++;
		for (int step = 0; step < 30; step++) {
			w.step();
		}
		assertTrue(widest[0] > 0.0 && widest[0] < 10.0, "the widest stretch of blocks looked at was " + widest[0]);
		for (Body b : bodies) {
			assertTrue(b.y > 0.0, "every piece lies on the ground: y " + b.y);
		}
	}

	/** A body lying between two pieces far apart is neither touched nor woken by them. */
	@Test
	void aBodyBetweenThePiecesSleepsOn() {
		PhysicsWorld w = new PhysicsWorld();
		Body[] bodies = apart(w);
		Rig.Placed other = RigBook.find("minecraft:zombie", false).place(100.5, 0.0, 0.5, 0.0, 1.0, 70.0);
		w.add(other.island());
		bodies[0].x += 200.0;
		for (int step = 0; step < 60 * 10 && !other.island().asleep; step++) {
			w.step();
		}
		assertTrue(other.island().asleep, "the body between them sleeps");
		for (int step = 0; step < 30; step++) {
			Hold.pull(bodies, 1, bodies[1].x + 0.2, 1.5, 0.5, 0.0);
			bodies[1].island.wake();
			w.step();
			assertTrue(other.island().asleep, "woken at step " + step);
		}
	}

	/** A piece that vanishes on its own takes nothing with it, and nothing touches it any more. */
	@Test
	void aVanishedPieceLeavesTheRest() {
		PhysicsWorld w = new PhysicsWorld();
		Body[] bodies = apart(w);
		Island island = bodies[0].island;
		island.vanish(0);
		double[][] before = places(bodies);
		for (int step = 0; step < 30; step++) {
			Hold.pull(bodies, 1, bodies[1].x, 1.5, 0.5, 0.0);
			island.wake();
			w.step();
		}
		assertTrue(bodies[0].gone && !bodies[1].gone && !island.allGone() && !island.failed, "only the torso is gone");
		assertTrue(moved(bodies[0], before[0]) == 0.0, "what is gone stays put");
		assertTrue(moved(bodies[1], before[1]) > 0.5, "the rest still moves");
		for (int i = 1; i < bodies.length; i++) {
			island.vanish(i);
		}
		w.step();
		assertTrue(island.allGone() && !island.failed, "and then all of it");
	}

	/** A limb with its knee comes off as one piece; a whole body is one piece. */
	@Test
	void groupsFollowTheJoints() {
		Rig.Placed placed = RigBook.find("minecraft:zombie", false).place(0.5, 0.0, 0.5, 0.0, 1.0, 70.0);
		Island island = placed.island();
		assertTrue(!island.apart(), "a whole body is one piece");
		Joint cut = island.joints[0];
		island.release(cut);
		assertTrue(island.apart() && island.groups()[cut.b.index] != island.groups()[cut.a.index], "the part let go is a piece of its own");
		island.join(cut);
		assertTrue(!island.apart(), "and back on, where the server says it still holds");
	}

	@Test
	void aWholeBodyStillComesAlong() {
		PhysicsWorld w = new PhysicsWorld();
		w.colliders = ground();
		Rig.Placed placed = RigBook.find("minecraft:zombie", false).place(0.5, 0.0, 0.5, 0.0, 1.0, 70.0);
		w.add(placed.island());
		Body[] bodies = placed.bodies();
		for (int step = 0; step < 20 * 4; step++) {
			w.step();
		}
		double[][] before = places(bodies);
		Shove.give(bodies, 0, 0.0, 0.0, 1.0);
		placed.island().wake();
		for (int step = 0; step < 20; step++) {
			w.step();
		}
		for (int i = 0; i < bodies.length; i++) {
			assertTrue(moved(bodies[i], before[i]) > 0.3, "part " + i + " of a whole body went with the shove");
		}
	}
}
