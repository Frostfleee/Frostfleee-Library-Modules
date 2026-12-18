package com.frostfleee.lib.client;

import com.frostfleee.lib.net.RagdollMessages;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.io.DataInputStream;
import java.io.IOException;

/**
 * Bodies simulated by the server (a mod such as Ragdoll Stuff runs them there), as this client hears of them. The
 * client builds each one from its own model like any other body, then moves it as the server says instead of
 * simulating it, so every player sees the same body. The mod passes each message it receives to {@link #receive}.
 */
public final class RemoteRagdolls {
	/** One body the server runs. */
	public static final class Remote {
		public final int entityId;
		public final boolean living;
		final String[] keys;
		/** The pose before the latest one, and the latest one: seven numbers per body (see RagdollMessages). */
		float[] previous, latest;
		long receivedAt;
		boolean ended;
		/** The entity id of a player holding the body, or -1; and, for each of the server's parts, of who holds it (null: the same for all). */
		int holder = -1;
		int[] holders;
		/** Which of the server's parts are still joined, as it last said (see RagdollMessages.apart); null before it did. */
		int[] pieces;
		/** The server's index of each part that came off (Dismemberment), and whether this client has bled from them. */
		int[] partsOff = new int[0];
		boolean cutsShown;

		/** The entity id of the player holding the body, or -1 when nobody does. */
		public int holder() {
			return holder;
		}

		/** The entity id of the player holding this part (the server's index) or a part joined to it, or -1. */
		public int holderOf(int part) {
			return holders == null || part < 0 || part >= holders.length ? holder : holders[part];
		}

		/** Whether this part (the server's index) has vanished on its own. */
		boolean partGone(int part) {
			return pieces != null && part >= 0 && part < pieces.length && pieces[part] == RagdollMessages.GONE;
		}

		/** For the self-tests: which of the server's parts are still joined, as this client was told, or null. */
		public int[] pieces() {
			return pieces == null ? null : pieces.clone();
		}

		Remote(int entityId, boolean living, String[] keys, float[] pose) {
			this.entityId = entityId;
			this.living = living;
			this.keys = keys;
			this.previous = pose;
			this.latest = pose;
		}

		/** Whether the server's body has knees and elbows: its arms and legs in two parts each (see LimbSplitter). */
		public boolean bends() {
			for (String key : keys) {
				if (key.endsWith(LimbSplitter.LOWER)) {
					return true;
				}
			}
			return false;
		}

		/** The server's body index of each part that came off this corpse (Dismemberment), or none. */
		public int[] partsOff() {
			return partsOff.clone();
		}

		/** Where the server's torso is now, or null. */
		public net.minecraft.world.phys.Vec3 torso() {
			return latest.length < 3 ? null : new net.minecraft.world.phys.Vec3(latest[0], latest[1], latest[2]);
		}

		/** The lowest any part reaches, roughly: where the feet go when the body stands up. */
		public double lowestY() {
			double low = Double.MAX_VALUE;
			for (int k = 0; k + 2 < latest.length; k += 7) {
				low = Math.min(low, latest[k + 1]);
			}
			return low;
		}

		public boolean ended() {
			return ended;
		}
	}

	private static final Int2ObjectMap<Remote> REMOTES = new Int2ObjectOpenHashMap<>();
	/** How many messages about bodies this client has read, of each kind: for the self-tests. */
	public static int starts, poses, ends;

	private RemoteRagdolls() {
	}

