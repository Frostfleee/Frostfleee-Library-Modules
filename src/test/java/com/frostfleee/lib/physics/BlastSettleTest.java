package com.frostfleee.lib.physics;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostfleee.lib.rig.Rig;
import com.frostfleee.lib.rig.RigBook;
import java.util.Locale;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * A lying body thrown by a blast does not end up with a leg folded through itself, twitching for good. Before
 * PhysicsWorld.projectSwing, of 2000 bodies each, 7 zombies and 504 skeletons ended with a limb over 20 degrees past its
 * stop, and 7 zombies, 177 skeletons and 4 cows were still shaking after five seconds.
 */
class BlastSettleTest {
	private static final int BODIES = 600, LIMIT = 600, LATE = 300;

	private static final class Tally {
		int past, shaking;
		final StringBuilder where = new StringBuilder();
	}

	private static Tally blast(String id) {
		Random random = new Random(5);
		Tally tally = new Tally();
		for (int i = 0; i < BODIES; i++) {
			PhysicsWorld w = new PhysicsWorld();
			w.colliders = (x0, y0, z0, x1, y1, z1, out) -> {
				for (int bx = (int) Math.floor(x0); bx <= (int) Math.floor(x1); bx++) {
					for (int bz = (int) Math.floor(z0); bz <= (int) Math.floor(z1); bz++) {
						if (y0 < 0) {
							out.add(bx, -1, bz, bx + 1, 0, bz + 1, 0.6, 0);
						}
					}
				}
			};
			Rig.Placed placed = RigBook.find(id, false).place(0.5, 0.0, 0.5, random.nextDouble() * 360.0, 1.0, 70.0);
			Island island = w.add(placed.island());
			for (Body b : placed.bodies()) {
				b.vx += random.nextDouble() - 0.5;
				b.vz += random.nextDouble() - 0.5;
			}
			for (int s = 0; s < 120; s++) {
				w.step();
			}
			// A blast beside it and a little under it: every part is pushed away, the nearer the harder.
			double angle = random.nextDouble() * 2.0 * Math.PI, off = 0.3 + random.nextDouble() * 1.5, power = 6.0 + random.nextDouble() * 16.0;
			Body torso = placed.bodies()[0];
			double fromX = torso.x + Math.cos(angle) * off, fromZ = torso.z + Math.sin(angle) * off;
			island.wake();
			for (Body b : placed.bodies()) {
				double dx = b.x - fromX, dy = b.y + 0.3, dz = b.z - fromZ, away = Math.sqrt(dx * dx + dy * dy + dz * dz);
				double push = power * Math.max(0.0, 1.0 - away / 4.0) / away;
				b.vx += dx * push;
				b.vy += dy * push;
				b.vz += dz * push;
				b.wx += (random.nextDouble() - 0.5) * 12.0;
				b.wy += (random.nextDouble() - 0.5) * 12.0;
				b.wz += (random.nextDouble() - 0.5) * 12.0;
			}
			double[][] turn = new double[placed.bodies().length][3];
			boolean late = false;
			for (int s = 0; s < LIMIT && !island.asleep; s++) {
				w.step();
				if (s % 3 == 0) {
					// Once a game tick, as the self-test's PoseWatch: a part that turns back at over 12 degrees a tick shakes.
					for (int k = 0; k < turn.length; k++) {
						Body b = placed.bodies()[k];
						double toDegrees = Math.toDegrees(1.0) / 20.0;
						double[] now = {b.wx * toDegrees, b.wy * toDegrees, b.wz * toDegrees};
						double size = length(now), before = length(turn[k]);
						late |= s > LATE && size > 12.0 && before > 12.0
								&& now[0] * turn[k][0] + now[1] * turn[k][1] + now[2] * turn[k][2] < -0.5 * size * before;
						turn[k] = now;
					}
				}
			}
			double worst = 0.0;
			for (Joint j : island.joints) {
				worst = Math.max(worst, pastStop(j));
			}
			tally.past += worst > 20.0 ? 1 : 0;
			tally.shaking += late ? 1 : 0;
			if (late || worst > 20.0) {
				tally.where.append(String.format(Locale.ROOT, " #%d %.0f%s", i, worst, late ? " shaking" : ""));
			}
		}
		System.out.println("BLAST " + id + ": of " + BODIES + ", " + tally.past + " with a limb over 20 degrees past its stop, " + tally.shaking + " shaking after 5 s;" + tally.where);
		return tally;
	}

	private static double length(double[] v) {
		return Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
	}

	/** How far a limb is swung past the rim of its range, in degrees, measured towards the middle. */
	private static double pastStop(Joint j) {
		V3 rest = new V3().set(j.tax, j.tay, j.taz).rotate(j.a.qx, j.a.qy, j.a.qz, j.a.qw);
		V3 ref = new V3().set(j.sax, j.say, j.saz).rotate(j.a.qx, j.a.qy, j.a.qz, j.a.qw);
		V3 limb = new V3().set(j.tbx, j.tby, j.tbz).rotate(j.b.qx, j.b.qy, j.b.qz, j.b.qw);
		double cx = rest.y * limb.z - rest.z * limb.y, cy = rest.z * limb.x - rest.x * limb.z, cz = rest.x * limb.y - rest.y * limb.x;
		double sin = Math.sqrt(cx * cx + cy * cy + cz * cz);
		if (j.type != Joint.Type.BALL || sin < 1.0e-9) {
			return 0.0;
		}
		double ox = rest.y * ref.z - rest.z * ref.y, oy = rest.z * ref.x - rest.x * ref.z, oz = rest.x * ref.y - rest.y * ref.x;
		double c1 = (cx * ref.x + cy * ref.y + cz * ref.z) / sin, c2 = (cx * ox + cy * oy + cz * oz) / sin;
		double l1 = c1 >= 0.0 ? j.swing1Hi : -j.swing1Lo, l2 = c2 >= 0.0 ? j.swing2Hi : -j.swing2Lo;
		return Math.toDegrees(Math.atan2(sin, rest.x * limb.x + rest.y * limb.y + rest.z * limb.z) - 1.0 / Math.sqrt(c1 * c1 / (l1 * l1) + c2 * c2 / (l2 * l2)));
	}

	@Test
	void zombiesLieStill() {
		Tally tally = blast("minecraft:zombie");
		assertTrue(tally.past == 0 && tally.shaking == 0, "limbs past their stops " + tally.past + ", shaking " + tally.shaking + ":" + tally.where);
	}

	@Test
	void cowsLieStill() {
		Tally tally = blast("minecraft:cow");
		assertTrue(tally.past == 0 && tally.shaking <= 2, "limbs past their stops " + tally.past + ", shaking " + tally.shaking + ":" + tally.where);
	}

	/** Thin legs, and a body that can come to rest balanced on its head with them in the air: a few still swing there. */
	@Test
	void almostAllWholeSkeletonsLieStill() {
		Tally tally = blast("minecraft:skeleton");
		assertTrue(tally.past <= BODIES / 50 && tally.shaking <= BODIES / 100, "limbs past their stops " + tally.past + ", shaking " + tally.shaking + ":" + tally.where);
	}
}
