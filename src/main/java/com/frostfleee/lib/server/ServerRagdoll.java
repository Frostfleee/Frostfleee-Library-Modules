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
	/** Ticks in a row some part has been in lava (0 when none is). */
	public int lavaTicks;
	public boolean ended;
	/** Set by the owner: the body is held by a player, at this point (see {@link ServerRagdolls#hold}). */
	public net.minecraft.world.entity.player.Player holder;
	public int heldBody;
	public double holdDistance;
	/** A corpse's fall reflexes and the twitches after it lands (Ragdoll Deaths' Reflexes and Leg Kicks), or null. */
	public com.frostfleee.lib.client.Reflexes reflexes;
	/** A corpse that comes apart its own way (a skeleton, a snow golem, a blaze), or null; see CorpseSpecials. */
	public CorpseSpecials special;
	/** Whatever the mod that made the body wants to keep on it. */
	public Object user;

	ServerRagdoll(LivingEntity entity, boolean living, String[] keys, com.frostfleee.lib.core.JointRole[] roles, Body[] bodies, Joint[] joints, Island island) {
		this.entity = entity;
		this.entityId = entity.getId();
		this.living = living;
		this.keys = keys;
		this.roles = roles;
		this.bodies = bodies;
		this.joints = joints;
		this.island = island;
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

	public Vec3 torso() {
		Body b = bodies[0];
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

	/** An impulse at a world point (kg·blocks/s) on the part nearest to it. */
	public void hit(double ix, double iy, double iz, double atX, double atY, double atZ) {
		Body nearest = bodies[0];
		double best = Double.MAX_VALUE;
		for (Body b : bodies) {
			double d = (b.x - atX) * (b.x - atX) + (b.y - atY) * (b.y - atY) + (b.z - atZ) * (b.z - atZ);
			if (d < best) {
				best = d;
				nearest = b;
			}
		}
		nearest.applyImpulse(ix, iy, iz, atX, atY, atZ);
		island.wake();
	}
}
