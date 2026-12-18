package com.frostfleee.lib.world;

import com.frostfleee.lib.core.JointRole;
import com.frostfleee.lib.physics.Body;
import com.frostfleee.lib.physics.Island;
import com.frostfleee.lib.physics.Joint;
import java.util.Random;

/**
 * Dismemberment (off by default): at death the head, the arms and the legs come off the body and lie loose until the
 * body goes. The same rule on this client's own bodies and on the corpses a server runs (Ragdoll Stuff), so a corpse
 * every player sees loses the same parts as Ragdoll Deaths' own body would.
 *
 * <p>A limb comes off where it meets the body: at the shoulder, the hip, the neck. With Knees and Elbows the whole limb
 * comes off in one piece, and anything hanging from the head (a jaw, ears) goes with the head.
 */
public final class Dismemberment {
	/** How hard a freed part is nudged away, so the pieces do not fall as one. */
	private static final double SCATTER = 0.5;
	/** The damping of the knee or elbow of a limb that came off, per second (on the body it is 3). */
	static final double CUT_LIMB_DAMPING = 20.0;
	/** The spin drag of a part that came off, per second: a roll fades in about half a second. */
	static final double CUT_PART_SPIN_DRAG = 6.0;
	/**
	 * The fastest a part that came off may spin, in radians a second (43 degrees a tick). A cut arm falling past the
	 * legs still standing under the body glanced off a thigh and flipped at 25 to 30 radians a second, 74 degrees in one
	 * tick (2026-12-08): drag cannot calm a spin that one knock gives all at once.
	 */
	static final double CUT_PART_MAX_SPIN = 15.0;

	private Dismemberment() {
	}

	/** Whether a part of this kind is one that comes off. */
	public static boolean comesOff(JointRole role) {
		return role == JointRole.HEAD || role == JointRole.NECK || role == JointRole.ARM || role != null && role.isLeg();
	}

	/**
	 * Whether the joint between a part and the part hanging from it is where a limb comes off: the child comes off, and
	 * the parent is not part of the same limb (a lower leg stays on its upper leg, a head on its neck).
	 */
	public static boolean cutsAt(JointRole parent, JointRole child) {
		return comesOff(child) && !comesOff(parent);
	}

	/**
	 * Lets go of every joint where a limb comes off, and nudges each freed part a little.
	 *
	 * @return the joints let go, in their order (each one's {@code b} is the freed part)
	 */
	public static Joint[] cut(Island island, Body[] bodies, JointRole[] roles, long seed) {
		Random random = new Random(seed ^ 0x2545F4914F6CDD1DL);
		Joint[] freed = new Joint[island.joints.length];
		int count = 0;
		for (Joint joint : island.joints) {
			int a = indexOf(bodies, joint.a), b = indexOf(bodies, joint.b);
			if (joint.broken || a < 0 || b < 0 || a >= roles.length || b >= roles.length || !cutsAt(roles[a], roles[b])) {
				continue;
			}
			island.release(joint);
			Body part = joint.b;
			part.vx += (random.nextDouble() - 0.5) * 2.0 * SCATTER;
			part.vy += random.nextDouble() * SCATTER;
			part.vz += (random.nextDouble() - 0.5) * 2.0 * SCATTER;
			part.wx += (random.nextDouble() - 0.5) * 4.0 * SCATTER;
			part.wy += (random.nextDouble() - 0.5) * 4.0 * SCATTER;
			part.wz += (random.nextDouble() - 0.5) * 4.0 * SCATTER;
			freed[count++] = joint;
		}
		Joint[] cuts = java.util.Arrays.copyOf(freed, count);
		calm(island, cuts);
		island.wake();
		return cuts;
	}

	/** Takes the wildness out of limbs that came off at these joints: how a loose limb bends, spins and rolls. */
	public static void calm(Island island, Joint[] freed) {
		int count = freed.length;
		// A limb cut off with its knee or elbow is two light halves with nothing heavy to calm them: each time the joint
		// met its stop, the lower half whipped round (a zombie's forearm at 77 degrees a tick, 2026-12-07). On the body
		// the torso's weight takes that up; off it, the joint itself does.
		for (Joint joint : island.joints) {
			if (joint.broken || joint.type != Joint.Type.HINGE) {
				continue;
			}
			for (int k = 0; k < count; k++) {
				if (freed[k].b == joint.a) {
					joint.damping = Math.max(joint.damping, CUT_LIMB_DAMPING);
					joint.b.angularDrag = Math.max(joint.b.angularDrag, CUT_PART_SPIN_DRAG);
					joint.b.maxSpin = CUT_PART_MAX_SPIN;
				}
			}
		}
		// A limb that came off is flesh, not a log: on the floor it flops and stops rather than rolling on (an arm rolled
		// away at 13 radians a second, 2026-12-07).
		for (int k = 0; k < count; k++) {
			freed[k].b.angularDrag = Math.max(freed[k].b.angularDrag, CUT_PART_SPIN_DRAG);
			freed[k].b.maxSpin = CUT_PART_MAX_SPIN;
		}
	}

	private static int indexOf(Body[] bodies, Body body) {
		for (int i = 0; i < bodies.length; i++) {
			if (bodies[i] == body) {
				return i;
			}
		}
		return -1;
	}
}
