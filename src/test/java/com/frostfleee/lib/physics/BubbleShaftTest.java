package com.frostfleee.lib.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.frostfleee.lib.rig.Rig;
import com.frostfleee.lib.rig.RigBook;
import org.junit.jupiter.api.Test;

/**
 * A body in a one-block shaft of water over soul sand rises with the bubble column, even when it came to rest standing
 * before the column formed (the game makes the column a second after the soul sand is placed) with its limbs braced
 * against the walls. At the old pull of 4 blocks a second the walls' grip held up to half of them (the 1.2.2 server
 * self-test's bubble column check).
 */
class BubbleShaftTest {
	/** The pull of a soul sand column, as FluidForces and ServerRagdolls give it. */
	private static final double LIFT = 14.0;

	private static double highest(double yaw, double angle, double slump) {
		PhysicsWorld w = new PhysicsWorld();
		w.colliders = (x0, y0, z0, x1, y1, z1, out) -> {
			out.add(-2, -1, -2, 3, 0, 3, 0.6, 0);
			out.add(-1, 0, -1, 0, 8, 2, 0.6, 0);
			out.add(1, 0, -1, 2, 8, 2, 0.6, 0);
			out.add(0, 0, -1, 1, 8, 0, 0.6, 0);
			out.add(0, 0, 1, 1, 8, 2, 0.6, 0);
		};
		w.substeps = 3;
		Rig.Placed placed = RigBook.find("minecraft:zombie", false).place(0.5, 0.0, 0.5, yaw, 1.0, 70.0);
		w.add(placed.island());
		Body torso = placed.bodies()[0];
		torso.applyImpulse(Math.cos(angle) * slump * torso.mass, 0, Math.sin(angle) * slump * torso.mass, torso.x, torso.y + 0.3, torso.z);
		double top = 0.0;
		for (int step = 0; step < 60 * 10; step++) {
			for (Body b : placed.bodies()) {
				// water up to y 7; the column forms 25 ticks in
				double under = Math.max(0.0, Math.min(1.0, (7.0 - (b.y - b.halfHeight())) / (2.0 * b.halfHeight())));
				b.lift = 34.0 * under;
				b.fluidDrag = 2.5 * under;
				b.fluidSpinDrag = 2.0 * under;
				b.flowY = under > 0.0 && step >= 75 ? LIFT : 0.0;
			}
			// as ServerRagdolls does for a body in water
			placed.island().wake();
			w.step();
			top = Math.max(top, torso.y);
		}
		return top;
	}

	@Test
	void aBodyInANarrowBubbleColumnRises() {
		int stuck = 0;
		StringBuilder where = new StringBuilder();
		for (double slump : new double[] {0.0, 0.3, 1.5}) {
			for (double yaw = 0.0; yaw < 360.0; yaw += 45.0) {
				for (double angle = 0.0; angle < Math.PI * 2.0; angle += Math.PI / 2.0) {
					double top = highest(yaw, angle, slump);
					if (top < 5.0) {
						stuck++;
						where.append(String.format(java.util.Locale.ROOT, " (slump %.1f yaw %.0f angle %.2f: up to %.1f)", slump, yaw, angle, top));
					}
				}
			}
		}
		System.out.println("BUBBLE SHAFT: " + stuck + " of 96 bodies stayed down" + where);
		assertEquals(0, stuck, "bodies held in a narrow bubble column:" + where);
	}

	@Test
	void blocksStackedStraightUpAreJoinedIntoOneBox() {
		// A wall: two columns of three blocks, collected a layer at a time from the bottom as BlockColliders does, the
		// middle block of the second of another surface (ice: kept apart), and a slab on top of the first.
		BoxBuffer boxes = new BoxBuffer();
		for (int y = 0; y < 3; y++) {
			boxes.add(0, y, 0, 1, y + 1, 1, 0.8, 0);
			boxes.add(2, y, 0, 3, y + 1, 1, y == 1 ? 0.05 : 0.8, 0);
		}
		boxes.add(0, 3, 0, 1, 3.5, 1, 0.8, 0);
		boxes.joinStacks();
		assertEquals(4, boxes.size());
		// The first column is one box from 0 to 3; the slab on it joins it too (its bottom is the column's top).
		assertEquals(0.0, boxes.data[1]);
		assertEquals(3.5, boxes.data[4]);
	}
}
