package com.frostfleee.lib.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostfleee.lib.rig.Rig;
import com.frostfleee.lib.rig.RigBook;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * A zombie with knees and elbows dropped four blocks, slumping as a killed mob does, many ways: once it lies still, no
 * knee or elbow is left bent past its stop. The library self-test's zombie killed above the build limit came to rest
 * with a knee 82 degrees past it (2026-12-02), and one 47.9 degrees past it before (2026-12-01). The physics takes two
 * substeps instead of three while the game is busy, which softens every joint: before the fix, 36 drops in 3000 ended
 * more than 8 degrees past a stop with two substeps (the worst 37), none with three.
 *
 * <p>While it lands too (1.2.3): the floor, solved last, pinned the lower leg while the torso and head folded the knee
 * past its stop, up to 22 degrees with three substeps (101 of 300 drops over 8) and 74 with two (203 of 300). Now the
 * knees and elbows are solved again after the floor, twice a substep, and one more than 3 degrees past is turned back.
 *
 * <p>Still, with two substeps a knee flicked against the floor as its body bounced could go from 3 to 25.7 degrees past
 * its stop within one step, since the turn back was capped at 6 degrees a step, and the library self-test's knee zombie
 * showed 18.1 while the game switched between three and two substeps (2026-12-08). Now what a step adds past the
 * threshold is taken back in that step, and only a limb already lying far past is turned back slowly.
 */
class KneeLandingTest {
	private static ColliderProvider stage() {
		return (x0, y0, z0, x1, y1, z1, out) -> {
			for (int bx = (int) Math.floor(x0); bx <= (int) Math.floor(x1); bx++) {
				for (int bz = (int) Math.floor(z0); bz <= (int) Math.floor(z1); bz++) {
					if (y0 < 0) {
						out.add(bx, -1, bz, bx + 1, 0, bz + 1, 0.8, 0);
					}
				}
			}
		};
	}

	@Test
	void kneesAndElbowsRestWithinTheirStopsWhenTheGameIsBusy() {
		drop(2, 1000, false);
	}

	@Test
	void kneesAndElbowsRestWithinTheirStops() {
		drop(3, 500, false);
	}

	@Test
	void kneesAndElbowsStayWithinTheirStopsWhileLanding() {
		drop(3, 300, true);
	}

	@Test
	void kneesAndElbowsStayWithinTheirStopsWhileLandingWhenTheGameIsBusy() {
		drop(2, 300, true);
	}

	/** As in a game whose physics keeps going over budget: two substeps or three, changing from step to step. */
	@Test
	void kneesAndElbowsStayWithinTheirStopsWhileLandingAsTheSubstepsChange() {
		drop(0, 1500, true);
	}

	/**
	 * @param landing whether to measure the worst knee or elbow at every step of the fall and landing (else only once
	 *                the body lies still)
	 * @param substeps the substeps per step, or 0 for two or three at random each step
	 */
	private static void drop(int substeps, int trials, boolean landing) {
		Random random = new Random(landing ? 7 : 1);
		double worst = 0.0;
		int over = 0;
		String where = "";
		for (int trial = 0; trial < trials; trial++) {
			PhysicsWorld w = new PhysicsWorld();
			w.colliders = stage();
			w.substeps = substeps == 0 ? 3 : substeps;
			Rig.Placed placed = RigBook.find("minecraft:zombie", false, true).place(0.5, 4.0, 0.5, random.nextDouble() * 360.0, 1.0, 70.0);
			w.add(placed.island());
			// As a killed mob's body starts: the mob's own speed, and a slump about a level axis through the feet.
			double sx = random.nextGaussian(), sz = random.nextGaussian();
			double spin = 1.2 + random.nextDouble() * 0.5, dir = random.nextDouble() * Math.PI * 2.0;
			Body torso = placed.bodies()[0];
			for (Body b : placed.bodies()) {
				b.wx = Math.cos(dir) * spin;
				b.wz = Math.sin(dir) * spin;
				double rx = b.x - torso.x, ry = b.y - 4.0, rz = b.z - torso.z;
				b.vx = sx + b.wy * rz - b.wz * ry;
				b.vy = b.wz * rx - b.wx * rz;
				b.vz = sz + b.wx * ry - b.wy * rx;
			}
			double mine = 0.0;
			for (int step = 0; step < 60 * 8 && !placed.island().asleep; step++) {
				if (substeps == 0) {
					w.substeps = random.nextInt(4) == 0 ? 2 : 3;
				}
				w.step();
				for (Joint joint : landing ? placed.joints() : new Joint[0]) {
					if (joint.type == Joint.Type.HINGE && !joint.broken) {
						mine = Math.max(mine, Math.toDegrees(joint.pastStop()));
					}
				}
			}
			over += mine > 8.0 ? 1 : 0;
			if (mine > worst) {
				worst = mine;
				where = "drop " + trial + " while landing";
			}
			for (Joint joint : landing ? new Joint[0] : placed.joints()) {
				if (joint.type == Joint.Type.HINGE && !joint.broken && Math.toDegrees(joint.pastStop()) > worst) {
					worst = Math.toDegrees(joint.pastStop());
					where = "drop " + trial + ", asleep " + placed.island().asleep;
				}
			}
		}
		// The library self-test's limit for the knee zombie, at rest and while it lands.
		assertTrue(worst < 8.0, (substeps == 0 ? "2 or 3" : substeps) + " substeps: a knee or an elbow " + worst + " degrees past its stop (" + where
				+ "), " + over + " drops over 8");
	}

	@Test
	void aLimbFoldedPastHalfATurnIsPastTheStopItWentOver() {
		double knee = Math.toRadians(89.0);
		// A knee folded to 200 degrees reads as -160 from the hinge's angle: it is 111 past its 89 degree stop.
		assertEquals(200.0, Math.toDegrees(Joint.unwrap(Math.toRadians(-160.0), 0.0, knee)), 1.0e-9);
		// Bent the wrong way by 100 degrees: 100 past straight.
		assertEquals(-100.0, Math.toDegrees(Joint.unwrap(Math.toRadians(-100.0), 0.0, knee)), 1.0e-9);
		// An elbow, the other way round.
		assertEquals(-200.0, Math.toDegrees(Joint.unwrap(Math.toRadians(160.0), -knee, 0.0)), 1.0e-9);
		assertEquals(45.0, Math.toDegrees(Joint.unwrap(Math.toRadians(45.0), 0.0, knee)), 1.0e-9);
	}
}
