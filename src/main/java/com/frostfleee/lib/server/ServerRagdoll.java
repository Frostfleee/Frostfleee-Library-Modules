package com.frostfleee.lib.server;

import com.frostfleee.lib.physics.Body;
import com.frostfleee.lib.physics.Island;
import com.frostfleee.lib.physics.Joint;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * One body simulated on the server: a dead mob's, or a living one gone limp. Every player near it sees the same
 * body, because each of them is sent its pose (see {@link ServerRagdolls.Listener}).
 */
public final class ServerRagdoll {
	public final LivingEntity entity;
	/** The entity's network id, which names the body in what is sent to players. */
	public final int entityId;
	/** A living mob or player gone limp, who will stand up again; false for a dead body. */
	public final boolean living;
	/** The model part each body moves (see {@code Rig.Part#key}), the same names a client's own body uses. */
	public final String[] keys;
	/** What each part is (head, body, arm, leg...), from the rig. */
	public final com.frostfleee.lib.core.JointRole[] roles;
	public final Body[] bodies;
	public final Joint[] joints;
	final Island island;
	/** Ticks since the body was made. */
	public int age;
	/** Ticks in a row its torso has lain still. */
	public int stillTicks;
	/** For each part, the ticks in a row its piece has had some part in lava (0 when none is): pieces that came off sink alone. */
	public final int[] lavaTicks;
	public boolean ended;
	/**
	 * Who holds it now (see {@link ServerRagdolls#hold}): a whole body has one holder at most, and each part that came
	 * off one of its own.
	 */
	final java.util.List<Grip> grips = new java.util.ArrayList<>();

	/** One player's hold: by this part, this far in front of their eyes. */
	public static final class Grip {
		public final net.minecraft.world.entity.player.Player player;
		public int body;
		public double distance;

		Grip(net.minecraft.world.entity.player.Player player) {
			this.player = player;
		}
	}

	/** The hold this player has on it, or null. */
	public Grip gripOf(net.minecraft.world.entity.player.Player player) {
		for (Grip grip : grips) {
			if (grip.player == player) {
				return grip;
			}
		}
		return null;
	}

	/** One of its holds, or null when nobody holds any of it. */
	public Grip anyGrip() {
		return grips.isEmpty() ? null : grips.get(0);
	}

	/** Who holds the piece this part belongs to, or null. */
	public net.minecraft.world.entity.player.Player holderOf(int body) {
		int[] groups = island.groups();
		for (Grip grip : grips) {
			if (groups[grip.body] == groups[body]) {
				return grip.player;
			}
		}
		return null;
	}

	/** For each part, the entity id of who holds its piece, or -1; null when nobody holds any of it. */
	public int[] holders() {
		if (grips.isEmpty()) {
			return null;
		}
		int[] out = new int[bodies.length];
		for (int i = 0; i < out.length; i++) {
			net.minecraft.world.entity.player.Player holder = holderOf(i);
			out[i] = holder == null ? -1 : holder.getId();
		}
		return out;
	}

	/** Which parts are still joined, as players are told (see RagdollMessages.apart). */
	public int[] pieces() {
		int[] out = island.groups().clone();
		for (int i = 0; i < out.length; i++) {
			if (bodies[i].gone) {
				out[i] = com.frostfleee.lib.net.RagdollMessages.GONE;
			}
		}
		return out;
	}

	/** How far (squared) the nearest part still there is from this point: a part that came off counts as much as the torso. */
	public double distanceToSqr(Vec3 from) {
		double nearest = Double.MAX_VALUE;
		for (Body b : bodies) {
			if (!b.gone) {
				nearest = Math.min(nearest, (b.x - from.x) * (b.x - from.x) + (b.y - from.y) * (b.y - from.y) + (b.z - from.z) * (b.z - from.z));
			}
		}
		return nearest;
	}
	/** A corpse's fall reflexes and the twitches after it lands (Ragdoll Deaths' Reflexes and Leg Kicks), or null. */
	public com.frostfleee.lib.client.Reflexes reflexes;
	/** A corpse that comes apart its own way (a skeleton, a snow golem, a blaze), or null; see CorpseSpecials. */
	public CorpseSpecials special;
	/** With Dismemberment: the joints let go where the head and limbs came off (each one's {@code b} is the part). */
	public Joint[] cuts = new Joint[0];

