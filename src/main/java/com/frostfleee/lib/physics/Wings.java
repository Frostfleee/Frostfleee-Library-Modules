package com.frostfleee.lib.physics;

/**
 * A pair of folded elytra wings as a part of their own: a thin box on the wearer's back, from the shoulders down,
 * held there by a joint that hardly gives. The elytra is still drawn with the torso; this part only gives it a shape
 * of its own in the world, so the wings stop at a wall or the ground, and the body's own arms and legs stop at
 * them, instead of passing through.
 */
public final class Wings {
	/** Half the wings' size for a mob 1.8 blocks tall: their width, length down the back, and thickness. */
	private static final double HALF_WIDTH = 0.36, HALF_LENGTH = 0.55, HALF_THICKNESS = 0.07;
	/** The wings' share of the torso's mass. */
	private static final double MASS_SHARE = 0.08;
	/** How far the joint lets the wings tilt or turn against the back, in radians. */
	private static final double GIVE = 0.06;

	private Wings() {
	}

	/**
	 * Makes the wings for a torso as it is placed now, the wearer facing {@code yawDegrees} (the game's body yaw).
	 *
	 * @param size the wearer's height over 1.8 (a baby's wings are smaller)
	 * @return the joint; its {@code b} is the wings' part
	 */
	public static Joint onBack(Body torso, double yawDegrees, double size) {
		torso.refresh();
		double yaw = Math.toRadians(yawDegrees);
		// The game's facing: forward is (-sin yaw, 0, cos yaw), so the back is the opposite way.
		double backX = Math.sin(yaw), backZ = -Math.cos(yaw);
		double rightX = -backZ, rightZ = backX;
		double behind = reach(torso, backX, 0.0, backZ), top = reach(torso, 0.0, 1.0, 0.0);
		double hx = HALF_WIDTH * size, hy = HALF_LENGTH * size, hz = HALF_THICKNESS * size;
		// The wings' own Z is the back direction: a turn about Y by (pi - yaw) carries +Z there.
		double turn = Math.PI - yaw;
		Body wings = new Body().box(hx, hy, hz, Math.max(0.05, torso.mass * MASS_SHARE))
				.position(torso.x + backX * (behind + hz), torso.y + top - hy, torso.z + backZ * (behind + hz))
				.rotation(0.0, Math.sin(turn / 2.0), 0.0, Math.cos(turn / 2.0));
		wings.friction = torso.friction;
		wings.restitution = 0.0;
		wings.linearDrag = torso.linearDrag;
		wings.angularDrag = torso.angularDrag;
		wings.velocity(torso.vx, torso.vy, torso.vz);
		// Hung at the top of the back, pointing down the back, with the wearer's right as the reference.
		return Joint.ball(torso, wings, torso.x + backX * behind, torso.y + top, torso.z + backZ * behind, 0.0, -1.0, 0.0, rightX, 0.0, rightZ)
				.swing(-GIVE, GIVE, -GIVE, GIVE).twist(-GIVE, GIVE).damping(10.0);
	}

	/** How far the body's box reaches from its centre along a world direction. */
	private static double reach(Body b, double dx, double dy, double dz) {
		return b.hx * Math.abs(b.r00 * dx + b.r10 * dy + b.r20 * dz) + b.hy * Math.abs(b.r01 * dx + b.r11 * dy + b.r21 * dz)
				+ b.hz * Math.abs(b.r02 * dx + b.r12 * dy + b.r22 * dz);
	}
}
