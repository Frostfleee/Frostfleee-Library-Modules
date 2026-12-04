package com.frostfleee.lib.server;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.frostfleee.lib.client.Reflexes;
import com.frostfleee.lib.core.JointPose;
import com.frostfleee.lib.core.JointRole;
import com.frostfleee.lib.core.RagdollConfig;
import com.frostfleee.lib.physics.Body;
import com.frostfleee.lib.physics.Joint;
import com.frostfleee.lib.physics.PhysicsWorld;
import com.frostfleee.lib.rig.Rig;
import com.frostfleee.lib.rig.RigBook;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A zombie killed in a glass shaft one block wide, full of water over soul sand, as the server starts its corpse:
 * standing, still, facing the way the zombie faced, with its fall reflexes, the walls given block by block as
 * BlockColliders gives them. Facing every way, it rises with the bubble column. A zombie is a block wide across its
 * arms, and the Ragdoll Stuff self-test's corpse on Quilt 26.1.2 (2026-12-03) stayed under at a torso height of 1.37:
 * the seams between the wall's blocks held its parts (8 facings in 120 stuck with two substeps, 12 with three).
 */
class CorpseBubbleShaftTest {
	private static Reflexes reflexes(Rig rig, Rig.Placed placed) {
		List<Reflexes.Fibre> fibres = new ArrayList<>();
		for (Rig.Reflex reflex : rig.reflexes()) {
			Joint joint = placed.joints()[reflex.link()];
			Body a = joint.a, b = joint.b;
			double reach = Math.sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y) + (a.z - b.z) * (a.z - b.z));
			double[] r = reflex.rest();
			fibres.add(new Reflexes.Fibre(joint, JointRole.valueOf(reflex.role()), JointPose.Side.valueOf(reflex.side()), reflex.hinge(), reflex.nested(),
					new float[] {(float) r[0], (float) r[1], (float) r[2]}, Reflexes.weightTorque(b.mass, reach * 0.5)));
		}
		double[] t = rig.torsoRest();
		return new Reflexes(fibres, new float[] {(float) t[0], (float) t[1], (float) t[2]}, 1L);
	}

	/** The torso's height above the soul sand 45 ticks after the death; the column forms 15 ticks in. */
	private static double heightAfter(double yaw, int substeps) {
		PhysicsWorld w = new PhysicsWorld();
		// Glass round the shaft (x 0 to 1, z 0 to 1) up to y 8, stone under the glass, soul sand (14/16 high) under the shaft.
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
		Rig rig = RigBook.find("minecraft:zombie", false);
		Rig.Placed placed = rig.place(0.5, 0.0, 0.5, yaw, 1.0, 70.0);
		w.add(placed.island());
		Reflexes reflexes = reflexes(rig, placed);
		RagdollConfig config = new RagdollConfig();
		Body torso = placed.bodies()[0];
		for (int tick = 1; tick <= 45; tick++) {
			Body[] bodies = placed.bodies();
			for (int i = 0; i < bodies.length; i++) {
				Body b = bodies[i];
				// As ServerRagdolls.fluids: the water of the block the part's middle is in, none in the glass or above y 7.
				if (b.y >= 7.0 || b.x < 0.0 || b.x > 1.0 || b.z < 0.0 || b.z > 1.0) {
					b.lift = b.fluidDrag = b.fluidSpinDrag = b.flowY = 0.0;
					continue;
				}
				double under = Math.max(0.0, Math.min(1.0, (Math.floor(b.y) + 1.0 - (b.y - b.halfHeight())) / (2.0 * b.halfHeight())));
				Corpses.fluid(b, JointRole.valueOf(rig.parts()[i].role()), i == 0, false, under, 0, config);
				b.flowY = tick >= 15 ? 14.0 : 0.0;
			}
			if (placed.island().asleep) {
				placed.island().wake();
			}
			reflexes.update(torso, tick, config);
			for (int step = 0; step < ServerRagdolls.STEPS_PER_TICK; step++) {
				w.step();
			}
		}
		return torso.y;
	}

	@Test
	void aCorpseInABubbleColumnOneBlockWideRisesFacingAnyWay() {
		for (int substeps = 2; substeps <= 3; substeps++) {
			int stuck = 0;
			StringBuilder where = new StringBuilder();
			for (int yaw = 0; yaw < 360; yaw += 3) {
				double height = heightAfter(yaw, substeps);
				if (height < 5.0) {
					stuck++;
					where.append(String.format(java.util.Locale.ROOT, " (facing %d: %.2f)", yaw, height));
				}
			}
			assertEquals(0, stuck, substeps + " substeps: corpses held under the water:" + where);
		}
	}
}