	/** Handles one message from the server; runs on the client's main thread. */
	public static void receive(byte[] message) {
		try {
			DataInputStream in = RagdollMessages.read(message);
			switch (in.readByte()) {
				case RagdollMessages.START -> {
					starts++;
					int id = in.readInt();
					boolean living = in.readBoolean();
					String[] keys = RagdollMessages.readKeys(in);
					Remote remote = new Remote(id, living, keys, RagdollMessages.readPose(in));
					remote.receivedAt = RagdollTracker.INSTANCE.ticks();
					REMOTES.put(id, remote);
					// A body this client already built on its own (the mob's death was seen first) follows the server from now on.
					PhysicsHost.INSTANCE.attachRemote(remote);
				}
				case RagdollMessages.POSES -> {
					poses++;
					int count = in.readUnsignedShort();
					for (int i = 0; i < count; i++) {
						int id = in.readInt();
						float[] pose = RagdollMessages.readPose(in);
						Remote remote = REMOTES.get(id);
						if (remote != null && pose.length == remote.latest.length) {
							remote.previous = remote.latest;
							remote.latest = pose;
							remote.receivedAt = RagdollTracker.INSTANCE.ticks();
						}
					}
				}
				case RagdollMessages.HELD -> {
					Remote remote = REMOTES.get(in.readInt());
					int holder = in.readInt();
					int[] holders = RagdollMessages.readHolders(in);
					if (remote != null) {
						remote.holder = holder;
						remote.holders = holders;
					}
				}
				case RagdollMessages.APART -> {
					Remote remote = REMOTES.get(in.readInt());
					int[] pieces = RagdollMessages.readApart(in);
					if (remote != null) {
						remote.pieces = pieces;
					}
				}
				case RagdollMessages.CUT -> {
					Remote remote = REMOTES.get(in.readInt());
					int[] parts = new int[in.readUnsignedShort()];
					for (int i = 0; i < parts.length; i++) {
						parts[i] = in.readUnsignedShort();
					}
					if (remote != null) {
						remote.partsOff = parts;
					}
				}
				case RagdollMessages.END -> {
					ends++;
					int id = in.readInt();
					Remote remote = REMOTES.remove(id);
					if (remote != null) {
						remote.ended = true;
					}
					STAND_INS.values().removeIf(body -> body == id);
					BODY_ENTITIES.remove(id);
				}
				default -> {
				}
			}
		} catch (IOException | RuntimeException e) {
			RagdollClient.LOGGER.warn("Could not read a ragdoll message from the server: {}", e.toString());
		}
	}

	/** The server's body for this entity, or null. */
	public static Remote of(int entityId) {
		return REMOTES.get(entityId);
	}

	/** Whether the entity is a living body the server holds limp right now. */
	public static boolean isLimp(int entityId) {
		Remote remote = REMOTES.get(entityId);
		return remote != null && remote.living && !remote.ended;
	}

	/**
	 * The server's body part a ray first passes through, for picking a body up: {entity id, the server's body index},
	 * with its distance along the ray in {@code distance[0]}; null when the ray meets none.
	 */
	public static int[] pick(net.minecraft.world.phys.Vec3 from, net.minecraft.world.phys.Vec3 to, double[] distance) {
		return pick(from, to, distance, -1);
	}

