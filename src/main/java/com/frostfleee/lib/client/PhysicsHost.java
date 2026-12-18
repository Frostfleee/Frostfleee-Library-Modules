package com.frostfleee.lib.client;

import com.frostfleee.lib.world.BlockColliders;
import com.frostfleee.lib.core.RagdollConfig;
import com.frostfleee.lib.physics.PhysicsWorld;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.Level;

/**
 * Runs the physics for every ragdoll in the level the player is in. Physics advances only in the client tick,
 * three fixed steps of 1/60 s each; frames in between are drawn by blending the recorded steps, so drawing a frame
 * never steps physics or looks at the world.
 */
final class PhysicsHost {
	static final PhysicsHost INSTANCE = new PhysicsHost();
	/** How hard a limp body that is hurt again bleeds (a death blow is 0 to 3). */
	private static final double HURT_BLEED = 1.0;
	static final boolean DEBUG = System.getenv("RAGDOLL_DEBUG") != null;

	/** How often, in ticks, sleeping bodies check whether the blocks around them changed. */
	private static final int WAKE_CHECK_TICKS = 4;
	private static final int REPORT_TICKS = 100;

	private final PhysicsWorld world = new PhysicsWorld();
	private final FluidForces fluids = new FluidForces();
	private final Impacts impacts = new Impacts();
	/** Physics time per tick, in milliseconds, above which the solve is lightened. */
	private static final double SOFT_BUDGET_MS = 2.0;
	private static final int STRAIN_TICKS = 20;
	private int strained;
	/** For the self-test: how many ticks ran with the lightest solve. RAGDOLL_STRAIN=1 makes every tick do so. */
	static long strainedTicks;
	private static final boolean ALWAYS_STRAINED = SelfTest.ANY && System.getenv("RAGDOLL_STRAIN") != null;
	private int burning, burningLastTick;
	private final List<PhysicsRagdoll> ragdolls = new ArrayList<>();
	private Level level;
	private long ticks;
	private double spentMs;
	private double worstMs;
	private int measured;

	private PhysicsHost() {
	}

	void add(PhysicsRagdoll ragdoll) {
		Level in = ragdoll.entity.level();
		if (in != level) {
			clear();
			level = in;
			world.colliders = new BlockColliders(in);
		}
		RemoteRagdolls.Remote remote = RemoteRagdolls.of(ragdoll.entity.getId());
		if (remote != null && !remote.ended()) {
			// The server runs this body: it is only drawn here, where the server says it is.
			ragdoll.follow(remote);
		} else {
			world.add(ragdoll.island);
		}
		ragdolls.add(ragdoll);
		RigDump.record(ragdoll);
		// The self-test logs every body it builds: a body flung later is then known to have been built late or not.
		if (DEBUG || SelfTest.ANY) {
			var torso = ragdoll.bodies[ragdoll.torso];
			RagdollClient.LOGGER.info("[physics] built {} parts for {} at torso ({}, {}, {}), entity at {}; {}; torso speed ({}, {}, {})", ragdoll.bodies.length,
					EntityFilter.idOf(ragdoll.entity.getType()), fmt(torso.x), fmt(torso.y), fmt(torso.z), ragdoll.entity.position(), ragdoll.blow,
					fmt(torso.vx), fmt(torso.vy), fmt(torso.vz));
		}
	}

	/**
	 * A body this client built on its own, for a mob whose body the server now says it runs: it follows the server's.
	 * Built with other parts than the server's (knees and elbows on one side only), it is built again on the next frame
	 * to match, as a part cannot follow one of another shape.
	 */
	void attachRemote(RemoteRagdolls.Remote remote) {
		for (PhysicsRagdoll ragdoll : List.copyOf(ragdolls)) {
			if (ragdoll.remote == null && ragdoll.built() && !ragdoll.failed && ragdoll.entity.getId() == remote.entityId) {
				if (ragdoll.bends() != remote.bends()) {
					remove(ragdoll);
					ragdoll.unbuild();
					if (DEBUG || SelfTest.ANY) {
						RagdollClient.LOGGER.info("[physics] {} is built again to match the server's body (knees and elbows {})", EntityFilter.idOf(ragdoll.entity.getType()), remote.bends());
					}
					continue;
				}
				world.remove(ragdoll.island);
				ragdoll.follow(remote);
			}
		}
	}

