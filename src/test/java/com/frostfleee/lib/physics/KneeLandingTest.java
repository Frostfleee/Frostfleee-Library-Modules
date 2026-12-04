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
		drop(2, 1000);
	}

	@Test
	void kneesAndElbowsRestWithinTheirStops() {
		drop(3, 500);
	}

	private static void drop(int substeps, int trials) {
		Random random = new Random(1);
		double worst = 0.0;
		String where = "";
		for (int trial = 0; trial < trials; trial++) {
			PhysicsWorld w = new PhysicsWorld();
			w.colliders = stage();
			w.substeps = substeps;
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
			for (int step = 0; step < 60 * 8 && !placed.island().asleep; step++) {
				w.step();
			}
			for (Joint joint : placed.joints()) {
				if (joint.type == Joint.Type.HINGE && !joint.broken && Math.toDegrees(joint.pastStop()) > worst) {
					worst = Math.toDegrees(joint.pastStop());
					where = "drop " + trial + ", asleep " + placed.island().asleep;
				}
			}
		}
		// The library self-test's limit for the knee zombie at rest.
		assertTrue(worst < 8.0, substeps + " substeps: a knee or an elbow at rest " + worst + " degrees past its stop (" + where + ")");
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
