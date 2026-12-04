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
		if (!(entity.level() instanceof ServerLevel level)) {
			return null;
		}
		ServerRagdoll existing = of(entity);
		if (existing != null) {
			return existing;
		}
		String id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
		// A corpse has knees and elbows when Ragdoll Deaths' Knees and Elbows is on (its arms and legs in two hinged parts,
		// measured as the client builds them); a living ragdoll keeps whole limbs.
		Rig rig = RigBook.find(id, entity.isBaby(), !living && com.frostfleee.lib.core.DeathSettings.get().kneesAndElbows);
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
		ServerRagdoll ragdoll = new ServerRagdoll(entity, living, keys, roles, bodies, joints, island);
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
		Rig earlierRig = RigBook.find(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString(), entity.isBaby());
		if (earlierRig == null || earlierPose == null) {
			return;
		}
		// Both at rest where the mob stands now: the new body has not moved yet.
		carry(place(entity, earlierRig).bodies(), earlierKeys, earlierPose, ragdoll.keys, ragdoll.bodies);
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
		// One holder at a time: a body someone holds cannot be taken from them.
		if (ragdoll.holder != null && ragdoll.holder != player) {
			return false;
		}
		ragdoll.holder = player;
		ragdoll.heldBody = Math.max(0, Math.min(body, ragdoll.bodies.length - 1));
		// From one block to the holder's reach for mobs (attributes, weapons and mods change it), with a little room for lag.
		ragdoll.holdDistance = Math.max(1.0, Math.min(distance, reach(player) + 0.5));
		ragdoll.island.wake();
		return true;
	}

	/** A player's reach for mobs: their entity interaction range, as attributes, weapons and mods make it. */
	public static double reach(net.minecraft.world.entity.player.Player player) {
		double reach = player.entityInteractionRange();
		return Double.isFinite(reach) && reach > 1.0 ? reach : 1.0;
	}

	public static void drop(ServerRagdoll ragdoll) {
		ragdoll.holder = null;
		com.frostfleee.lib.physics.Hold.release(ragdoll.bodies);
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
				if (ragdoll.holder != null) {
					carry(ragdoll);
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
			if (ragdoll.island.failed || ragdoll.bodies[0].y < com.frostfleee.lib.world.WorldCompat.minY(level) - FALL_LIMIT) {
				if (ragdoll.island.failed) {
					Lib.LOGGER.warn("The physics of a {} body broke down; it is removed", BuiltInRegistries.ENTITY_TYPE.getKey(ragdoll.entity.getType()));
				} else {
					Lib.LOGGER.info("A {} body fell out of the world at {}; it is removed", BuiltInRegistries.ENTITY_TYPE.getKey(ragdoll.entity.getType()), ragdoll.torso());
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
	 * Water and lava hold a body up and slow it: a living ragdoll lighter in water than in lava, a corpse as Ragdoll
	 * Deaths' bodies are (Water Behavior, Sink in Lava; see Corpses).
	 */
	private static void fluids(ServerLevel level, ServerRagdoll ragdoll) {
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		boolean wet = false, inLava = false;
		com.frostfleee.lib.core.RagdollConfig deaths = ragdoll.living ? null : com.frostfleee.lib.core.DeathSettings.get();
		for (int i = 0; i < ragdoll.bodies.length; i++) {
			Body b = ragdoll.bodies[i];
			FluidState fluid = level.getFluidState(at.set(b.x, b.y, b.z));
			if (fluid.isEmpty()) {
				b.lift = b.fluidDrag = b.fluidSpinDrag = 0.0;
				b.flowX = b.flowY = b.flowZ = 0.0;
				continue;
			}
			wet = true;
			boolean water = fluid.is(FluidTags.WATER);
			inLava |= !water;
			double top = at.getY() + fluid.getHeight(level, at);
			double under = Math.max(0.0, Math.min(1.0, (top - (b.y - b.halfHeight())) / (2.0 * b.halfHeight())));
			if (deaths != null) {
				Corpses.fluid(b, ragdoll.roles[i], i == 0, !water, under, ragdoll.lavaTicks, deaths);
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
		ragdoll.lavaTicks = inLava ? ragdoll.lavaTicks + 1 : 0;
		if (wet && ragdoll.island.asleep) {
			ragdoll.island.wake();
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
		Body t = ragdoll.bodies[0];
		AABB around = new AABB(t.x - 2.0, t.y - 2.0, t.z - 2.0, t.x + 2.0, t.y + 2.0, t.z + 2.0);
		for (Entity walker : level.getEntities(ragdoll.entity, around, e -> e instanceof LivingEntity living && living.isAlive() && !living.isSpectator())) {
			if (of(walker) != null || walker == ragdoll.holder) {
				// A limp body pushes nothing, and whoever carries a body does not push it away.
				continue;
			}
			Vec3 moved = walker.position().subtract(walker.xo, walker.yo, walker.zo);
			double speed = Math.sqrt(moved.x * moved.x + moved.z * moved.z);
			if (speed > 1.0) {
				// Over a block in one tick is a teleport, not a walk: it pushes nothing.
				continue;
			}
			AABB box = walker.getBoundingBox().inflate(0.1);
			for (Body b : ragdoll.bodies) {
				if (!box.contains(b.x, b.y, b.z) && !box.intersects(b.x - b.hx, b.y - b.hy, b.z - b.hz, b.x + b.hx, b.y + b.hy, b.z + b.hz)) {
					continue;
				}
				double dx = b.x - walker.getX(), dz = b.z - walker.getZ();
				double d = Math.max(0.05, Math.sqrt(dx * dx + dz * dz));
				double push = 1.5 + speed * 20.0;
				b.vx += dx / d * push * 0.3 + moved.x * 20.0 * 0.5;
				b.vz += dz / d * push * 0.3 + moved.z * 20.0 * 0.5;
				ragdoll.island.wake();
			}
		}
	}

	/** A held part is pulled towards a point in front of the holder's eyes, like a spring. */
	private static void carry(ServerRagdoll ragdoll) {
		var player = ragdoll.holder;
		// Dropped when the holder walked away from it: further than their reach and a little more (never less than 8 blocks).
		double away = Math.max(8.0, reach(player) + 3.0);
		if (player.isRemoved() || !player.isAlive() || player.level() != ragdoll.entity.level() || player.distanceToSqr(ragdoll.torso()) > away * away) {
			drop(ragdoll);
			return;
		}
		Vec3 eye = player.getEyePosition();
		Vec3 target = eye.add(player.getLookAngle().scale(ragdoll.holdDistance));
		com.frostfleee.lib.physics.Hold.pull(ragdoll.bodies, ragdoll.heldBody, target.x, target.y, target.z, -Math.toRadians(player.getYRot()));
		ragdoll.island.wake();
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
