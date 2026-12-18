package com.frostfleee.lib.server;

import com.frostfleee.lib.physics.Body;
import com.frostfleee.lib.physics.PhysicsWorld;
import com.frostfleee.lib.rig.Rig;
import com.frostfleee.lib.rig.RigBook;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Living ragdolls (a zombie or a player gone limp: no reflexes, the water of ServerRagdolls' living bodies) dropped
 * into a shaft one block wide, full of water over soul sand, the glass given block by block: facing any way, falling
 * in at any speed and spin, with the column there or forming 15 ticks in, each rises with the column within 3 seconds.
 * A zombie's arms, straight out, wedged across the shaft and the walls' grip held it under: 16 of 300 with two
 * substeps, 28 with three, before a part in a bubble column kept a tenth of a wall's grip (1.2.3).
 */
class LimpBubbleShaftTest {
	private static double heightAfter(Random random, int substeps, StringBuilder log) {
		PhysicsWorld w = new PhysicsWorld();
		w.colliders = (x0, y0, z0, x1, y1, z1, out) -> {
			for (int y = -1; y <= 7; y++) {
				for (int z = -1; z <= 1; z++) {
					for (int x = -1; x <= 1; x++) {
						if (y == -1) {
							out.add(x, -1, z, x + 1, x == 0 && z == 0 ? -0.125 : 0, z + 1, 0.8, 0);
						} else if (x != 0 || z != 0) {
							out.add(x, y, z, x + 1, y + 1, z + 1, 0.8, 0);
						}
					}
				}
			}
		};
		w.substeps = substeps;
		String mob = random.nextBoolean() ? "minecraft:zombie" : "minecraft:player";
		Rig rig = RigBook.find(mob, false);
		double yaw = random.nextDouble() * 360.0, startY = random.nextDouble() * 2.0;
		Rig.Placed placed = rig.place(0.5, startY, 0.5, yaw, 1.0, 70.0);
		w.add(placed.island());
		double vx = random.nextGaussian() * 0.5, vy = -random.nextDouble() * 3.0, vz = random.nextGaussian() * 0.5;
		double spin = random.nextGaussian() * 1.5;
		for (Body b : placed.bodies()) {
			b.vx = vx;
			b.vy = vy;
			b.vz = vz;
			b.wx = spin;
		}
		Body torso = placed.bodies()[0];
		boolean column = random.nextBoolean();
		for (int tick = 1; tick <= 60; tick++) {
			for (Body b : placed.bodies()) {
				if (b.y >= 7.0 || b.x < 0.0 || b.x > 1.0 || b.z < 0.0 || b.z > 1.0) {
					b.lift = b.fluidDrag = b.fluidSpinDrag = b.flowY = 0.0;
					continue;
				}
				double under = Math.max(0.0, Math.min(1.0, (Math.floor(b.y) + 1.0 - (b.y - b.halfHeight())) / (2.0 * b.halfHeight())));
				b.lift = 34.0 * under;
				b.fluidDrag = 2.5 * under;
				b.fluidSpinDrag = 2.0 * under;
				b.flowY = column || tick >= 15 ? 14.0 : 0.0;
			}
			if (placed.island().asleep) {
				placed.island().wake();
			}
			for (int step = 0; step < ServerRagdolls.STEPS_PER_TICK; step++) {
				w.step();
			}
		}
		if (torso.y < 5.0) {
			log.append(String.format(java.util.Locale.ROOT, "%n   %s yaw %.0f startY %.1f v %.2f %.2f %.2f spin %.2f column %s: torso %.2f; parts:", mob, yaw, startY, vx, vy, vz, spin, column, torso.y));
			for (Body b : placed.bodies()) {
				log.append(String.format(java.util.Locale.ROOT, " [%.2f %.2f %.2f]", b.x, b.y, b.z));
			}
		}
		return torso.y;
	}

	@Test
	void livingRagdollsInABubbleColumnOneBlockWideRise() {
		for (int substeps = 2; substeps <= 3; substeps++) {
			Random random = new Random(11);
			int stuck = 0;
			StringBuilder log = new StringBuilder();
			for (int trial = 0; trial < 300; trial++) {
				if (heightAfter(random, substeps, log) < 5.0) {
					stuck++;
				}
			}
			assertEquals(0, stuck, substeps + " substeps: bodies held under the water:" + log);
		}
	}
}