	void remove(PhysicsRagdoll ragdoll) {
		if (ragdolls.remove(ragdoll)) {
			world.remove(ragdoll.island);
			ragdoll.closeScorches();
			if (DEBUG) {
				StackTraceElement[] trace = Thread.currentThread().getStackTrace();
				RagdollClient.LOGGER.info("[physics] removed {} (lava ticks {}), via {} <- {}", EntityFilter.idOf(ragdoll.entity.getType()), java.util.Arrays.toString(ragdoll.lavaTicks),
						trace.length > 3 ? trace[3].getMethodName() : "?", trace.length > 4 ? trace[4].getMethodName() : "?");
			}
		}
	}

	void clear() {
		for (PhysicsRagdoll ragdoll : ragdolls) {
			ragdoll.closeScorches();
		}
		ragdolls.clear();
		world.clear();
		level = null;
	}

	int count() {
		return ragdolls.size();
	}

	/**
	 * An explosion or a wind charge went off: the bodies this client runs that already lie near it are thrown. A body
	 * made in the last half second is left alone: the blast that killed it threw it when it was made.
	 */
	void blast(net.minecraft.world.phys.Vec3 centre, double radius, boolean wind) {
		for (PhysicsRagdoll ragdoll : ragdolls) {
			if (ragdoll.remote == null && ragdoll.built() && !ragdoll.failed && !ragdoll.island.failed && ragdoll.ticksRun() >= 10) {
				com.frostfleee.lib.physics.Blasts.push(ragdoll.island, centre.x, centre.y, centre.z, radius, wind);
			}
		}
	}

	List<PhysicsRagdoll> ragdolls() {
		return ragdolls;
	}

	/**
	 * Whether this body in lava may test its pixels this tick. The bodies in lava take turns, one a tick: testing a whole
	 * skin is slow, and a burn showing a few ticks later does not matter.
	 */
	boolean scorchTurn() {
		int index = burning++;
		return burningLastTick <= 1 || ticks % burningLastTick == index % burningLastTick;
	}

