package com.frostfleee.lib.physics;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostfleee.lib.rig.Rig;
import com.frostfleee.lib.rig.RigBook;
import org.junit.jupiter.api.Test;

/**
 * Server bodies from the measured rigs come to rest: a body knocked over (the way Ragdoll Stuff throws a mob that an
 * explosion knocks limp) lies still within a few seconds, whichever way it fell, so a limp mob can get back up.
 */
class SettleTest {
	private static ColliderProvider stage() {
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

	/**
	 * Seconds until the torso lies still (slower than 0.3 blocks a second for a second, as Ragdoll Stuff waits before a
	 * limp mob gets up), or the limit if it never does; the parts still moving at the end are noted.
	 */
	static double secondsToRest(String id, double width, double height, double angle, double yaw, StringBuilder note) {
		return secondsToRest(id, width, height, angle, yaw, 3.0, 6.0, note);
	}

	static double secondsToRest(String id, double width, double height, double angle, double yaw, double speed, double up, StringBuilder note) {
		PhysicsWorld w = new PhysicsWorld();
		w.colliders = stage();
		w.substeps = 3;
		double mass = 70.0 * width * width * height / (0.6 * 0.6 * 1.95);
		Rig.Placed placed = RigBook.find(id, false).place(0.5, 0.0, 0.5, yaw, 1.0, mass);
		w.add(placed.island());
		// As Ragdoll Stuff's blow for an explosion with no place it came from: a tip a way of its own, thrown up.
		double dx = Math.cos(angle), dz = Math.sin(angle);
		for (Body b : placed.bodies()) {
			b.vx += dx * speed;
			b.vy += up;
			b.vz += dz * speed;
		}
		Body torso = placed.bodies()[0];
		Body nearest = torso;
		double best = Double.MAX_VALUE;
		for (Body b : placed.bodies()) {
			double d = (b.x - torso.x) * (b.x - torso.x) + (b.y - torso.y - 0.4) * (b.y - torso.y - 0.4) + (b.z - torso.z) * (b.z - torso.z);
			if (d < best) {
				best = d;
				nearest = b;
			}
		}
		nearest.applyImpulse(dx * speed * mass * 0.15, 0.0, dz * speed * mass * 0.15, torso.x, torso.y + 0.4, torso.z);
		int limit = 20 * 60, still = 0;
		for (int step = 0; step < limit; step++) {
			w.step();
			double v = Math.sqrt(torso.vx * torso.vx + torso.vy * torso.vy + torso.vz * torso.vz);
			still = placed.island().asleep || v < 0.3 ? still + 1 : 0;
			if (still >= 60) {
				return (step - 59) / 60.0;
			}
		}
		for (int i = 0; i < placed.bodies().length; i++) {
			Body b = placed.bodies()[i];
			double v = Math.sqrt(b.vx * b.vx + b.vy * b.vy + b.vz * b.vz);
			if (v > 0.3) {
				note.append(String.format(java.util.Locale.ROOT, " part %d (%s) at %.2f %.2f %.2f moving %.2f", i, RigBook.find(id, false).parts()[i].key(), b.x, b.y, b.z, v));
			}
		}
		return limit / 60.0;
	}

	@Test
	void knockedOverBodiesComeToRest() {
		Object[][] mobs = {{"minecraft:cow", 0.9, 1.4}, {"minecraft:pig", 0.9, 0.9}, {"minecraft:sheep", 0.9, 1.3}, {"minecraft:wolf", 0.6, 0.85},
				{"minecraft:horse", 1.3965, 1.6}, {"minecraft:zombie", 0.6, 1.95}, {"minecraft:spider", 1.4, 0.9}, {"minecraft:villager", 0.6, 1.95}};
		for (Object[] mob : mobs) {
			double worst = 0.0;
			String where = "";
			for (double yaw = 0.0; yaw < 360.0; yaw += 30.0) {
				for (double angle = 0.0; angle < Math.PI * 2.0; angle += Math.PI / 8.0) {
					StringBuilder note = new StringBuilder();
					double seconds = secondsToRest((String) mob[0], (Double) mob[1], (Double) mob[2], angle, yaw, note);
					if (seconds > worst) {
						worst = seconds;
						where = String.format(java.util.Locale.ROOT, "yaw %.0f angle %.2f%s", yaw, angle, note);
					}
				}
			}
			System.out.println("SETTLE " + mob[0] + ": torso still after " + worst + " s at the slowest (" + where + ")");
			assertTrue(worst < 10.0, "a " + mob[0] + " body's torso was still moving after " + worst + " seconds (" + where + ")");
		}
	}

	/** A player who goes limp with the ragdoll key: nothing pushes the body, it just falls from standing. */
	@Test
	void aPlayerGoingLimpComesToRest() {
		double worst = 0.0;
		String where = "";
		for (double yaw = 0.0; yaw < 360.0; yaw += 15.0) {
			for (double nudge : new double[] {0.0, 0.01, 0.1}) {
				StringBuilder note = new StringBuilder();
				double seconds = secondsToRest("minecraft:mannequin", 0.6, 1.8, yaw * 0.37, yaw, nudge, 0.0, note);
				if (seconds > worst) {
					worst = seconds;
					where = String.format(java.util.Locale.ROOT, "yaw %.0f nudge %.2f%s", yaw, nudge, note);
				}
			}
		}
		System.out.println("SETTLE limp player: torso still after " + worst + " s at the slowest (" + where + ")");
		assertTrue(worst < 3.0, "a limp player's torso was still moving after " + worst + " seconds (" + where + ")");
	}
}
