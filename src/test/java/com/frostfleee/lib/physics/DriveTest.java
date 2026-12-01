package com.frostfleee.lib.physics;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostfleee.lib.rig.Rig;
import com.frostfleee.lib.rig.RigBook;
import org.junit.jupiter.api.Test;

/**
 * A piston moves the part of a body it reaches: a zombie lying on the ground, one part at a time driven at a piston's
 * speed for the two ticks a piston moves, is pushed along, whichever part it is, instead of the joints to the rest of the
 * body taking the push back.
 */
class DriveTest {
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

	/** How far the part driven got along the push, in blocks. */
	private static double driven(int part) {
		PhysicsWorld w = new PhysicsWorld();
		w.colliders = ground();
		w.substeps = 3;
		Rig.Placed placed = RigBook.find("minecraft:zombie", false).place(0.5, 0.0, 0.5, 0.0, 1.0, 70.0);
		w.add(placed.island());
		Body[] bodies = placed.bodies();
		for (Body b : bodies) {
			b.vx += 2.0;
		}
		for (int step = 0; step < 20 * 3; step++) {
			w.step();
		}
		Body b = bodies[part];
		double from = b.z;
		for (int tick = 0; tick < 20; tick++) {
			Drive.clear(bodies);
			if (tick < 2) {
				Drive.drive(bodies, b, 0.0, 0.0, 1.0, 11.0);
				placed.island().wake();
			}
			for (int s = 0; s < 3; s++) {
				w.step();
			}
		}
		Drive.clear(bodies);
		return b.z - from;
	}

	@Test
	void aPistonMovesWhicheverPartItReaches() {
		Rig.Placed placed = RigBook.find("minecraft:zombie", false).place(0.5, 0.0, 0.5, 0.0, 1.0, 70.0);
		StringBuilder moved = new StringBuilder();
		double least = Double.MAX_VALUE;
		for (int part = 0; part < placed.bodies().length; part++) {
			double got = driven(part);
			moved.append(String.format(java.util.Locale.ROOT, " %d: %.2f", part, got));
			least = Math.min(least, got);
		}
		System.out.println("part pushed along, by part:" + moved);
		assertTrue(least > 0.5, "a piston moved some part too little:" + moved);
	}
}