	void tick() {
		if (ragdolls.isEmpty()) {
			return;
		}
		long start = System.nanoTime();
		ticks++;
		burningLastTick = burning;
		burning = 0;
		world.worldStamp++;
		RagdollConfig config = ConfigStore.get();
		world.substeps = switch (config.physicsQuality) {
			case LOW -> 2;
			case MEDIUM -> 3;
			case HIGH -> 4;
		};
		// On Low, bodies fall through each other instead of piling up: checking every body against every other is
		// the costliest part of a crowd.
		world.bodyCollisions = config.physicsQuality != RagdollConfig.Quality.LOW;
		if (strained > 0 || ALWAYS_STRAINED) {
			strainedTicks++;
			// The last ticks ran over budget: the lightest solve until the crowd has settled.
			world.substeps = 2;
			world.bodyCollisions = false;
		}
		com.frostfleee.lib.world.Pistons.beginTick();
		for (int i = 0; i < ragdolls.size(); i++) {
			PhysicsRagdoll ragdoll = ragdolls.get(i);
			ragdoll.startTick();
			if (ragdoll.remote != null) {
				ragdoll.followPieces();
				continue;
			}
			// A block broken under a resting body, or placed into it, sets it moving again; so does water flowing onto it.
			if (ragdoll.island.asleep && (ticks + i) % WAKE_CHECK_TICKS == 0) {
				if (world.worldChanged(ragdoll.island)) {
					ragdoll.island.wake();
				} else {
					fluids.wakeWhereFlowing(ragdoll);
				}
			}
			// Living players and mobs walking into the body push it along (and wake it); nothing pushes back. Who is near
			// is found once a tick; the pushes are given before each step, below.
			ragdoll.walkers = null;
			if (config.pushBodies && !ragdoll.failed) {
				BodyPushing.find(ragdoll);
				BodyPushing.push(ragdoll, 0.0);
			}
			// A piston moving a block into the body carries it along (and wakes it).
			if (!ragdoll.failed && ragdoll.entity.level() != null) {
				com.frostfleee.lib.world.Pistons.push(ragdoll.entity.level(), ragdoll.island);
			}
			if (!ragdoll.island.asleep) {
				fluids.apply(ragdoll, ConfigStore.get());
			}
		}
		for (int step = 1; step <= PhysicsRagdoll.STEPS_PER_TICK; step++) {
			if (step > 1) {
				for (int i = 0; i < ragdolls.size(); i++) {
					PhysicsRagdoll ragdoll = ragdolls.get(i);
					if (ragdoll.walkers != null && !ragdoll.failed && ragdoll.remote == null) {
						BodyPushing.push(ragdoll, (step - 1) / (double) PhysicsRagdoll.STEPS_PER_TICK);
					}
				}
			}
			BodyHandling.carry();
			world.step();
			for (int i = 0; i < ragdolls.size(); i++) {
				PhysicsRagdoll ragdoll = ragdolls.get(i);
				if (ragdoll.remote != null) {
					ragdoll.followStep(step);
					ragdoll.capture(step);
				} else if (ragdoll.island.failed) {
					if (!ragdoll.failed) {
						var b = ragdoll.bodies[ragdoll.torso];
						RagdollClient.LOGGER.warn("The physics of a {} body broke down (its state became invalid); it is removed. Torso at ({}, {}, {}), lift {}, drag {}",
								EntityFilter.idOf(ragdoll.entity.getType()), b.x, b.y, b.z, b.lift, b.fluidDrag);
					}
					ragdoll.failed = true;
				} else {
					ragdoll.capture(step);
				}
			}
		}
		for (int i = 0; i < ragdolls.size(); i++) {
			PhysicsRagdoll ragdoll = ragdolls.get(i);
			if (ragdoll.remote != null) {
				// Parts the server's corpse lost (Dismemberment) spray blood once, where they came off.
				// A living body that is hurt again while limp (hit, or a fall) bleeds as from the blow that made it go limp.
				if (ragdoll.remote.living && ragdoll.built()) {
					if (ragdoll.entity.hurtTime > ragdoll.lastHurtTime && Blood.active(ragdoll, config)) {
						Blood.blow(ragdoll, HURT_BLEED);
					}
					ragdoll.lastHurtTime = ragdoll.entity.hurtTime;
				}
				if (ragdoll.built() && !ragdoll.remote.cutsShown && ragdoll.remote.partsOff.length > 0) {
					ragdoll.remote.cutsShown = true;
					ragdoll.partsOff = ragdoll.remote.partsOff.length;
					if (Blood.active(ragdoll, config)) {
						Blood.remoteCuts(ragdoll, ragdoll.remote.partsOff);
					}
				}
				continue;
			}
			if (ragdoll.special != null && !ragdoll.failed) {
				ragdoll.special.afterTick(ragdoll);
			}
			if (!ragdoll.failed && Blood.active(ragdoll, config)) {
				Blood.tick(ragdoll);
			}
			if (!ragdoll.failed && !ragdoll.island.asleep && (config.impactSounds || config.impactParticles || config.blood)) {
				impacts.afterTick(ragdoll, config);
			}
		}
		budget((System.nanoTime() - start) / 1.0e6);
		if (DEBUG) {
			double ms = (System.nanoTime() - start) / 1.0e6;
			spentMs += ms;
			worstMs = Math.max(worstMs, ms);
			if (++measured == REPORT_TICKS) {
				int awake = 0;
				for (PhysicsRagdoll ragdoll : ragdolls) {
					awake += ragdoll.island.asleep ? 0 : 1;
				}
				RagdollClient.LOGGER.info("[physics] {} bodies ({} awake): average {} ms per tick, worst {} ms over the last {} ticks",
						ragdolls.size(), awake, fmt(spentMs / measured), fmt(worstMs), measured);
				spentMs = worstMs = 0.0;
				measured = 0;
			}
		}
	}

	/**
	 * Keeps physics from eating the frame: a tick over the budget switches the next ticks to the lightest solve. Bodies
	 * are never let go early for time (they were, oldest first, until 1.2.3): how many lie at once is the player's to
	 * choose, with Max Active Ragdolls and Body Lifetime.
	 */
	private void budget(double ms) {
		strained = ms > SOFT_BUDGET_MS ? STRAIN_TICKS : Math.max(0, strained - 1);
	}

	private static String fmt(double value) {
		return String.format(java.util.Locale.ROOT, "%.3f", value);
	}
}
