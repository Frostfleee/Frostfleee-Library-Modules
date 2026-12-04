package com.frostfleee.lib.server;

import com.frostfleee.lib.core.JointRole;
import com.frostfleee.lib.physics.Body;
import com.frostfleee.lib.physics.Joint;
import com.frostfleee.lib.world.WorldCompat;
import java.util.Random;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.LivingEntity;

/**
 * The corpses that do not simply fall over, on the server: the same rules as Ragdoll Deaths' own bodies (the client's
 * SpecialBodies), so a corpse every player sees comes apart as theirs would.
 *
 * <ul>
 * <li><b>Skeletons</b> always come apart at the joints: a hard blow breaks them at once; after a gentle death the body
 * falls whole and breaks where it lands; one that never lands lets its bones go after {@link #LOOSEN_TICKS}.</li>
 * <li><b>The snow golem</b> loses its head, which falls off and rolls.</li>
 * <li><b>Blazes and breezes</b> drop their rods, which fly out the way they circled.</li>
 * </ul>
 */
public final class CorpseSpecials {
	private enum Kind {
		SKELETON, SNOW_GOLEM, RODS
	}

	/** A blow at least this many times a plain hit's knockback shatters a skeleton outright. */
	private static final double SHATTER_STRENGTH = 1.5;
	/** A bone whose speed changes by this much within one tick (blocks per second) has hit something hard enough to snap off. */
	private static final double SNAP_SPEED = 9.0;
	/** A skeleton that has not landed this long after death (1.5 seconds) lets its bones go where they are. */
	public static final int LOOSEN_TICKS = 30;
	/** How hard the bones scatter when a skeleton that fell whole breaks on landing. */
	private static final double LANDING_SCATTER = 0.6;

	private final Kind kind;
	private final Random random;
	private final double[] before;
	private boolean first = true;
	private int ticks;
	/** How a skeleton came apart, for the self-tests: "blow", "landing", "loosened", or null while still whole. */
	public String brokeBy;

	private CorpseSpecials(Kind kind, int bodies, long seed) {
		this.kind = kind;
		this.before = new double[bodies * 3];
		this.random = new Random(seed);
	}

	/**
	 * The special behaviour for a corpse just made and struck, or null for an ordinary one.
	 *
	 * @param blowStrength how hard the killing blow was, as a multiple of a plain hit's knockback
	 */
	static CorpseSpecials create(ServerRagdoll ragdoll, double blowStrength) {
		LivingEntity entity = ragdoll.entity;
		long seed = entity.getUUID().getLeastSignificantBits() ^ 0x5DEECE66DL;
		String id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
		if (WorldCompat.isSkeleton(entity)) {
			CorpseSpecials made = new CorpseSpecials(Kind.SKELETON, ragdoll.bodies.length, seed);
			if (blowStrength >= SHATTER_STRENGTH) {
				made.snapAll(ragdoll, 2.5);
				made.brokeBy = "blow";
			}
			return made;
		}
		if (WorldCompat.isSnowGolem(entity)) {
			CorpseSpecials made = new CorpseSpecials(Kind.SNOW_GOLEM, ragdoll.bodies.length, seed);
			// The pumpkin (or the bare head) is only resting on top: it comes off, nudged a little to one side.
			for (Joint joint : ragdoll.island.joints) {
				if (ragdoll.roles[indexOf(ragdoll.bodies, joint.b)] == JointRole.HEAD) {
					made.snap(ragdoll, joint, 1.2);
				}
			}
			return made;
		}
		if (id.equals("minecraft:blaze") || id.equals("minecraft:breeze")) {
			CorpseSpecials made = new CorpseSpecials(Kind.RODS, ragdoll.bodies.length, seed);
			Body core = ragdoll.bodies[0];
			for (Joint joint : ragdoll.island.joints) {
				if (ragdoll.roles[indexOf(ragdoll.bodies, joint.b)] != JointRole.ROD) {
					continue;
				}
				// A rod leaves the way it was circling: outward from the middle, and tumbling.
				Body rod = joint.b;
				double ox = rod.x - core.x, oz = rod.z - core.z;
				double flat = Math.hypot(ox, oz);
				if (flat > 1.0E-3) {
					rod.vx += ox / flat * 2.5;
					rod.vz += oz / flat * 2.5;
				}
				made.snap(ragdoll, joint, 1.5);
				rod.wx += (made.random.nextDouble() - 0.5) * 12.0;
				rod.wz += (made.random.nextDouble() - 0.5) * 12.0;
			}
			return made;
		}
		return null;
	}

