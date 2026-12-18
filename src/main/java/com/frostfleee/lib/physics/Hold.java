package com.frostfleee.lib.physics;

/**
 * A body held by one part, the same on the client and the server. The part held is gripped: it is pulled towards a
 * point in front of the holder's eyes like a spring, and turned with the holder as they turn, keeping how it was turned
 * relative to them when they took hold. While held, the solver treats it as heavier than the whole rest of the body.
 * Otherwise a light part (a hand, a foot) is held back by the joints to the heavy torso lying on the ground, and a part
 * that only follows the point (free to spin) is a hinge the rest of the body trails behind instead of swinging round.
 */
public final class Hold {
	/** How hard the part held is pulled to its place: its speed is the gap times this, per second. */
	public static final double SPRING = 12.0;
	/** How hard it is turned to how it is gripped: its spin is the angle off times this, per second. */
	static final double TURN_SPRING = 12.0;
	/** While held, the part weighs this many times the whole body, for the solver. */
	static final double WEIGHT = 4.0;
	/**
	 * How hard the rest of the body is drawn along the ground to where it lay round the grip, turned with the holder:
	 * its sideways speed is the gap times this, per second, blended in by {@link #FOLLOW_SHARE} each step. Up and down
	 * it is left alone, so it still hangs and drags; without this, a body held by a loose part (the head, a hand, a foot)
	 * pivots on that joint and trails behind instead of coming round with the holder.
	 */
	static final double FOLLOW_SPRING = 8.0, FOLLOW_SHARE = 0.5;

	private Hold() {
	}

	/** Which parts are joined to part {@code held}, through joints part to part (itself included). */
	public static boolean[] joined(Body[] bodies, int held) {
		boolean[] joined = new boolean[bodies.length];
		int[] queue = new int[bodies.length];
		int head = 0, tail = 0;
		joined[held] = true;
		queue[tail++] = held;
		while (head < tail) {
			Body b = bodies[queue[head++]];
			for (int other : b.linked) {
				if (other >= 0 && other < bodies.length && !joined[other]) {
					joined[other] = true;
					queue[tail++] = other;
				}
			}
		}
		return joined;
	}

	/**
	 * Pulls part {@code held} of the body towards (x, y, z) and turns it with its holder; called before each physics
	 * step while it is held.
	 *
	 * @param turn how far the holder faces round the vertical axis, in radians, counterclockwise seen from above: a
	 *     player's yaw in degrees is {@code -Math.toRadians(yaw)}
	 */
	public static void pull(Body[] bodies, int held, double x, double y, double z, double turn) {
		// Only the parts still jointed to the one held come with it: a part that came off (a skeleton's bones, a blaze's
		// rods, a limb cut off by Dismemberment) lies on its own, untouched by a hold on another.
		boolean[] joined = joined(bodies, held);
		double total = 0.0;
		for (int i = 0; i < bodies.length; i++) {
			if (!joined[i]) {
				// Another piece, which someone else may be holding.
				continue;
			}
			Body b = bodies[i];
			total += b.mass;
			b.heldWeight = 1.0;
			if (i != held) {
				b.gripped = false;
			}
		}
		Body b = bodies[held];
		if (b.mass > 0.0) {
			b.heldWeight = Math.max(1.0, WEIGHT * total / b.mass);
		}
		b.vx = (x - b.x) * SPRING;
		b.vy = (y - b.y) * SPRING;
		b.vz = (z - b.z) * SPRING;
		// The holder's facing as a turn about the vertical axis.
		double fy = Math.sin(turn / 2.0), fw = Math.cos(turn / 2.0);
		double turnCos = Math.cos(turn), turnSin = Math.sin(turn);
		if (!b.gripped) {
			// Taking hold: how the part is turned, seen from the holder (their facing undone).
			b.gripped = true;
			b.gripQx = fw * b.qx - fy * b.qz;
			b.gripQy = fw * b.qy - fy * b.qw;
			b.gripQz = fw * b.qz + fy * b.qx;
			b.gripQw = fw * b.qw + fy * b.qy;
			// And where every other part lies from the grip, seen from the holder: turned back by their facing.
			for (int i = 0; i < bodies.length; i++) {
				if (!joined[i]) {
					continue;
				}
				Body other = bodies[i];
				double dx = other.x - x, dz = other.z - z;
				other.gripDx = turnCos * dx - turnSin * dz;
				other.gripDz = turnSin * dx + turnCos * dz;
			}
		}
		// The rest of the body is drawn round with the grip along the ground (see FOLLOW_SPRING).
		for (int i = 0; i < bodies.length; i++) {
			Body other = bodies[i];
			if (other == b || !joined[i]) {
				continue;
			}
			double wantX = x + turnCos * other.gripDx + turnSin * other.gripDz, wantZ = z - turnSin * other.gripDx + turnCos * other.gripDz;
			other.vx += ((wantX - other.x) * FOLLOW_SPRING - other.vx) * FOLLOW_SHARE;
			other.vz += ((wantZ - other.z) * FOLLOW_SPRING - other.vz) * FOLLOW_SHARE;
		}
		// Where it should be turned now: the grip, turned by the facing.
		double tx = fw * b.gripQx + fy * b.gripQz;
		double ty = fw * b.gripQy + fy * b.gripQw;
		double tz = fw * b.gripQz - fy * b.gripQx;
		double tw = fw * b.gripQw - fy * b.gripQy;
		// The turn left to make: target times the part's turn undone, the short way round.
		double ex = tw * -b.qx + tx * b.qw + ty * -b.qz - tz * -b.qy;
		double ey = tw * -b.qy - tx * -b.qz + ty * b.qw + tz * -b.qx;
		double ez = tw * -b.qz + tx * -b.qy - ty * -b.qx + tz * b.qw;
		double ew = tw * b.qw - tx * -b.qx - ty * -b.qy - tz * -b.qz;
		if (ew < 0.0) {
			ex = -ex;
			ey = -ey;
			ez = -ez;
			ew = -ew;
		}
		double sin = Math.sqrt(ex * ex + ey * ey + ez * ez);
		double angle = 2.0 * Math.atan2(sin, ew);
		double k = sin > 1e-9 ? angle / sin * TURN_SPRING : 2.0 * TURN_SPRING;
		b.wx = ex * k;
		b.wy = ey * k;
		b.wz = ez * k;
	}

	/**
	 * The body is let go by this part: it and every part joined to it weigh what they do again. A piece that came off
	 * and that someone else holds stays held.
	 */
	public static void release(Body[] bodies, int held) {
		boolean[] joined = joined(bodies, held);
		for (int i = 0; i < bodies.length; i++) {
			if (joined[i]) {
				bodies[i].heldWeight = 1.0;
				bodies[i].gripped = false;
			}
		}
	}
}
