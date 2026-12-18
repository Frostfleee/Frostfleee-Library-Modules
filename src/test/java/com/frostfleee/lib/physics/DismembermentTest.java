package com.frostfleee.lib.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostfleee.lib.core.JointRole;
import com.frostfleee.lib.rig.Rig;
import com.frostfleee.lib.rig.RigBook;
import com.frostfleee.lib.world.Dismemberment;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** Dismemberment: the head, arms and legs come off where they meet the body, and nothing else lets go. */
class DismembermentTest {
	@Test
	void cutsOnlyWhereALimbMeetsTheBody() {
		assertTrue(Dismemberment.cutsAt(JointRole.BODY, JointRole.HEAD));
		assertTrue(Dismemberment.cutsAt(JointRole.BODY, JointRole.ARM));
		assertTrue(Dismemberment.cutsAt(JointRole.BODY, JointRole.FRONT_LEG));
		assertTrue(Dismemberment.cutsAt(JointRole.BODY, JointRole.NECK));
		// A knee or elbow stays: the lower half goes with the upper.
		assertFalse(Dismemberment.cutsAt(JointRole.LEG, JointRole.LEG));
		assertFalse(Dismemberment.cutsAt(JointRole.ARM, JointRole.ARM));
		// A head stays on its neck, a jaw on its head; tails, wings and the elytra stay on the body.
		assertFalse(Dismemberment.cutsAt(JointRole.NECK, JointRole.HEAD));
		assertFalse(Dismemberment.cutsAt(JointRole.HEAD, JointRole.JAW));
		assertFalse(Dismemberment.cutsAt(JointRole.BODY, JointRole.TAIL));
		assertFalse(Dismemberment.cutsAt(JointRole.BODY, JointRole.WING));
	}

	@Test
	void aBipedLosesItsHeadArmsAndLegsWhole() {
		Island doll = TestRagdolls.humanoid(0, 64, 0);
		// TestRagdolls: torso, head, then each side's upper arm, forearm, thigh and shin.
		JointRole[] roles = {JointRole.BODY, JointRole.HEAD, JointRole.ARM, JointRole.ARM, JointRole.LEG, JointRole.LEG, JointRole.ARM, JointRole.ARM,
				JointRole.LEG, JointRole.LEG};
		Joint[] cut = Dismemberment.cut(doll, doll.bodies, roles, 42L);
		assertEquals(5, cut.length);
		for (Joint joint : doll.joints) {
			// Exactly the joints on the torso let go; the knees and elbows hold.
			assertEquals(joint.a == doll.bodies[0], joint.broken);
		}
		// Each freed part's anchor is still where the cut was, on both sides, right after it.
		for (Joint joint : cut) {
			double[] a = joint.anchorInWorld(true), b = joint.anchorInWorld(false);
			assertEquals(a[0], b[0], 1.0e-6);
			assertEquals(a[1], b[1], 1.0e-6);
			assertEquals(a[2], b[2], 1.0e-6);
		}
	}

	/**
	 * A zombie with knees and elbows, cut up as it slumps where it stood (the self-test's on the floor at y 319): no part
	 * that came off turns faster than 50 degrees a game tick, with three substeps or two. A cut arm falling past the legs
	 * still standing glanced off a thigh and flipped 74 degrees in one tick (1 in about 700 bodies before the spin cap;
	 * the self-test's pose watch allows 70).
	 */
	@Test
	void partsThatCameOffNeverWhipRound() {
		JointRole[] roles = {JointRole.BODY, JointRole.HEAD, JointRole.ARM, JointRole.ARM, JointRole.LEG, JointRole.LEG, JointRole.ARM, JointRole.ARM,
				JointRole.LEG, JointRole.LEG};
		Random random = new Random(11);
		double worst = 0.0;
		String where = "";
		for (int trial = 0; trial < 1200; trial++) {
			PhysicsWorld w = new PhysicsWorld();
			w.colliders = (x0, y0, z0, x1, y1, z1, out) -> {
				for (int bx = (int) Math.floor(x0); bx <= (int) Math.floor(x1); bx++) {
					for (int bz = (int) Math.floor(z0); bz <= (int) Math.floor(z1); bz++) {
						if (y0 < 0) {
							out.add(bx, -1, bz, bx + 1, 0, bz + 1, 0.8, 0);
						}
					}
				}
			};
			w.substeps = trial % 2 == 0 ? 3 : 2;
			Rig.Placed placed = RigBook.find("minecraft:zombie", false, true).place(0.5, 0.0, 0.5, random.nextDouble() * 360.0, 1.0, 70.0);
			w.add(placed.island());
			Body[] bodies = placed.bodies();
			assertEquals(roles.length, bodies.length);
			// As a killed mob's body starts: the mob's own speed, and a slump about a level axis through the feet.
			double sx = random.nextGaussian() * 0.8, sz = random.nextGaussian() * 0.8;
			double spin = 1.1 + random.nextDouble() * 0.4, dir = random.nextDouble() * Math.PI * 2.0;
			Body torso = bodies[0];
			for (Body b : bodies) {
				b.wx = Math.cos(dir) * spin;
				b.wz = Math.sin(dir) * spin;
				double rx = b.x - torso.x, ry = b.y, rz = b.z - torso.z;
				b.vx = sx + b.wy * rz - b.wz * ry;
				b.vy = b.wz * rx - b.wx * rz;
				b.vz = sz + b.wx * ry - b.wy * rx;
			}
			Dismemberment.cut(placed.island(), bodies, roles, random.nextLong());
			double[][] last = new double[bodies.length][];
			for (int step = 0; step < 60 * 6 && !placed.island().asleep; step++) {
				w.step();
				if (step % 3 != 2) {
					continue;
				}
				// Every part but the torso came off (the head, and both halves of each limb).
				for (int i = 1; i < bodies.length; i++) {
					Body b = bodies[i];
					double[] now = {b.qx, b.qy, b.qz, b.qw};
					if (last[i] != null) {
						double dot = Math.abs(now[0] * last[i][0] + now[1] * last[i][1] + now[2] * last[i][2] + now[3] * last[i][3]);
						double turned = Math.toDegrees(2.0 * Math.acos(Math.min(1.0, dot)));
						if (turned > worst) {
							worst = turned;
							where = "drop " + trial + ", part " + i + ", tick " + step / 3;
						}
					}
					last[i] = now;
				}
			}
		}
		assertTrue(worst < 50.0, "a part that came off turned " + worst + " degrees in a tick (" + where + ")");
	}
}