	private void snap(ServerRagdoll ragdoll, Joint joint, double scatter) {
		if (joint.broken) {
			return;
		}
		ragdoll.island.release(joint);
		Body part = joint.b;
		part.vx += (random.nextDouble() - 0.5) * 2.0 * scatter;
		part.vy += random.nextDouble() * scatter;
		part.vz += (random.nextDouble() - 0.5) * 2.0 * scatter;
		part.wx += (random.nextDouble() - 0.5) * 4.0 * scatter;
		part.wy += (random.nextDouble() - 0.5) * 4.0 * scatter;
		part.wz += (random.nextDouble() - 0.5) * 4.0 * scatter;
		ragdoll.island.wake();
	}

	private void snapAll(ServerRagdoll ragdoll, double scatter) {
		for (Joint joint : ragdoll.island.joints) {
			snap(ragdoll, joint, scatter);
		}
	}

	private static void loosenAll(ServerRagdoll ragdoll) {
		for (Joint joint : ragdoll.island.joints) {
			if (!joint.broken) {
				ragdoll.island.release(joint);
			}
		}
	}

	private static boolean allBroken(ServerRagdoll ragdoll) {
		for (Joint joint : ragdoll.island.joints) {
			if (!joint.broken) {
				return false;
			}
		}
		return true;
	}

	/** Whether some part other than the legs rests on, or has just struck, something that is not part of the body. */
	private static boolean touchesOutside(ServerRagdoll ragdoll) {
		Body[] bodies = ragdoll.bodies;
		for (int i = 0; i < bodies.length; i++) {
			if (ragdoll.roles[i] == JointRole.LEG) {
				continue;
			}
			Body b = bodies[i];
			for (int m = 0; m < b.heldCount(); m++) {
				if (indexOf(bodies, b.heldWith(m)) < 0) {
					return true;
				}
			}
		}
		return false;
	}

	/** Whether every joint has let go (for the self-tests). */
	public boolean apart(ServerRagdoll ragdoll) {
		return allBroken(ragdoll);
	}

	/** After each tick of physics. */
	void afterTick(ServerRagdoll ragdoll) {
		Body[] bodies = ragdoll.bodies;
		if (kind == Kind.SKELETON) {
			ticks++;
			if (!allBroken(ragdoll)) {
				if (ragdoll.island.asleep || touchesOutside(ragdoll)) {
					// It fell whole and has come down on something: it breaks apart where it lies.
					snapAll(ragdoll, LANDING_SCATTER);
					if (brokeBy == null) {
						brokeBy = "landing";
					}
				} else if (ticks >= LOOSEN_TICKS) {
					// Still falling or floating (the void, deep water): the bones only part, with no throw.
					loosenAll(ragdoll);
					if (brokeBy == null) {
						brokeBy = "loosened";
					}
				}
			}
			// A bone that was just stopped short (it hit the ground, a wall) breaks off at its joints.
			if (!first && !ragdoll.island.asleep) {
				for (int i = 0; i < bodies.length; i++) {
					Body b = bodies[i];
					double dx = b.vx - before[i * 3], dy = b.vy - before[i * 3 + 1], dz = b.vz - before[i * 3 + 2];
					if (dx * dx + dy * dy + dz * dz < SNAP_SPEED * SNAP_SPEED) {
						continue;
					}
					for (Joint joint : ragdoll.island.joints) {
						if (joint.a == b || joint.b == b) {
							snap(ragdoll, joint, 0.8);
						}
					}
				}
			}
		}
		for (int i = 0; i < bodies.length; i++) {
			before[i * 3] = bodies[i].vx;
			before[i * 3 + 1] = bodies[i].vy;
			before[i * 3 + 2] = bodies[i].vz;
		}
		first = false;
	}

	private static int indexOf(Body[] bodies, Body body) {
		for (int i = 0; i < bodies.length; i++) {
			if (bodies[i] == body) {
				return i;
			}
		}
		return 0;
	}
}