	/** The body index of each part that came off (Dismemberment), for telling players. */
	public int[] partsOff() {
		int[] out = new int[cuts.length];
		for (int i = 0; i < cuts.length; i++) {
			out[i] = java.util.Arrays.asList(bodies).indexOf(cuts[i].b);
		}
		return out;
	}
	/** Whatever the mod that made the body wants to keep on it. */
	public Object user;

	ServerRagdoll(LivingEntity entity, int entityId, boolean living, String[] keys, com.frostfleee.lib.core.JointRole[] roles, Body[] bodies, Joint[] joints, Island island) {
		this.entity = entity;
		this.entityId = entityId;
		this.living = living;
		this.keys = keys;
		this.roles = roles;
		this.bodies = bodies;
		this.joints = joints;
		this.island = island;
		this.lavaTicks = new int[bodies.length];
	}

	/** Every body's position and rotation, seven numbers each: x, y, z, qx, qy, qz, qw. */
	public float[] pose() {
		float[] out = new float[bodies.length * 7];
		for (int i = 0; i < bodies.length; i++) {
			Body b = bodies[i];
			int k = i * 7;
			out[k] = (float) b.x;
			out[k + 1] = (float) b.y;
			out[k + 2] = (float) b.z;
			out[k + 3] = (float) b.qx;
			out[k + 4] = (float) b.qy;
			out[k + 5] = (float) b.qz;
			out[k + 6] = (float) b.qw;
		}
		return out;
	}

	/**
	 * Where the body is, for what belongs to it as a whole (a corpse's items): its torso, or once that came off and fell
	 * below this height, the first part still above it.
	 */
	public Vec3 anchor(double floor) {
		for (Body b : bodies) {
			if (!b.gone && b.y >= floor) {
				return new Vec3(b.x, b.y, b.z);
			}
		}
		return torso();
	}

	/** Where its torso is; should that have vanished on its own, the first part still there. */
	public Vec3 torso() {
		Body b = bodies[0];
		for (int i = 1; i < bodies.length && b.gone; i++) {
			b = bodies[i].gone ? b : bodies[i];
		}
		return new Vec3(b.x, b.y, b.z);
	}

	/** Where the mob's feet go if it stands up now: under the torso, on the lowest point of the body. */
	public Vec3 feet() {
		double low = Double.MAX_VALUE;
		for (Body b : bodies) {
			low = Math.min(low, b.y - b.halfHeight());
		}
		Body t = bodies[0];
		return new Vec3(t.x, low, t.z);
	}

	public boolean asleep() {
		return island.asleep;
	}

	public boolean failed() {
		return island.failed;
	}

	/** The fastest any part moves, in blocks per second. */
	public double speed() {
		double top = 0.0;
		for (Body b : bodies) {
			top = Math.max(top, Math.sqrt(b.vx * b.vx + b.vy * b.vy + b.vz * b.vz));
		}
		return top;
	}

	/** Pushes the whole body: every part gets the same change of speed, in blocks per second. */
	public void push(double vx, double vy, double vz) {
		for (Body b : bodies) {
			b.vx += vx;
			b.vy += vy;
			b.vz += vz;
		}
		island.wake();
	}

	/** A player's shove on this part the way of a look (a unit vector): see Shove.give. */
	public void shove(int part, double lookX, double lookY, double lookZ) {
		com.frostfleee.lib.physics.Shove.give(bodies, part, lookX, lookY, lookZ);
		island.wake(part);
	}

	/** An impulse at a world point (kg·blocks/s) on the part nearest to it. */
	public void hit(double ix, double iy, double iz, double atX, double atY, double atZ) {
		Body nearest = bodies[0];
		double best = Double.MAX_VALUE;
		for (Body b : bodies) {
			if (b.gone) {
				continue;
			}
			double d = (b.x - atX) * (b.x - atX) + (b.y - atY) * (b.y - atY) + (b.z - atZ) * (b.z - atZ);
			if (d < best) {
				best = d;
				nearest = b;
			}
		}
		// (This wakes the piece it is in.)
		nearest.applyImpulse(ix, iy, iz, atX, atY, atZ);
	}
}
