package com.frostfleee.lib.physics;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostfleee.lib.rig.Rig;
import com.frostfleee.lib.rig.RigBook;
import org.junit.jupiter.api.Test;

/**
 * A body held by any one part follows the hand: a zombie lying on the ground, held by each of its parts in turn while
 * the player turns 36 degrees (as the self-test does), is carried along with the part held instead of the rest of the
 * body holding that part back, or pivoting round it.
 */
class HoldTest {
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

	/** How far the torso moved while the part was held and swung round, in blocks. */
	private static double torsoCarried(int part, int substeps, double fall, double eyeHeight) {
		PhysicsWorld w = new PhysicsWorld();
		w.colliders = ground();
		w.substeps = substeps;
		Rig.Placed placed = RigBook.find("minecraft:zombie", false).place(0.5, 0.0, 0.5, 0.0, 1.0, 70.0);
		w.add(placed.island());
		Body[] bodies = placed.bodies();
		// A fall of 100 or more is a seed for a throw instead of a way to tip over.
		if (fall >= 100.0) {
			// Thrown and tumbled, as a wind charge throws a body: each seed lands it in a different pose.
			java.util.Random random = new java.util.Random((long) fall);
			double vx = random.nextGaussian() * 3.0, vy = 3.0 + random.nextDouble() * 4.0, vz = random.nextGaussian() * 3.0;
			for (Body b : bodies) {
				b.vx += vx;
				b.vy += vy;
				b.vz += vz;
				b.wx += random.nextGaussian() * 6.0;
				b.wy += random.nextGaussian() * 6.0;
				b.wz += random.nextGaussian() * 6.0;
			}
		} else {
			// Knocked over one way or another: each way leaves the body lying in a different pose.
			for (Body b : bodies) {
				b.vx += 2.0 * Math.cos(fall);
				b.vz += 2.0 * Math.sin(fall);
			}
		}
		for (int step = 0; step < 20 * 4; step++) {
			w.step();
		}
		Body torso = bodies[0], held = bodies[part];
		double restX = torso.x, restZ = torso.z;
		// As in the self-test: the player stands 2.2 blocks behind the torso, holds the part at the distance it is from
		// their eyes, and turns 3 degrees a tick for 12 ticks.
		double eyeX = torso.x, eyeY = torso.y + eyeHeight, eyeZ = torso.z - 2.2;
		double gx = held.x - eyeX, gy = held.y - eyeY, gz = held.z - eyeZ;
		double distance = Math.sqrt(gx * gx + gy * gy + gz * gz);
		double pitch = Math.asin(gy / distance), yaw = Math.atan2(gx, gz);
		for (int tick = 0; tick < 13; tick++) {
			if (tick < 12) {
				yaw += Math.toRadians(3.0);
			}
			double tx = eyeX + Math.sin(yaw) * Math.cos(pitch) * distance;
			double ty = eyeY + Math.sin(pitch) * distance;
			double tz = eyeZ + Math.cos(yaw) * Math.cos(pitch) * distance;
			for (int s = 0; s < 3; s++) {
				Hold.pull(bodies, part, tx, ty, tz, yaw);
				// as the game does (BodyHandling, ServerRagdolls): a body at rest is woken when it is held
				placed.island().wake();
				w.step();
			}
		}
		Hold.release(bodies, part);
		return Math.hypot(torso.x - restX, torso.z - restZ);
	}

	@Test
	void aBodyFollowsWhicheverPartIsHeld() {
		Rig.Placed placed = RigBook.find("minecraft:zombie", false).place(0.5, 0.0, 0.5, 0.0, 1.0, 70.0);
		// Every part, in eight poses, with the solve the game uses on Medium and the lighter one it falls back to when a
		// tick runs over budget, looked at from as high as a player's eyes are above a body lying on the ground. Carried
		// round rigidly, the torso would move 1.36 blocks; the self-test (which aims at the torso) asks for more than 0.8.
		// Held by any part it is carried nearly that far: the rest of the body is drawn round with the grip (Hold).
		double leastCore = Double.MAX_VALUE, leastLimb = Double.MAX_VALUE;
		String worstCore = "", worstLimb = "";
		for (int substeps = 2; substeps <= 3; substeps++) {
			for (int way = 0; way < 8; way++) {
				for (int part = 0; part < placed.bodies().length; part++) {
					for (double eye : new double[] {1.0, 1.5}) {
						double carried = torsoCarried(part, substeps, way * Math.PI / 4.0, eye);
						String what = String.format(java.util.Locale.ROOT, "part %d, %d substeps, fallen way %d, eyes %.1f up: %.2f", part, substeps, way, eye, carried);
						if (part <= 1 && carried < leastCore) {
							leastCore = carried;
							worstCore = what;
						} else if (part > 1 && carried < leastLimb) {
							leastLimb = carried;
							worstLimb = what;
						}
					}
				}
			}
		}
		System.out.println("torso carried least, held by the torso or head: " + worstCore + "; by a limb: " + worstLimb);
		assertTrue(leastCore > 1.0, "held by the torso or the head, the torso was carried too little: " + worstCore);
		assertTrue(leastLimb > 1.0, "held by a limb, the torso was carried too little: " + worstLimb);
	}

	@Test
	void letGoTheBodyWeighsWhatItDid() {
		Rig.Placed placed = RigBook.find("minecraft:zombie", false).place(0.5, 0.0, 0.5, 0.0, 1.0, 70.0);
		Body[] bodies = placed.bodies();
		Hold.pull(bodies, 2, 0.0, 1.0, 0.0, 0.0);
		Hold.release(bodies, 2);
		for (Body b : bodies) {
			assertTrue(b.heldWeight == 1.0, "a part still weighs more after it was let go");
		}
	}

	@Test
	void aThrownBodyFollowsToo() {
		// Thrown and tumbled first (as the self-test's wind charge throws its body), in 400 poses: held by the torso or
		// the head the body comes round with the holder; held by a limb it comes along too, if less in the oddest poses.
		// One pose in a few hundred lies with its torso out ahead of the held head, on the side the holder turns to: the
		// head goes the whole way round but passes the torso on it, so the torso has less far to go (throw 142).
		double leastCore = Double.MAX_VALUE, leastLimb = Double.MAX_VALUE;
		String worstCore = "", worstLimb = "";
		int shortCore = 0;
		for (long seed = 100; seed < 500; seed++) {
			for (int substeps = 2; substeps <= 3; substeps++) {
				for (int part = 0; part < 6; part++) {
					double carried = torsoCarried(part, substeps, seed, 1.5);
					String what = String.format(java.util.Locale.ROOT, "part %d, %d substeps, throw %d: %.2f", part, substeps, seed, carried);
					shortCore += part <= 1 && carried <= 1.0 ? 1 : 0;
					if (part <= 1 && carried < leastCore) {
						leastCore = carried;
						worstCore = what;
					} else if (part > 1 && carried < leastLimb) {
						leastLimb = carried;
						worstLimb = what;
					}
				}
			}
		}
		System.out.println("thrown, torso carried least, held by the torso or head: " + worstCore + "; by a limb: " + worstLimb);
		assertTrue(shortCore <= 2 && leastCore > 0.75, "thrown, held by the torso or the head, the torso was carried too little " + shortCore + " times: " + worstCore);
		assertTrue(leastLimb > 0.75, "thrown, held by a limb, the torso was carried too little: " + worstLimb);
	}
}