	/** As {@link #pick(net.minecraft.world.phys.Vec3, net.minecraft.world.phys.Vec3, double[])}, never the body of this entity (the player's own). */
	public static int[] pick(net.minecraft.world.phys.Vec3 from, net.minecraft.world.phys.Vec3 to, double[] distance, int except) {
		double dx = to.x - from.x, dy = to.y - from.y, dz = to.z - from.z;
		double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (length < 1.0e-6) {
			return null;
		}
		dx /= length;
		dy /= length;
		dz /= length;
		int[] best = null;
		double nearest = length;
		for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
			if (ragdoll.remote == null || ragdoll.remote.ended || !ragdoll.built() || ragdoll.remote.entityId == except) {
				continue;
			}
			for (int i = 0; i < ragdoll.bodies.length; i++) {
				int server = ragdoll.serverIndexOf(i);
				if (server < 0 || ragdoll.bodies[i].gone) {
					continue;
				}
				double t = hit(ragdoll.bodies[i], from.x, from.y, from.z, dx, dy, dz);
				if (t >= 0.0 && t < nearest) {
					nearest = t;
					best = new int[] {ragdoll.remote.entityId, server};
				}
			}
		}
		if (best != null && distance != null && distance.length > 0) {
			distance[0] = nearest;
		}
		return best;
	}

	/** For a self-test's log: what this client has of the server's body of this entity, and where its parts are. */
	public static String describe(int entityId) {
		Remote remote = REMOTES.get(entityId);
		StringBuilder out = new StringBuilder(remote == null ? "no remote body" : "remote body (ended " + remote.ended + ", living " + remote.living + ", "
				+ (System.nanoTime() - remote.receivedAt) / 1_000_000L + " ms since its last pose)");
		boolean found = false;
		for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
			if (ragdoll.remote == null || ragdoll.remote.entityId != entityId) {
				continue;
			}
			found = true;
			out.append(", physics built ").append(ragdoll.built()).append(", parts");
			for (int i = 0; i < ragdoll.bodies.length; i++) {
				com.frostfleee.lib.physics.Body b = ragdoll.bodies[i];
				out.append(String.format(java.util.Locale.ROOT, " %d:(%.2f %.2f %.2f)", ragdoll.serverIndexOf(i), b.x, b.y, b.z));
			}
		}
		if (!found) {
			out.append(", no physics body on this client (").append(PhysicsHost.INSTANCE.ragdolls().size()).append(" in all)");
		}
		return out.toString();
	}

	/** Where a ray first enters a body's box, along the ray, or -1 if it misses. */
	static double hit(com.frostfleee.lib.physics.Body b, double ox, double oy, double oz, double dx, double dy, double dz) {
		// Into the box's own space: inverse rotation of the offset and the direction.
		double[] o = turn(-b.qx, -b.qy, -b.qz, b.qw, ox - b.x, oy - b.y, oz - b.z);
		double[] d = turn(-b.qx, -b.qy, -b.qz, b.qw, dx, dy, dz);
		double near = -Double.MAX_VALUE, far = Double.MAX_VALUE;
		double[] h = {b.hx + 0.05, b.hy + 0.05, b.hz + 0.05};
		for (int axis = 0; axis < 3; axis++) {
			if (Math.abs(d[axis]) < 1.0e-9) {
				if (Math.abs(o[axis]) > h[axis]) {
					return -1.0;
				}
				continue;
			}
			double t1 = (-h[axis] - o[axis]) / d[axis], t2 = (h[axis] - o[axis]) / d[axis];
			near = Math.max(near, Math.min(t1, t2));
			far = Math.min(far, Math.max(t1, t2));
		}
		return near <= far && far >= 0.0 ? Math.max(near, 0.0) : -1.0;
	}

	private static double[] turn(double qx, double qy, double qz, double qw, double x, double y, double z) {
		double cx = qy * z - qz * y, cy = qz * x - qx * z, cz = qx * y - qy * x;
		double ccx = qy * cz - qz * cy, ccy = qz * cx - qx * cz, ccz = qx * cy - qy * cx;
		return new double[] {x + 2.0 * (qw * cx + ccx), y + 2.0 * (qw * cy + ccy), z + 2.0 * (qw * cz + ccz)};
	}

	/** Forgets everything: the client left the server or changed level. */
	public static void clear() {
		REMOTES.clear();
		STAND_INS.clear();
		BODY_ENTITIES.clear();
	}

	/** A dead player's entity id -> the body id of their corpse, drawn by a stand-in instead (see standIn). */
	private static final java.util.Map<Integer, Integer> STAND_INS = new java.util.concurrent.ConcurrentHashMap<>();

	/** The ids of entities that stand for a corpse (see standIn): drawn as their body although they are alive. */
	private static final java.util.Set<Integer> BODY_ENTITIES = java.util.concurrent.ConcurrentHashMap.newKeySet();

	/**
	 * The entity with the body's id stands for a corpse (a player's corpse that outlives them, Ragdoll Stuff's mannequin):
	 * it is drawn as that body although it is alive. The dead player with {@code diedAsId}, if not -1, is drawn as nothing
	 * while they lie dead meanwhile. Forgotten when that body ends.
	 */
	public static void standIn(int diedAsId, int bodyId) {
		BODY_ENTITIES.add(bodyId);
		if (diedAsId >= 0) {
			STAND_INS.put(diedAsId, bodyId);
		}
	}

	/** Whether the entity with this id stands for a corpse the server runs (see standIn). */
	public static boolean isBodyEntity(int entityId) {
		return BODY_ENTITIES.contains(entityId);
	}

	/** Whether this entity is a dead player drawn as nothing because a stand-in draws their corpse. */
	public static boolean drawnElsewhere(net.minecraft.world.entity.Entity entity) {
		return STAND_INS.containsKey(entity.getId()) && entity instanceof net.minecraft.world.entity.LivingEntity living && living.isDeadOrDying();
	}

	/** The body id that draws this dead player's corpse instead of them, or -1. */
	public static int drawnAs(int entityId) {
		Integer body = STAND_INS.get(entityId);
		return body == null ? -1 : body;
	}
}
