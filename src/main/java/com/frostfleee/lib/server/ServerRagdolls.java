package com.frostfleee.lib.server;

import com.frostfleee.lib.Lib;
import com.frostfleee.lib.physics.Body;
import com.frostfleee.lib.physics.Island;
import com.frostfleee.lib.physics.Joint;
import com.frostfleee.lib.physics.PhysicsWorld;
import com.frostfleee.lib.physics.Wings;
import com.frostfleee.lib.rig.Rig;
import com.frostfleee.lib.rig.RigBook;
import com.frostfleee.lib.world.BlockColliders;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Runs the server's bodies, one physics world per level. A mod makes bodies with {@link #start}, ends them with
 * {@link #end}, and ticks every level with {@link #tick}; it tells players about them through its {@link Listener}.
 *
 * <p>Physics advances three fixed steps of 1/60 s a tick, as on the client, so a body falls the same on both.
 */
public final class ServerRagdolls {
	/** Physics steps per game tick: the engine's step is 1/60 s and a tick is 1/20 s. */
	public static final int STEPS_PER_TICK = 3;
	/** A zombie's weight in kilograms; other sizes scale by the volume of their hitbox (as on the client). */
	/** How fast a current carries a body along, blocks per second, for the strongest flow (the client's FluidForces too). */
	private static final double CURRENT = 3.2;
	/** The speed a bubble column pulls a body towards, blocks per second: up from soul sand, down from magma. */
	private static final double SOUL_SAND_LIFT = 14.0, MAGMA_PULL = -3.0; // the same as on the client (see FluidForces)
	/** The key of the elytra wings' part (see Wings), which no model part has. */
	public static final String WINGS_KEY = "frostfleeelib_elytra";
	private static final double ZOMBIE_MASS = 70.0;
	private static final double ZOMBIE_VOLUME = 0.6 * 0.6 * 1.95;
	/** How far below the world a body may fall before it is let go. */
	private static final double FALL_LIMIT = 64.0;

	/** What a mod is told about the bodies, to send to players. */
	public interface Listener {
		void started(ServerRagdoll ragdoll);

		/** Called each tick for a body that moved this tick. */
		void moved(ServerRagdoll ragdoll);

		void ended(ServerRagdoll ragdoll);
	}

	private static final class Host {
		final PhysicsWorld world = new PhysicsWorld();
		final List<ServerRagdoll> ragdolls = new ArrayList<>();

		Host(Level level) {
			world.colliders = new BlockColliders(level);
			world.substeps = 3;
		}
	}

	private static final Map<Level, Host> HOSTS = new IdentityHashMap<>();
	public static Listener listener;

	private ServerRagdolls() {
	}

	/**
	 * Turns the entity into a body where it stands, moving as it moves now.
	 *
	 * @param living a living mob or player gone limp; false for a dead body
	 * @return the body, or null when it could not be built
	 */
	public static ServerRagdoll start(LivingEntity entity, boolean living) {
		return start(entity, living, entity.getId());
	}

	/**
	 * As {@link #start(LivingEntity, boolean)}, but players are told of the body under a network id of its own instead
	 * of the entity's: a body that outlives its entity (a player's corpse with their items, which stays after they
	 * respawn, and a respawned player keeps their old entity id) must not share it. The mod then tells its players what
	 * to draw it as (Ragdoll Stuff's corpse message); {@link #of} still finds it by the entity it was made from.
	 *
	 * @param networkId an id no entity has, such as one from {@link #freshId}
	 */
	public static ServerRagdoll start(LivingEntity entity, boolean living, int networkId) {
		// A corpse has knees and elbows when Ragdoll Deaths' Knees and Elbows is on and Dismemberment off (its arms and legs
		// in two hinged parts, measured as the client builds them); a living ragdoll keeps whole limbs.
		return start(entity, living, networkId, !living && com.frostfleee.lib.core.DeathSettings.get().bends());
	}

	/**
	 * A saved corpse's body, made of the same parts as the body it had, whatever Ragdoll Deaths' settings say now: with
	 * knees and elbows if that one had them. Then {@link #continueFrom} and {@link #comeApart} put it back as it lay.
	 */
	public static ServerRagdoll startAgain(LivingEntity entity, String[] earlierKeys) {
		return start(entity, false, entity.getId(), hadKnees(earlierKeys));
	}

	private static ServerRagdoll start(LivingEntity entity, boolean living, int networkId, boolean knees) {
		if (!(entity.level() instanceof ServerLevel level)) {
			return null;
		}
		ServerRagdoll existing = of(entity);
		if (existing != null) {
			return existing;
		}
		String id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
		Rig rig = RigBook.find(id, entity.isBaby(), knees);
		double height = entity.getDimensions(net.minecraft.world.entity.Pose.STANDING).height();
		if (rig == null) {
			rig = Rig.box(id, entity.getDimensions(net.minecraft.world.entity.Pose.STANDING).width(), height);
		}
		Rig.Placed placed = place(entity, rig);
		Vec3 v = entity.getDeltaMovement().scale(20.0);
		for (Body b : placed.bodies()) {
			b.velocity(v.x, Math.max(v.y, -40.0), v.z);
		}
		String[] keys = new String[rig.parts().length];
		com.frostfleee.lib.core.JointRole[] roles = new com.frostfleee.lib.core.JointRole[keys.length];
		for (int i = 0; i < keys.length; i++) {
			keys[i] = rig.parts()[i].key();
			roles[i] = role(rig.parts()[i].role(), i);
		}
		Body[] bodies = placed.bodies();
		Joint[] joints = placed.joints();
		Island island = placed.island();
		if (com.frostfleee.lib.world.Wearer.wearsElytra(entity)) {
			// Wings on its back, as on the client: they stop at the ground and walls, and its arms and legs stop at them.
			// Players are told the part's key, which no model part has, so they leave it out.
			Joint wings = Wings.onBack(bodies[0], entity.yBodyRot, height / 1.8);
			bodies = java.util.Arrays.copyOf(bodies, bodies.length + 1);
			bodies[bodies.length - 1] = wings.b;
			joints = java.util.Arrays.copyOf(joints, joints.length + 1);
			joints[joints.length - 1] = wings;
			keys = java.util.Arrays.copyOf(keys, keys.length + 1);
			keys[keys.length - 1] = WINGS_KEY;
			roles = java.util.Arrays.copyOf(roles, roles.length + 1);
			roles[roles.length - 1] = com.frostfleee.lib.core.JointRole.WING;
			island = new Island(bodies, joints);
			island.ignoreOverlaps();
		}
		ServerRagdoll ragdoll = new ServerRagdoll(entity, networkId, living, keys, roles, bodies, joints, island);
		if (!living) {
			ragdoll.reflexes = reflexes(rig, placed, entity);
		}
		Host host = HOSTS.computeIfAbsent(level, Host::new);
		host.world.add(ragdoll.island);
		host.ragdolls.add(ragdoll);
		if (listener != null) {
			listener.started(ragdoll);
		}
		return ragdoll;
	}

	/**
	 * A network id no entity will ever have: counted down from the top of the int range, where the game's own entity
	 * counter (counting up from 0) never reaches.
	 */
	public static synchronized int freshId() {
		return nextFreshId--;
	}

	private static int nextFreshId = Integer.MAX_VALUE - 1;

	/** The rig placed where the entity stands, at its size and weight. */
	private static Rig.Placed place(LivingEntity entity, Rig rig) {
		// The standing size, as the rigs are measured: a player (or mannequin) that is dying has a tiny box of 0.2 blocks,
		// and one that goes limp was read at its full size against that, and its body came out three times too big.
		var size = entity.getDimensions(net.minecraft.world.entity.Pose.STANDING);
		double width = size.width(), height = size.height();
		double scale = width / rig.width();
		if (!(scale > 0.01) || scale > 64.0) {
			scale = 1.0;
		}
		double mass = ZOMBIE_MASS * width * width * height / ZOMBIE_VOLUME;
		return rig.place(entity.getX(), entity.getY(), entity.getZ(), entity.yBodyRot, scale, Math.max(1.0, mass));
	}

	/**
	 * A corpse's reflexes, as the client gives its own bodies (see the client's RagdollBuilder): the measured joints,
	 * each with the torque its limb's weight puts on it here. Null when the rig has none.
	 */
	private static com.frostfleee.lib.client.Reflexes reflexes(Rig rig, Rig.Placed placed, LivingEntity entity) {
		if (rig.reflexes() == null || rig.torsoRest() == null || rig.reflexes().length == 0) {
			return null;
		}
		Body[] bodies = placed.bodies();
		List<com.frostfleee.lib.client.Reflexes.Fibre> fibres = new ArrayList<>();
		for (Rig.Reflex reflex : rig.reflexes()) {
			if (reflex.link() < 0 || reflex.link() >= placed.joints().length) {
				continue;
			}
			Joint joint = placed.joints()[reflex.link()];
			Rig.Link link = rig.links()[reflex.link()];
			// The joint sits where the two parts meet; the limb's weight acts at its middle, and its lower half's further out.
			double torque = com.frostfleee.lib.client.Reflexes.weightTorque(joint.b.mass, distance(joint.b, joint.a) * 0.5);
			for (Rig.Link lower : rig.links()) {
				if (lower.a() == link.b() && rig.parts()[lower.b()].key().endsWith(LOWER_SUFFIX)) {
					torque += com.frostfleee.lib.client.Reflexes.weightTorque(bodies[lower.b()].mass, distance(bodies[lower.b()], joint.a) * 0.75);
				}
			}
			com.frostfleee.lib.core.JointRole role;
			com.frostfleee.lib.core.JointPose.Side side;
			try {
				role = com.frostfleee.lib.core.JointRole.valueOf(reflex.role());
				side = com.frostfleee.lib.core.JointPose.Side.valueOf(reflex.side());
			} catch (RuntimeException e) {
				continue;
			}
			double[] r = reflex.rest();
			fibres.add(new com.frostfleee.lib.client.Reflexes.Fibre(joint, role, side, reflex.hinge(), reflex.nested(), new float[] {(float) r[0], (float) r[1], (float) r[2]}, torque));
		}
		double[] t = rig.torsoRest();
		return new com.frostfleee.lib.client.Reflexes(fibres, new float[] {(float) t[0], (float) t[1], (float) t[2]},
				entity.getUUID().getMostSignificantBits() ^ entity.level().getGameTime());
	}

	private static double distance(Body a, Body b) {
		return Math.sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y) + (a.z - b.z) * (a.z - b.z));
	}

	/** The end of a lower half's key (the client's LimbSplitter.LOWER): its upper half's key is the rest. */
	private static final String LOWER_SUFFIX = "/frostfleeelib_lower";

	/**
	 * A body just started for a mob whose earlier body (a living ragdoll's, of whole limbs) had these parts in this pose:
	 * each part goes where the same part lies, or for half of a limb, where that whole limb lies, as it sits in it at
	 * rest. Parts with no counterpart (the wings) go with the torso. Copying the pose part by part instead would put an
	 * upper half where the whole limb's middle was: a quarter of a limb too far down.
	 */
	public static void continueFrom(ServerRagdoll ragdoll, String[] earlierKeys, float[] earlierPose) {
		LivingEntity entity = ragdoll.entity;
		Rig earlierRig = earlierRig(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString(), entity.isBaby(), earlierKeys);
		if (earlierRig == null || earlierPose == null) {
			return;
		}
		// Both at rest where the mob stands now: the new body has not moved yet.
		carry(place(entity, earlierRig).bodies(), earlierKeys, earlierPose, ragdoll.keys, ragdoll.bodies);
	}

	/**
	 * The rig a body with these parts was made from: with knees and elbows if it has lower halves (a saved corpse), else
	 * the plain one (a living ragdoll). The wrong one put every lower half by the torso.
	 */
	static Rig earlierRig(String id, boolean baby, String[] earlierKeys) {
		return RigBook.find(id, baby, hadKnees(earlierKeys));
	}

	/** Whether a body with these parts had knees and elbows: it has lower halves. */
	static boolean hadKnees(String[] keys) {
		for (String key : keys) {
			if (key.endsWith(LOWER_SUFFIX)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * After {@link #continueFrom}: the body comes apart where the earlier one had (see ServerRagdoll.pieces), and parts of
	 * it that had vanished are gone here too. Otherwise its joints would pull parts lying far apart back together.
	 */
	public static void comeApart(ServerRagdoll ragdoll, String[] earlierKeys, int[] pieces) {
		if (pieces == null || pieces.length == 0) {
			return;
		}
		int[] mine = new int[ragdoll.bodies.length];
		for (int i = 0; i < mine.length; i++) {
			String key = ragdoll.keys[i];
			int j = indexOf(earlierKeys, key);
			if (j < 0 && key.endsWith(LOWER_SUFFIX)) {
				j = indexOf(earlierKeys, key.substring(0, key.length() - LOWER_SUFFIX.length()));
			}
			mine[i] = pieces[j < 0 || j >= pieces.length ? 0 : j];
		}
		List<Joint> freed = new ArrayList<>();
		List<Body> bodies = java.util.Arrays.asList(ragdoll.bodies);
		for (Joint joint : ragdoll.joints) {
			if (mine[bodies.indexOf(joint.a)] != mine[bodies.indexOf(joint.b)] && !joint.broken) {
				ragdoll.island.release(joint);
				freed.add(joint);
			}
		}
		com.frostfleee.lib.world.Dismemberment.calm(ragdoll.island, freed.toArray(Joint[]::new));
		for (int i = 0; i < mine.length; i++) {
			if (mine[i] == com.frostfleee.lib.net.RagdollMessages.GONE && !ragdoll.bodies[i].gone) {
				ragdoll.island.vanish(i);
			}
		}
	}

	/**
	 * The part of {@link #continueFrom} that is only geometry, for the unit tests: each of {@code bodies} (at rest, as
	 * {@code earlierRest} is) is moved as its counterpart moved from {@code earlierRest} to {@code earlierPose}.
	 */
	static void carry(Body[] earlierRest, String[] earlierKeys, float[] earlierPose, String[] keys, Body[] bodies) {
		for (int i = 0; i < bodies.length; i++) {
			String key = keys[i];
			// The wings are not in the rig: they go with the torso.
			int j = key.equals(WINGS_KEY) ? -1 : indexOf(earlierKeys, key);
			if (j < 0 && key.endsWith(LOWER_SUFFIX)) {
				j = indexOf(earlierKeys, key.substring(0, key.length() - LOWER_SUFFIX.length()));
			}
			if (j < 0 || j >= earlierRest.length || j * 7 + 6 >= earlierPose.length) {
				j = 0;
			}
			Body was = earlierRest[j], part = bodies[i];
			int k = j * 7;
			// How the earlier part turned from rest: now x inverse(rest).
			double[] turn = mul(earlierPose[k + 3], earlierPose[k + 4], earlierPose[k + 5], earlierPose[k + 6], -was.qx, -was.qy, -was.qz, was.qw);
			double[] offset = rotate(turn, part.x - was.x, part.y - was.y, part.z - was.z);
			double[] q = mul(turn[0], turn[1], turn[2], turn[3], part.qx, part.qy, part.qz, part.qw);
			double n = Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
			part.position(earlierPose[k] + offset[0], earlierPose[k + 1] + offset[1], earlierPose[k + 2] + offset[2]).rotation(q[0] / n, q[1] / n, q[2] / n, q[3] / n);
		}
	}

	private static int indexOf(String[] keys, String key) {
		for (int i = 0; i < keys.length; i++) {
			if (keys[i].equals(key)) {
				return i;
			}
		}
		return -1;
	}

	private static double[] mul(double ax, double ay, double az, double aw, double bx, double by, double bz, double bw) {
		return new double[] {aw * bx + ax * bw + ay * bz - az * by, aw * by - ax * bz + ay * bw + az * bx, aw * bz + ax * by - ay * bx + az * bw,
				aw * bw - ax * bx - ay * by - az * bz};
	}

	private static double[] rotate(double[] q, double x, double y, double z) {
		// v' = q v q*
		double[] t = mul(q[0], q[1], q[2], q[3], x, y, z, 0.0);
		double[] r = mul(t[0], t[1], t[2], t[3], -q[0], -q[1], -q[2], q[3]);
		return new double[] {r[0], r[1], r[2]};
	}

	/** A rig part's role by name; the first part is the torso whatever it is called. */
	private static com.frostfleee.lib.core.JointRole role(String name, int index) {
		try {
			return com.frostfleee.lib.core.JointRole.valueOf(name);
		} catch (RuntimeException e) {
			return index == 0 ? com.frostfleee.lib.core.JointRole.BODY : com.frostfleee.lib.core.JointRole.LEG;
		}
	}

	/** Lets the body go: it disappears for every player. */
	public static void end(ServerRagdoll ragdoll) {
		if (ragdoll.ended) {
			return;
		}
		ragdoll.ended = true;
		Host host = HOSTS.get(ragdoll.entity.level());
		if (host != null) {
			host.world.remove(ragdoll.island);
			host.ragdolls.remove(ragdoll);
		}
		if (listener != null) {
			listener.ended(ragdoll);
		}
	}

	/** The body the entity is right now, or null. */
	public static ServerRagdoll of(Entity entity) {
		Host host = HOSTS.get(entity.level());
		if (host == null) {
			return null;
		}
		for (ServerRagdoll ragdoll : host.ragdolls) {
			if (ragdoll.entity == entity) {
				return ragdoll;
			}
		}
		return null;
	}

	/** Every body in the level. */
	public static List<ServerRagdoll> in(Level level) {
		Host host = HOSTS.get(level);
		return host == null ? List.of() : host.ragdolls;
	}

	/**
	 * A player picks a body up by one of its parts: that part is pulled towards a point in front of their eyes each step
	 * until {@link #drop}.
	 */
	public static boolean hold(ServerRagdoll ragdoll, net.minecraft.world.entity.player.Player player, int body, double distance) {
		int part = Math.max(0, Math.min(body, ragdoll.bodies.length - 1));
		// One holder at a time: what someone holds cannot be taken from them. A part that came off is held on its own.
		net.minecraft.world.entity.player.Player holder = ragdoll.holderOf(part);
		if (holder != null && holder != player || ragdoll.bodies[part].gone) {
			return false;
		}
		ServerRagdoll.Grip grip = ragdoll.gripOf(player);
		if (grip != null && holder != player) {
			// Their other hold on this body was on another piece of it.
			drop(ragdoll, player);
			grip = null;
		}
		if (grip == null) {
			grip = new ServerRagdoll.Grip(player);
			ragdoll.grips.add(grip);
		}
		grip.body = part;
		// From one block to the holder's reach for mobs (attributes, weapons and mods change it), with a little room for lag.
		grip.distance = Math.max(1.0, Math.min(distance, reach(player) + 0.5));
		ragdoll.island.wake(part);
		return true;
	}

	/** A player's reach for mobs: their entity interaction range, as attributes, weapons and mods make it. */
	public static double reach(net.minecraft.world.entity.player.Player player) {
		double reach = player.entityInteractionRange();
		return Double.isFinite(reach) && reach > 1.0 ? reach : 1.0;
	}

	/** This player lets go of the body, if they hold any of it. */
	public static void drop(ServerRagdoll ragdoll, net.minecraft.world.entity.player.Player player) {
		ServerRagdoll.Grip grip = ragdoll.gripOf(player);
		if (grip != null) {
			ragdoll.grips.remove(grip);
			com.frostfleee.lib.physics.Hold.release(ragdoll.bodies, grip.body);
		}
	}

	/** Everyone lets go of the body. */
	public static void drop(ServerRagdoll ragdoll) {
		for (ServerRagdoll.Grip grip : List.copyOf(ragdoll.grips)) {
			drop(ragdoll, grip.player);
		}
	}

	/** Advances every body in the level by one tick and tells the listener which moved. */
	public static void tick(ServerLevel level) {
		Host host = HOSTS.get(level);
		if (host == null || host.ragdolls.isEmpty()) {
			return;
		}
		host.world.worldStamp++;
		List<ServerRagdoll> ragdolls = host.ragdolls;
		for (int i = 0; i < ragdolls.size(); i++) {
			ServerRagdoll ragdoll = ragdolls.get(i);
			ragdoll.age++;
			if (ragdoll.island.asleep && (level.getGameTime() + i) % 4 == 0 && host.world.worldChanged(ragdoll.island)) {
				ragdoll.island.wake();
			}
			fluids(level, ragdoll);
			if (ragdoll.reflexes != null && !ragdoll.island.failed) {
				// A corpse's fall reflexes and its twitches after landing, by Ragdoll Deaths' Reflexes and Leg Kicks.
				ragdoll.reflexes.update(ragdoll.bodies[0], ragdoll.age, com.frostfleee.lib.core.DeathSettings.get());
			}
			pushedByWalkers(level, ragdoll);
			com.frostfleee.lib.world.Pistons.push(level, ragdoll.island);
		}
		for (int step = 0; step < STEPS_PER_TICK; step++) {
			for (ServerRagdoll ragdoll : ragdolls) {
				if (!ragdoll.grips.isEmpty()) {
					for (ServerRagdoll.Grip grip : List.copyOf(ragdoll.grips)) {
						carry(ragdoll, grip);
					}
				}
			}
			host.world.step();
		}
		for (ServerRagdoll ragdoll : ragdolls) {
			if (ragdoll.special != null && !ragdoll.island.failed) {
				ragdoll.special.afterTick(ragdoll);
			}
		}
		for (int i = ragdolls.size() - 1; i >= 0; i--) {
			ServerRagdoll ragdoll = ragdolls.get(i);
			if (!ragdoll.island.failed) {
				vanishPieces(level, ragdoll);
			}
			if (ragdoll.island.failed || ragdoll.island.allGone()) {
				if (ragdoll.island.failed) {
					Lib.LOGGER.warn("The physics of a {} body broke down; it is removed", BuiltInRegistries.ENTITY_TYPE.getKey(ragdoll.entity.getType()));
				} else {
					Lib.LOGGER.info("A {} body fell out of the world (or sank in lava) at {}; it is removed", BuiltInRegistries.ENTITY_TYPE.getKey(ragdoll.entity.getType()), ragdoll.torso());
				}
				end(ragdoll);
				continue;
			}
			// Still once the torso is: a body is down then, even if a limb still sways or is caught against its stop.
			Body torso = ragdoll.bodies[0];
			double torsoSpeed = Math.sqrt(torso.vx * torso.vx + torso.vy * torso.vy + torso.vz * torso.vz);
			ragdoll.stillTicks = ragdoll.island.asleep || torsoSpeed < 0.3 ? ragdoll.stillTicks + 1 : 0;
			if (!ragdoll.island.asleep && listener != null) {
				listener.moved(ragdoll);
			}
		}
	}

	/**
	 * A piece of the body that fell out of the world, or that sank in lava long enough (Sink in Lava), vanishes; the other
	 * pieces stay. A whole body is one piece, gone when its torso is out (or, in lava, by {@link Corpses#expired}).
	 */
	private static void vanishPieces(ServerLevel level, ServerRagdoll ragdoll) {
		double floor = com.frostfleee.lib.world.WorldCompat.minY(level) - FALL_LIMIT;
		boolean apart = ragdoll.island.apart();
		int[] groups = ragdoll.island.groups();
		for (int i = 0; i < ragdoll.bodies.length; i++) {
			if (groups[i] != i || ragdoll.bodies[i].gone) {
				continue;
			}
			boolean sunk = apart && sinksInLava(ragdoll) && com.frostfleee.lib.core.DeathFluids.goneInLava(ragdoll.lavaTicks[i], com.frostfleee.lib.core.DeathSettings.get());
			if (ragdoll.bodies[i].y < floor || sunk) {
				for (ServerRagdoll.Grip grip : List.copyOf(ragdoll.grips)) {
					if (groups[grip.body] == i) {
						drop(ragdoll, grip.player);
					}
				}
				ragdoll.island.vanish(i);
			}
		}
	}

	/** Whether lava takes this body: a dead one, unless the mod that made it keeps it safe there (see {@link #lavaproof}). */
	private static boolean sinksInLava(ServerRagdoll ragdoll) {
		return !ragdoll.living && !lavaproof.test(ragdoll);
	}

	/** The corpses lava does not take (Ragdoll Stuff's with a player's items); set by the mod that makes them. */
	public static java.util.function.Predicate<ServerRagdoll> lavaproof = ragdoll -> false;

	/**
	 * Water and lava hold a body up and slow it: a living ragdoll lighter in water than in lava, a corpse as Ragdoll
	 * Deaths' bodies are (Water Behavior, Sink in Lava; see Corpses).
	 */
	private static void fluids(ServerLevel level, ServerRagdoll ragdoll) {
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		boolean asleep = ragdoll.island.asleep;
		boolean[] inLava = new boolean[ragdoll.bodies.length];
		int[] groups = ragdoll.island.groups();
		com.frostfleee.lib.core.RagdollConfig deaths = ragdoll.living ? null : com.frostfleee.lib.core.DeathSettings.get();
		for (int i = 0; i < ragdoll.bodies.length; i++) {
			Body b = ragdoll.bodies[i];
			if (b.gone) {
				continue;
			}
			FluidState fluid = level.getFluidState(at.set(b.x, b.y, b.z));
			if (fluid.isEmpty()) {
				b.lift = b.fluidDrag = b.fluidSpinDrag = 0.0;
				b.flowX = b.flowY = b.flowZ = 0.0;
				continue;
			}
			if (asleep) {
				// What lies in a fluid is kept awake: that piece, or the whole body.
				ragdoll.island.wake(i);
			}
			boolean water = fluid.is(FluidTags.WATER);
			inLava[groups[i]] |= !water;
			double top = at.getY() + fluid.getHeight(level, at);
			double under = Math.max(0.0, Math.min(1.0, (top - (b.y - b.halfHeight())) / (2.0 * b.halfHeight())));
			if (deaths != null) {
				Corpses.fluid(b, ragdoll.roles[i], i == 0, !water, under, ragdoll.lavaTicks[i], deaths);
			} else {
				b.lift = (water ? 34.0 : 26.0) * under;
				b.fluidDrag = (water ? 2.5 : 6.0) * under;
				b.fluidSpinDrag = (water ? 2.0 : 5.0) * under;
			}
			Vec3 flow = fluid.getFlow(level, at);
			b.flowX = flow.x * CURRENT;
			b.flowY = 0.0;
			b.flowZ = flow.z * CURRENT;
			// A bubble column lifts a body (over soul sand) or pulls it down (over magma), as on the client.
			var state = level.getBlockState(at);
			if (state.is(net.minecraft.world.level.block.Blocks.BUBBLE_COLUMN)) {
				b.flowY = state.getValue(net.minecraft.world.level.block.BubbleColumnBlock.DRAG_DOWN) ? MAGMA_PULL : SOUL_SAND_LIFT;
			}
		}
		for (int i = 0; i < ragdoll.bodies.length; i++) {
			ragdoll.lavaTicks[i] = inLava[groups[i]] ? ragdoll.lavaTicks[i] + 1 : 0;
		}
	}

	/**
	 * An explosion or a wind charge's burst went off: the bodies lying near it are thrown away from it. A body made this
	 * tick is left alone: the blast that killed it throws it when it is made (see Ragdoll Stuff's blow).
	 */
	public static void blast(ServerLevel level, Vec3 centre, float radius, boolean wind) {
		Host host = HOSTS.get(level);
		if (host == null) {
			return;
		}
		for (ServerRagdoll ragdoll : host.ragdolls) {
			if (ragdoll.age > 0 && !ragdoll.island.failed) {
				com.frostfleee.lib.physics.Blasts.push(ragdoll.island, centre.x, centre.y, centre.z, radius, wind);
			}
		}
	}

	/** Whether what set an explosion off is a wind charge (a player's or a breeze's): its burst pushes and harms nothing. */
	public static boolean isWindCharge(net.minecraft.world.entity.Entity source) {
		// By the entity's id (wind_charge, breeze_wind_charge, and modded ones named so), never by its class: the released
		// Fabric and Quilt game names its classes class_1234, and a wind charge was taken for an explosion there.
		return source != null && BuiltInRegistries.ENTITY_TYPE.getKey(source.getType()).getPath().contains("wind_charge");
	}

	/** Players and mobs walking into a body push it along; nothing pushes back. A corpse only with Push Bodies on. */
	private static void pushedByWalkers(ServerLevel level, ServerRagdoll ragdoll) {
		if (!ragdoll.living && !com.frostfleee.lib.core.DeathSettings.get().pushBodies) {
			return;
		}
		int[] groups = ragdoll.island.groups();
		for (int piece = 0; piece < groups.length; piece++) {
			if (groups[piece] != piece || ragdoll.bodies[piece].gone) {
				continue;
			}
			// Round the part the piece goes by: the torso, or, for a part that came off, that part.
			Body t = ragdoll.bodies[piece];
			double reach = piece == 0 ? 2.0 : 1.5;
			AABB around = new AABB(t.x - reach, t.y - reach, t.z - reach, t.x + reach, t.y + reach, t.z + reach);
			net.minecraft.world.entity.player.Player holder = ragdoll.holderOf(piece);
			for (Entity walker : level.getEntities(ragdoll.entity, around, e -> e instanceof LivingEntity living && living.isAlive() && !living.isSpectator())) {
				if (of(walker) != null || walker == holder || walker.getId() == ragdoll.entityId) {
					// (The last: an entity that stands for this body, such as a corpse's mannequin, moved with it.)
					// A limp body pushes nothing, and whoever carries a body does not push it away.
					continue;
				}
				pushedBy(ragdoll, piece, groups, walker);
			}
		}
	}

	/** One living thing walks into one piece of the body. */
	private static void pushedBy(ServerRagdoll ragdoll, int piece, int[] groups, Entity walker) {
		Vec3 moved = walker.position().subtract(walker.xo, walker.yo, walker.zo);
		double speed = Math.sqrt(moved.x * moved.x + moved.z * moved.z);
		if (speed > 1.0) {
			// Over a block in one tick is a teleport, not a walk: it pushes nothing.
			return;
		}
		AABB box = walker.getBoundingBox().inflate(0.1);
		for (int i = piece; i < groups.length; i++) {
			Body b = ragdoll.bodies[i];
			if (groups[i] != piece
					|| !box.contains(b.x, b.y, b.z) && !box.intersects(b.x - b.hx, b.y - b.hy, b.z - b.hz, b.x + b.hx, b.y + b.hy, b.z + b.hz)) {
				continue;
			}
			double dx = b.x - walker.getX(), dz = b.z - walker.getZ();
			double d = Math.max(0.05, Math.sqrt(dx * dx + dz * dz));
			double push = 1.5 + speed * 20.0;
			b.vx += dx / d * push * 0.3 + moved.x * 20.0 * 0.5;
			b.vz += dz / d * push * 0.3 + moved.z * 20.0 * 0.5;
			ragdoll.island.wake(i);
		}
	}

	/** A held part is pulled towards a point in front of the holder's eyes, like a spring. */
	private static void carry(ServerRagdoll ragdoll, ServerRagdoll.Grip grip) {
		var player = grip.player;
		// Dropped when the holder walked away from it: further than their reach and a little more (never less than 8 blocks).
		// Measured to the piece held (its torso, for a whole body): the rest of a body that came apart can lie anywhere.
		double away = Math.max(8.0, reach(player) + 3.0);
		Body held = ragdoll.bodies[ragdoll.island.groups()[grip.body]];
		if (player.isRemoved() || !player.isAlive() || player.level() != ragdoll.entity.level() || player.distanceToSqr(held.x, held.y, held.z) > away * away) {
			drop(ragdoll, player);
			return;
		}
		Vec3 eye = player.getEyePosition();
		Vec3 target = eye.add(player.getLookAngle().scale(grip.distance));
		com.frostfleee.lib.physics.Hold.pull(ragdoll.bodies, grip.body, target.x, target.y, target.z, -Math.toRadians(player.getYRot()));
		ragdoll.island.wake(grip.body);
	}

	/** Forgets every body in a level that is going away (or all of them when the server stops). */
	public static void clear(Level level) {
		Host host = HOSTS.remove(level);
		if (host != null) {
			host.ragdolls.clear();
			host.world.clear();
		}
	}

	public static void clearAll() {
		HOSTS.clear();
	}
}
