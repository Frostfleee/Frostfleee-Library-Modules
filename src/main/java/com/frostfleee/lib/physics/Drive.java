package com.frostfleee.lib.physics;

/**
 * A part driven by something the body cannot hold back (a piston's moving block): it is sent on at the driver's speed,
 * and for that tick the solver treats it as heavier than the whole rest of the body. Otherwise the joints to the heavy
 * torso take back most of the speed given to a light part (a foot, a hand), and the piston barely moves the body.
 */
public final class Drive {
	/** While driven, the part weighs this many times the whole body, for the solver. */
	static final double WEIGHT = 4.0;

	private Drive() {
	}

	/** At the start of each tick, before anything drives the body this tick: every part weighs what it does. */
	public static void clear(Body[] bodies) {
		for (Body b : bodies) {
			b.driveWeight = 1.0;
		}
	}

	/**
	 * Sends part {@code b} of the body on along the direction (dx, dy, dz), a unit step, at least at {@code speed}.
	 *
	 * @return whether it was sped up (it was not already going that fast that way)
	 */
	public static boolean drive(Body[] bodies, Body b, double dx, double dy, double dz, double speed) {
		double along = b.vx * dx + b.vy * dy + b.vz * dz;
		if (along >= speed) {
			return false;
		}
		b.vx += dx * (speed - along);
		b.vy += dy * (speed - along);
		b.vz += dz * (speed - along);
		double total = 0.0;
		// Only what is still joined to it holds it back: not the parts that came off (see Dismemberment).
		boolean[] joined = Hold.joined(bodies, b.index);
		for (int i = 0; i < bodies.length; i++) {
			if (joined[i]) {
				total += bodies[i].mass;
			}
		}
		if (b.mass > 0.0) {
			b.driveWeight = Math.max(1.0, WEIGHT * total / b.mass);
		}
		return true;
	}
}
