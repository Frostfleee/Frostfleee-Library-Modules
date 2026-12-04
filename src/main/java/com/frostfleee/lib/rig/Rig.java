package com.frostfleee.lib.rig;

import com.frostfleee.lib.physics.Body;
import com.frostfleee.lib.physics.Island;
import com.frostfleee.lib.physics.Joint;

/**
 * A mob's ragdoll as data: its boxes and joints in the mob's own space, measured once from its model (see the client's
 * rig dump). A server has no models, so this is how it builds the same body the client would.
 *
 * <p>The mob's own space has its feet at the origin and faces the way its body turns: a point {@code p} in it is
 * {@code feet + rotateY(180° - bodyYaw) · p} in the world, the same turn the game draws the model with.
 *
 * @param width the mob's hitbox width when it was measured; a bigger or smaller mob of the kind is scaled by its own
 * @param parts the boxes, torso first
 * @param links the joints between them
 * @param reflexes the joints that move on their own while the body falls and just after it lands (the client's
 * Reflexes), or null when none were measured
 * @param torsoRest the torso's angles in the model's rest pose, for the reflexes
 */
public record Rig(String id, double width, double height, Part[] parts, Link[] links, Reflex[] reflexes, double[] torsoRest) {
	public Rig(String id, double width, double height, Part[] parts, Link[] links) {
		this(id, width, height, parts, links, null, null);
	}

	/**
	 * A joint with a reflex.
	 *
	 * @param link which joint (an index into {@link Rig#links})
	 * @param role the limb's role, as a {@code JointRole} name
	 * @param side its side, as a {@code JointPose.Side} name
	 * @param hinge a knee or an elbow, which never moves on its own
	 * @param nested whether the part is inside the piece it hangs from in the model
	 * @param rest the part's angles in the model's rest pose
	 */
	public record Reflex(int link, String role, String side, boolean hinge, boolean nested, double[] rest) {
	}

	/**
	 * One box.
	 *
	 * @param key the model part the box moves (its path, joined with "/"), the same name on every side
	 * @param role what the part is (head, body, arm, leg...), as a {@code JointRole} name
	 * @param massShare its share of the whole body's weight
	 * @param pose x, y, z, then the rotation qx, qy, qz, qw, in the mob's own space
	 * @param surface friction, restitution, linear drag, angular drag
	 */
	public record Part(String key, String role, double hx, double hy, double hz, double massShare, double[] pose, double[] surface) {
	}

	/**
	 * One joint between two parts (indices into {@link Rig#parts}).
	 *
	 * @param frame the joint's frame in each body's own space (see {@link Joint#localFrame()})
	 * @param limits lo, hi, swing1Lo, swing1Hi, swing2Lo, swing2Hi, twistLo, twistHi, damping, breakForce
	 */
	public record Link(int a, int b, Joint.Type type, double[] frame, double[] limits) {
	}

	/** The rig's bodies and joints, placed in the world. */
	public record Placed(Body[] bodies, Joint[] joints, Island island) {
	}

	/**
	 * Builds the bodies in the world.
	 *
	 * @param x where the mob's feet are
	 * @param yawDegrees the mob's body yaw (the game's {@code yBodyRot})
	 * @param scale the mob's size against the measured one
	 * @param mass the whole body's weight in kilograms
	 */
	public Placed place(double x, double y, double z, double yawDegrees, double scale, double mass) {
		double turn = Math.toRadians(180.0 - yawDegrees);
		double s = Math.sin(turn / 2.0), c = Math.cos(turn / 2.0);
		// The turn as a quaternion about Y: (0, s, 0, c).
		Body[] bodies = new Body[parts.length];
		for (int i = 0; i < parts.length; i++) {
			Part p = parts[i];
			double[] q = p.pose;
			double lx = q[0] * scale, ly = q[1] * scale, lz = q[2] * scale;
			double cos = Math.cos(turn), sin = Math.sin(turn);
			double wx = cos * lx + sin * lz, wz = -sin * lx + cos * lz;
			// world rotation = turn × local rotation
			double rx = c * q[3] + s * q[5], ry = c * q[4] + s * q[6], rz = c * q[5] - s * q[3], rw = c * q[6] - s * q[4];
			Body body = new Body()
					.box(Math.max(0.01, p.hx * scale), Math.max(0.01, p.hy * scale), Math.max(0.01, p.hz * scale), Math.max(0.05, mass * p.massShare))
					.position(x + wx, y + ly, z + wz)
					.rotation(rx, ry, rz, rw);
			body.friction = p.surface[0];
			body.restitution = p.surface[1];
			body.linearDrag = p.surface[2];
			body.angularDrag = p.surface[3];
			bodies[i] = body;
		}
		Joint[] joints = new Joint[links.length];
		for (int i = 0; i < links.length; i++) {
			Link link = links[i];
			double[] f = link.frame.clone();
			for (int k : new int[] {0, 1, 2, 9, 10, 11}) {
				f[k] *= scale;
			}
			Joint joint = Joint.restore(link.type, bodies[link.a], bodies[link.b], f);
			double[] l = link.limits;
			joint.limits(l[0], l[1]).swing(l[2], l[3], l[4], l[5]).twist(l[6], l[7]).damping(l[8]);
			joint.breakForce = l[9] * scale * scale * scale;
			joints[i] = joint;
		}
		Island island = new Island(bodies, joints);
		island.ignoreOverlaps();
		return new Placed(bodies, joints, island);
	}

	/** A single box the size of a hitbox, for a mob no rig was measured for (a modded one). */
	public static Rig box(String id, double width, double height) {
		Part torso = new Part("", "BODY", width * 0.4, height * 0.45, width * 0.4, 1.0, new double[] {0.0, height * 0.5, 0.0, 0.0, 0.0, 0.0, 1.0},
				new double[] {0.7, 0.03, 0.4, 0.4});
		return new Rig(id, width, height, new Part[] {torso}, new Link[0]);
	}
}
