package com.frostfleee.lib.physics;

/**
 * A player's shove on a body (the right mouse button on it), the same whether the client or the server runs the body.
 * A body lying on the ground stops at once if it only slides (the ground holds it), so it is lifted off for a moment
 * and lands a block or so away; the part pushed takes a hit on top, so the body turns and tumbles as it goes.
 */
public final class Shove {
	/** The speed along the ground, the way the player looks, and the lift, in blocks a second. */
	public static final double SPEED = 4.0, LIFT = 3.0;
	/** The hit on the part pushed, as a multiple of the body's weight (kg·blocks/s per kg). */
	public static final double HIT = 3.0;

	private Shove() {
	}

	/** The speed a shove the way of this look (a unit vector) gives every part: along the ground, and up, more when looking up. */
	public static double[] speed(double lookX, double lookY, double lookZ) {
		double flat = Math.hypot(lookX, lookZ);
		double x = flat < 1.0e-6 ? 0.0 : lookX / flat * SPEED, z = flat < 1.0e-6 ? 0.0 : lookZ / flat * SPEED;
		return new double[] {x, LIFT + Math.max(0.0, lookY) * 2.0, z};
	}
}
