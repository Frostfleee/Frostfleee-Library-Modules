package com.frostfleee.lib.physics;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostfleee.lib.rig.Rig;
import com.frostfleee.lib.rig.RigBook;
import org.junit.jupiter.api.Test;

/**
 * Ragdoll Deaths GitHub issue 4: creepers that die next to terrain. A creeper's model is longer than its hitbox (its legs
 * reach 0.375 from its middle, its hitbox 0.3), so one that stands against a wall has its feet a little inside the wall
 * when it dies. Its body, falling every way against a wall, into an inside corner, beside a fence post and off a ledge,
 * must not end inside a block, must not be pulled apart, must come to rest, and must not lie with a leg folded past its
 * stop.
 */
class CreeperTerrainTest {
	/** A floor at y 0, and the setup's blocks (each {x0, y0, z0, x1, y1, z1}). */
	private static ColliderProvider world(double[][] blocks) {
		return (x0, y0, z0, x1, y1, z1, out) -> {
			for (int bx = (int) Math.floor(x0); bx <= (int) Math.floor(x1); bx++) {
				for (int bz = (int) Math.floor(z0); bz <= (int) Math.floor(z1); bz++) {
					if (y0 < 0) {
						out.add(bx, -1, bz, bx + 1, 0, bz + 1, 0.6, 0);
					}
				}
			}
			for (double[] b : blocks) {
				if (b[3] >= x0 && b[0] <= x1 && b[4] >= y0 && b[1] <= y1 && b[5] >= z0 && b[2] <= z1) {
					out.add(b[0], b[1], b[2], b[3], b[4], b[5], 0.6, 0);
				}
			}
		};
	}

	private static boolean inside(Body b, double[][] blocks) {
		if (b.y < -0.03) {
			return true;
		}
		for (double[] k : blocks) {
			if (b.x > k[0] + 0.03 && b.x < k[3] - 0.03 && b.y > k[1] + 0.03 && b.y < k[4] - 0.03 && b.z > k[2] + 0.03 && b.z < k[5] - 0.03) {
				return true;
			}
		}
		return false;
	}

	/** The widest a joint may swing, in degrees, by its limits. */
	private static double reach(Joint j) {
		return Math.toDegrees(Math.max(Math.max(-j.swing1Lo, j.swing1Hi), Math.max(-j.swing2Lo, j.swing2Hi)));
	}

	private record Outcome(boolean inside, double gap, double restSeconds, double pastStop, double worstSwingPast) {
	}

	/**
	 * One creeper standing at (x, y, z) facing yaw, tipped over towards angle (radians) with the slump a death gives (or
	 * a blow of the given speed), among the blocks.
	 */
	private static Outcome fall(double[][] blocks, double x, double y, double z, double yaw, double angle, double speed) {
		PhysicsWorld w = new PhysicsWorld();
		w.colliders = world(blocks);
		w.substeps = 3;
		Rig.Placed placed = RigBook.find("minecraft:creeper", false).place(x, y, z, yaw, 1.0, 35.0);
		w.add(placed.island());
		Body torso = placed.bodies()[0];
		double dx = Math.cos(angle), dz = Math.sin(angle);
		for (Body b : placed.bodies()) {
			b.vx += dx * speed;
			b.vz += dz * speed;
		}
		// The slump: the body tips over its feet, faster at the top.
		torso.applyImpulse(dx * 1.5 * torso.mass, 0.0, dz * 1.5 * torso.mass, torso.x, torso.y + 0.3, torso.z);
		boolean inside = false;
		double gap = 0.0, worstPast = 0.0;
		int still = 0, restStep = -1;
		int steps = 20 * 60;
		for (int step = 0; step < steps; step++) {
			w.step();
			for (Body b : placed.bodies()) {
				// a foot that starts in the wall is allowed its first moments to come out
				inside |= step > 30 && inside(b, blocks);
			}
			for (Joint j : placed.joints()) {
				gap = Math.max(gap, j.separation());
				worstPast = Math.max(worstPast, Math.toDegrees(j.swingAngle()) - reach(j));
			}
			double v = Math.sqrt(torso.vx * torso.vx + torso.vy * torso.vy + torso.vz * torso.vz);
			still = placed.island().asleep || v < 0.3 ? still + 1 : 0;
			if (still >= 60 && restStep < 0) {
				restStep = step - 59;
			}
		}
		double pastStop = 0.0;
		for (Joint j : placed.joints()) {
			pastStop = Math.max(pastStop, Math.toDegrees(j.swingAngle()) - reach(j));
		}
		return new Outcome(inside, gap, restStep < 0 ? steps / 60.0 : restStep / 60.0, pastStop, worstPast);
	}

	@Test
	void creepersFallingAgainstTerrainStayWholeAndOutOfTheBlocks() {
		// A wall north of the creeper (z 0 to -1, 3 high), an inside corner (that wall and one east of it), a fence post
		// (0.25 thick, 1.5 high) and a ledge it stands on, one block up. The creeper stands with its hitbox touching.
		double[][] wall = {{-2, 0, -1, 3, 3, 0}};
		double[][] corner = {{-2, 0, -1, 3, 3, 0}, {1, 0, -1, 2, 3, 3}};
		double[][] post = {{0.375, 0, -0.25, 0.625, 1.5, 0}};
		double[][] ledge = {{0, 0, 0, 1, 1, 1}};
		Object[][] setups = {{"wall", wall, 0.5, 0.0, 0.31}, {"corner", corner, 0.69, 0.0, 0.31}, {"fence post", post, 0.5, 0.0, 0.31}, {"ledge", ledge, 0.5, 1.0, 0.5}};
		StringBuilder failures = new StringBuilder();
		for (Object[] s : setups) {
			double[][] blocks = (double[][]) s[1];
			int count = 0, insides = 0;
			double worstGap = 0.0, slowest = 0.0, worstPast = 0.0, worstTransient = 0.0;
			String where = "";
			for (double yaw = 0.0; yaw < 360.0; yaw += 45.0) {
				for (double angle = 0.0; angle < Math.PI * 2.0; angle += Math.PI / 4.0) {
					for (double speed : new double[] {0.0, 3.0}) {
						Outcome o = fall(blocks, (Double) s[2], (Double) s[3], (Double) s[4], yaw, angle, speed);
						count++;
						insides += o.inside ? 1 : 0;
						if (o.restSeconds > slowest) {
							where = String.format(java.util.Locale.ROOT, " (slowest: yaw %.0f, angle %.2f, speed %.0f)", yaw, angle, speed);
						}
						worstGap = Math.max(worstGap, o.gap);
						slowest = Math.max(slowest, o.restSeconds);
						worstPast = Math.max(worstPast, o.pastStop);
						worstTransient = Math.max(worstTransient, o.worstSwingPast);
					}
				}
			}
			String line = String.format(java.util.Locale.ROOT, "CREEPER %s: %d throws, %d ended a part inside a block, joint gap at most %.3f, at rest after %.1f s at the slowest, "
					+ "a leg lying at most %.0f degrees past its stop (%.0f on the way)%s", s[0], count, insides, worstGap, slowest, worstPast, worstTransient, where);
			System.out.println(line);
			if (insides > 0 || worstGap > 0.2 || slowest > 6.0 || worstPast > 15.0) {
				failures.append('\n').append(line);
			}
		}
		assertTrue(failures.length() == 0, "creeper bodies against terrain:" + failures);
	}
}
