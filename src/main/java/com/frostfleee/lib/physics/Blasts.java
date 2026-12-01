package com.frostfleee.lib.physics;

/**
 * An explosion or a wind charge going off near a body that is already lying there: every part within reach is thrown
 * away from the centre, harder the closer it is, the way the game knocks back living things. A body thrown by the
 * blast that killed it gets that throw when it is made instead (see DeathBlow), not this one.
 */
public final class Blasts {
	/** Reach, as a multiple of the blast's radius: the game hurts and knocks back to twice the radius. */
	private static final double REACH = 2.0;
	/**
	 * The throw at the centre, in blocks per second: the game knocks a living thing back by up to a block a tick, less
	 * the further it is, out to twice the radius; a wind charge pushes a little harder (it is all push and no harm).
	 */
	private static final double BLAST_SPEED = 20.0, WIND_SPEED = 24.0;
	/** How far above a part, in blocks, the push is aimed from (the game aims it from a mob's eyes). */
	private static final double EYE = 0.6;
	/** How much of the throw goes upward on top of the way away from the centre. */
	private static final double BLAST_LIFT = 0.35, WIND_LIFT = 0.7;

	private Blasts() {
	}

	/**
	 * Throws the body's parts away from a blast at (x, y, z).
	 *
	 * @return whether any part was within reach (the body is woken then)
	 */
	public static boolean push(Island island, double x, double y, double z, double radius, boolean wind) {
		double reach = Math.max(0.5, radius * REACH);
		double strength = wind ? WIND_SPEED : BLAST_SPEED;
		double lift = wind ? WIND_LIFT : BLAST_LIFT;
		boolean pushed = false;
		for (Body b : island.bodies) {
			double dx = b.x - x, dy = b.y - y, dz = b.z - z;
			double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
			if (d >= reach) {
				continue;
			}
			double falloff = 1.0 - d / reach;
			// The way the push goes is taken from a point a little above the part, as the game takes it from a mob's eyes:
			// a burst on top of a body lying on the ground lifts it, instead of pressing it into the ground.
			dy += EYE;
			double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
			if (length > 1.0e-3) {
				dx /= length;
				dy /= length;
				dz /= length;
			} else {
				dx = 0.0;
				dy = 1.0;
				dz = 0.0;
			}
			dy += lift;
			double way = Math.sqrt(dx * dx + dy * dy + dz * dz);
			double speed = strength * falloff / way;
			b.vx += dx * speed;
			b.vy += dy * speed;
			b.vz += dz * speed;
			pushed = true;
		}
		if (pushed && island.asleep) {
			island.wake();
		}
		return pushed;
	}
}
