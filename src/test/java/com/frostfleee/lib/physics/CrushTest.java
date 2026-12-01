package com.frostfleee.lib.physics;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostfleee.lib.rig.Rig;
import com.frostfleee.lib.rig.RigBook;
import org.junit.jupiter.api.Test;

/**
 * A heavy body falling onto a light one, pressing it into the ground (a dead horse rolling onto a dead wolf, as in
 * the self-test's rows of mobs): the light body is squeezed out, never shot away.
 */
class CrushTest {
	/** Masses the way the game gives them: a zombie's 70 for its box, the others by their boxes' volume. */
	private static double mass(double width, double height) {
		return 70.0 * width * width * height / (0.6 * 0.6 * 1.95);
	}

	private static ColliderProvider floor() {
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

	/** The lowest any part of the light body went in the last run (the floor is one block thick, from -1 to 0). */
	static double lowest;

	/** The fastest any part of the light body moves while the heavy one falls and rolls onto it. */
	static double worstSpeed(String heavyId, double heavyWidth, double heavyHeight, String lightId, double lightWidth, double lightHeight,
			double dx, double dz, double yaw, double push, int substeps) {
		PhysicsWorld w = new PhysicsWorld();
		w.colliders = floor();
		w.substeps = substeps;
		Rig.Placed light = RigBook.find(lightId, false).place(0.0, 0.0, 0.0, yaw * 0.7, 1.0, mass(lightWidth, lightHeight));
		Rig.Placed heavy = RigBook.find(heavyId, false).place(dx, 0.0, dz, yaw, 1.0, mass(heavyWidth, heavyHeight));
		w.add(light.island());
		w.add(heavy.island());
		// The heavy body tips over toward the light one.
		double len = Math.hypot(dx, dz);
		for (Body b : heavy.bodies()) {
			b.velocity(-dx / len * push * (b.y / heavyHeight), 0.0, -dz / len * push * (b.y / heavyHeight));
		}
		double worst = 0.0;
		for (int i = 0; i < 60 * 8; i++) {
			w.step();
			for (Body b : light.bodies()) {
				worst = Math.max(worst, Math.sqrt(b.vx * b.vx + b.vy * b.vy + b.vz * b.vz));
				lowest = Math.min(lowest, b.y);
			}
		}
		return worst;
	}

	@Test
	void aHorseFallingOnAWolfDoesNotShootItAway() {
		double worst = 0.0;
		String where = "";
		for (int substeps = 3; substeps <= 4; substeps++) {
			for (double dx = 0.6; dx <= 2.2; dx += 0.4) {
				for (double dz = -0.6; dz <= 0.6; dz += 0.3) {
					for (double yaw = 0.0; yaw < 360.0; yaw += 45.0) {
						for (double push = 1.0; push <= 4.0; push += 1.5) {
							double speed = worstSpeed("minecraft:horse", 1.3965, 1.6, "minecraft:wolf", 0.6, 0.85, dx, dz, yaw, push, substeps);
							if (speed > worst) {
								worst = speed;
								where = String.format(java.util.Locale.ROOT, "dx %.1f dz %.1f yaw %.0f push %.1f substeps %d", dx, dz, yaw, push, substeps);
							}
						}
					}
				}
			}
		}
		System.out.println("CRUSH worst " + worst + " at " + where);
		// The heavy body placed right on top of the light one (it rolled onto it), the way the self-test's horse lay on its wolf.
		double sunk = 0.0;
		String deepest = "";
		for (int substeps = 3; substeps <= 4; substeps++) {
			for (double dx = 0.0; dx <= 0.61; dx += 0.15) {
				for (double dz = -0.4; dz <= 0.41; dz += 0.2) {
					for (double yaw = 0.0; yaw < 360.0; yaw += 30.0) {
						lowest = 0.0;
						double speed = worstSpeed("minecraft:horse", 1.3965, 1.6, "minecraft:wolf", 0.6, 0.85, dx + 0.001, dz, yaw, 0.0, substeps);
						String at = String.format(java.util.Locale.ROOT, "on top dx %.2f dz %.1f yaw %.0f substeps %d", dx, dz, yaw, substeps);
						if (speed > worst) {
							worst = speed;
							where = at;
						}
						if (lowest < sunk) {
							sunk = lowest;
							deepest = at;
						}
					}
				}
			}
		}
		System.out.println("CRUSH on top: worst " + worst + " at " + where + "; lowest part " + sunk + " at " + deepest);
		assertTrue(sunk > -1.0, "a part of the wolf was pushed through the one-block floor, to " + sunk + " (" + deepest + ")");
		assertTrue(worst < 25.0, "the wolf was shot away at " + worst + " blocks a second (" + where + ")");
	}

	@Test
	void aHeavyBoxOnAThinLightOneDoesNotPushItThroughTheFloor() {
		double worst = 0.0, sunk = 0.0;
		String where = "";
		for (int substeps = 3; substeps <= 4; substeps++) {
			for (double heavyMass = 50.0; heavyMass <= 400.0; heavyMass *= 2.0) {
				for (double drop = 0.0; drop <= 1.5; drop += 0.5) {
					for (double tilt = 0.0; tilt <= 0.6; tilt += 0.3) {
						PhysicsWorld w = new PhysicsWorld();
						w.colliders = floor();
						w.substeps = substeps;
						Body thin = new Body().box(0.06, 0.06, 0.3, 1.5).position(0.5, 0.06, 0.5);
						Body heavy = new Body().box(0.35, 0.35, 0.6, heavyMass).position(0.5 + tilt * 0.3, 0.12 + 0.35 + drop, 0.5);
						heavy.velocity(0.0, -drop * 4.0, 0.0);
						w.add(new Island(new Body[] {thin}, new Joint[0]));
						w.add(new Island(new Body[] {heavy}, new Joint[0]));
						for (int i = 0; i < 60 * 4; i++) {
							w.step();
							double v = Math.sqrt(thin.vx * thin.vx + thin.vy * thin.vy + thin.vz * thin.vz);
							if (v > worst || thin.y < sunk) {
								where = String.format(java.util.Locale.ROOT, "mass %.0f drop %.1f tilt %.1f substeps %d", heavyMass, drop, tilt, substeps);
							}
							worst = Math.max(worst, v);
							sunk = Math.min(sunk, thin.y);
						}
					}
				}
			}
		}
		System.out.println("CRUSH boxes: fastest " + worst + ", lowest " + sunk + " (" + where + ")");
		assertTrue(sunk > -0.2 && worst < 25.0, "the thin box was pushed into the floor or shot away: lowest " + sunk + ", fastest " + worst + " (" + where + ")");
	}

	/**
	 * A heavy body that came to rest on a light one while the light one was asleep (frozen, so it held the heavy one's
	 * whole weight), then the light one wakes: the push that held the heavy body up must not carry over onto it.
	 */
	@Test
	void aSleeperWokenUnderAHeavyBodyIsNotShotAway() {
		double worst = 0.0, sunk = 0.0;
		for (double heavyMass = 50.0; heavyMass <= 400.0; heavyMass *= 2.0) {
			PhysicsWorld w = new PhysicsWorld();
			w.colliders = floor();
			// The heavy body is listed first (it died first), so the contact between them is the heavy body's own.
			Body heavy = new Body().box(0.35, 0.35, 0.6, heavyMass).position(20.5, 0.35, 0.5);
			w.add(new Island(new Body[] {heavy}, new Joint[0]));
			Body thin = new Body().box(0.06, 0.06, 0.3, 1.5).position(0.5, 0.06, 0.5);
			Island light = w.add(new Island(new Body[] {thin}, new Joint[0]));
			for (int i = 0; i < 60 * 2 && !light.asleep; i++) {
				w.step();
			}
			assertTrue(light.asleep, "the thin box falls asleep");
			// Laid on it gently, slower than anything that wakes a sleeper.
			heavy.island.wake();
			heavy.position(0.5, 0.12 + 0.35 + 0.005, 0.5).velocity(0.0, 0.0, 0.0);
			// Woken while the heavy one still rests on it, before that one falls asleep too.
			for (int i = 0; i < 20; i++) {
				w.step();
			}
			assertTrue(light.asleep && !heavy.island.asleep, "the heavy body rests, awake, on the sleeping one");
			light.wake();
			for (int i = 0; i < 60 * 2; i++) {
				w.step();
				worst = Math.max(worst, Math.sqrt(thin.vx * thin.vx + thin.vy * thin.vy + thin.vz * thin.vz));
				sunk = Math.min(sunk, thin.y);
			}
		}
		System.out.println("CRUSH woken sleeper: fastest " + worst + ", lowest " + sunk);
		assertTrue(sunk > -0.2 && worst < 25.0, "the woken thin box was pushed into the floor or shot away: lowest " + sunk + ", fastest " + worst);
	}
}
