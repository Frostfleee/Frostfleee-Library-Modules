package com.frostfleee.lib.client;

import com.frostfleee.lib.core.LimbBend;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * For the self-test and with RAGDOLL_WATCH set: catches a body part that is not drawn where its physics body is, or that
 * jumps or spins impossibly fast from one frame to the next. Such a glitch lasts a frame or two, too short to see in a
 * screenshot, so every drawn part is compared.
 */
final class PoseWatch {
	static final boolean ON = SelfTest.ANY || System.getenv("RAGDOLL_WATCH") != null;

	private static final double MISMATCH_DEGREES = 3.0, MISMATCH_BLOCKS = 0.03;
	/** A jump: at least this big, and faster than any body really turns or moves. */
	private static final double JUMP_DEGREES = 30.0, JUMP_DEGREES_PER_TICK = 120.0, JUMP_BLOCKS = 1.5, JUMP_BLOCKS_PER_TICK = 6.0;
	/** How many times the same kind of trouble with the same part of the same mob is written to the log. */
	private static final int MAX_LOGGED = 2;
	/** The same for shakes, which the self-test counts over a whole game: each one it counted should be in the log. */
	private static final int MAX_LOGGED_SHAKES = 40;

	/** How many times a part was drawn away from its body, and how many times one jumped. */
	static long mismatches, jumps;
	/** How many times a part reversed its turn at speed from one tick to the next: it is shaking. */
	static long shakes;
	/**
	 * The same, counting a body once each moment however many of its parts shook: landing or thrown by a blast, a body
	 * jolts several limbs in the same tick (a spider its four left legs, a zombie three limbs).
	 */
	static long jolts;
	/** Bodies that kept shaking: {@link #TWITCHES} jolts or more, the last at least {@link #TWITCH_TICKS} after the first. */
	static long twitching;
	/** A zombie whose leg was folded through its body shook at ages 122, 126, 179 and 245: too few for the limit on the total. */
	private static final int TWITCHES = 4;
	private static final double TWITCH_TICKS = 40.0;
	/** The fastest any part turned, in degrees per tick, and which one. */
	static double fastest;
	static String fastestPart = "none";
	private static final double SHAKE_DEGREES_PER_TICK = 12.0;
	private static final Map<String, Integer> logged = new java.util.HashMap<>();
	/**
	 * The shakes counted at a body's latest sampled age: where each shaking part was. A part's overlay (a player's
	 * sleeve or trouser leg, a zombie's hat) is drawn from the same physics part and turns with it, so its shake is the
	 * same one: counted once. Counted twice, five shakes of a 2026-12-03 game read as nine, over the limit of eight;
	 * over 617 games none ever had more than five shaking parts.
	 */
	private static final Map<PhysicsRagdoll, Counted> COUNTED = new java.util.WeakHashMap<>();

	private static final class Counted {
		/** How many moments the body shook at, when the first was, and whether it counts as twitching. */
		int jolts;
		double first;
		boolean twitching;
		double time = Double.NaN;
		final java.util.List<float[]> where = new java.util.ArrayList<>();
	}

	private static final class Seen {
		final Quaternionf rotation = new Quaternionf();
		final Vector3f position = new Vector3f();
		double time;
		// Sampled once a tick, to see how it is turning.
		final Quaternionf sampled = new Quaternionf();
		final Vector3f turn = new Vector3f();
		double sampledAt = -1.0;
	}

	private final Map<Object, Seen> seen = new IdentityHashMap<>();
	private final Matrix4f drawn = new Matrix4f();
	private final Quaternionf wanted = new Quaternionf(), actual = new Quaternionf();
	private final Vector3f wantedAt = new Vector3f(), actualAt = new Vector3f();
	private final Quaternionf delta = new Quaternionf();
	private final Vector3f spin = new Vector3f();

	/** Forgets the last frame: the body was moved on purpose. */
	void reset() {
		seen.clear();
	}

	/**
	 * @param key the part in this model
	 * @param above where the part hangs from
	 * @param target where the part should be
	 * @param time the body's age, in ticks
	 */
	void check(PhysicsRagdoll ragdoll, Object key, ModelPart part, String[] path, Matrix4f above, Matrix4f target, double time, double cameraX, double cameraY, double cameraZ) {
		if (!Double.isNaN(LimbBend.testDegrees)) {
			seen.clear();
			return;
		}
		ModelMath.mul(drawn.set(above), part);
		target.getUnnormalizedRotation(wanted);
		drawn.getUnnormalizedRotation(actual);
		target.getTranslation(wantedAt);
		drawn.getTranslation(actualAt);
		double off = degrees(wanted, actual), away = wantedAt.distance(actualAt);
		if (off > MISMATCH_DEGREES || away > MISMATCH_BLOCKS || Double.isNaN(off) || Double.isNaN(away)) {
			mismatches++;
			log("drawn away from its body", ragdoll, path, off, away, part, above, target);
		}
		// Positions are relative to the camera, which moves: compared in the world.
		wantedAt.add((float) cameraX, (float) cameraY, (float) cameraZ);
		Seen last = seen.get(key);
		if (last == null) {
			last = new Seen();
			seen.put(key, last);
		} else {
			double dt = time - last.time;
			if (dt > 1.0E-3) {
				double turned = degrees(last.rotation, wanted), moved = last.position.distance(wantedAt);
				if (turned > JUMP_DEGREES && turned / dt > JUMP_DEGREES_PER_TICK || moved > JUMP_BLOCKS && moved / dt > JUMP_BLOCKS_PER_TICK) {
					jumps++;
					ragdoll.dumpOnce("jump");
					log(String.format(java.util.Locale.ROOT, "jumped, in %.2f ticks at age %.2f (from %.2f %.2f %.2f to %.2f %.2f %.2f; %s)", dt, time, last.position.x, last.position.y,
							last.position.z, wantedAt.x, wantedAt.y, wantedAt.z, ragdoll.watchReport(key)), ragdoll, path, turned, moved, part, above, target);
				}
			}
		}
		sampleTurn(last, wanted, wantedAt, time, ragdoll, path, part, above, target);
		last.rotation.set(wanted);
		last.position.set(wantedAt);
		last.time = time;
	}

	private void sampleTurn(Seen s, Quaternionf now, Vector3f at, double time, PhysicsRagdoll ragdoll, String[] path, ModelPart part, Matrix4f above, Matrix4f target) {
		if (s.sampledAt < 0.0) {
			s.sampled.set(now);
			s.sampledAt = time;
			return;
		}
		double dt = time - s.sampledAt;
		if (dt < 1.0) {
			return;
		}
		now.mul(delta.set(s.sampled).conjugate(), delta);
		if (delta.w < 0.0F) {
			delta.set(-delta.x, -delta.y, -delta.z, -delta.w);
		}
		double sine = Math.sqrt(delta.x * delta.x + delta.y * delta.y + delta.z * delta.z);
		double perTick = Math.toDegrees(2.0 * Math.atan2(sine, delta.w)) / dt;
		spin.set(delta.x, delta.y, delta.z);
		if (sine > 1.0E-6) {
			spin.mul((float) (perTick / sine));
		} else {
			spin.zero();
		}
		if (perTick > fastest) {
			fastest = perTick;
			fastestPart = EntityFilter.idOf(ragdoll.entity.getType()) + " " + String.join("/", path);
			if (perTick > 55.0) {
				RagdollClient.LOGGER.warn("[pose watch] fastest turn so far: {} {} degrees a tick over {} ticks at age {}, body at {} {} {}, game tick {}", fastestPart,
						number(perTick), number(dt), number(time), number(ragdoll.entity.getX()), number(ragdoll.entity.getY()), number(ragdoll.entity.getZ()),
						ragdoll.entity.level().getGameTime());
				if (perTick > 65.0) {
					ragdoll.dumpOnce("turned " + number(perTick) + " degrees a tick (" + fastestPart + ")");
				}
			}
		}
		double before = s.turn.length();
		if (perTick > SHAKE_DEGREES_PER_TICK && before > SHAKE_DEGREES_PER_TICK && spin.dot(s.turn) < -0.5 * perTick * before) {
			if (firstAt(ragdoll, time, now, at)) {
				shakes++;
				log(String.format(java.util.Locale.ROOT, "shaking at age %.1f over %.1f ticks (entity %d, shake %d; %s)", time, dt, ragdoll.entity.getId(), shakes,
						ragdoll.shakeReport()), ragdoll, path, perTick, before, part, above, target);
			}
		}
		s.turn.set(spin);
		s.sampled.set(now);
		s.sampledAt = time;
	}

	/**
	 * Whether no part of this body turned the same way has already shaken at this age. Parts with the very same rotation
	 * are drawn from one physics part wherever they sit: an overlay over it, or a part hung from it (a 1.21 horse's four
	 * baby legs hang from its body, so one shake of the body read as five, 2026-12-11 Quilt 1.21: ten shakes, six real).
	 */
	private static boolean firstAt(PhysicsRagdoll ragdoll, double time, Quaternionf rotation, Vector3f at) {
		Counted counted = COUNTED.computeIfAbsent(ragdoll, r -> new Counted());
		if (counted.time != time) {
			jolts++;
			counted.jolts++;
			if (counted.jolts == 1) {
				counted.first = time;
			}
			if (!counted.twitching && counted.jolts >= TWITCHES && time - counted.first >= TWITCH_TICKS) {
				counted.twitching = true;
				twitching++;
			}
			counted.time = time;
			counted.where.clear();
		}
		for (float[] w : counted.where) {
			if (Math.abs(w[0] * rotation.x + w[1] * rotation.y + w[2] * rotation.z + w[3] * rotation.w) > 0.99999F) {
				return false;
			}
		}
		counted.where.add(new float[] {rotation.x, rotation.y, rotation.z, rotation.w, at.x, at.y, at.z});
		return true;
	}

	private static double degrees(Quaternionf a, Quaternionf b) {
		double dot = Math.min(1.0, Math.abs(a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w));
		return Math.toDegrees(2.0 * Math.acos(dot));
	}

	private static void log(String what, PhysicsRagdoll ragdoll, String[] path, double degrees, double blocks, ModelPart part, Matrix4f above, Matrix4f target) {
		String id = EntityFilter.idOf(ragdoll.entity.getType()) + " " + String.join("/", path);
		if (logged.merge(id + what.charAt(0), 1, Integer::sum) <= (what.startsWith("shaking") ? MAX_LOGGED_SHAKES : MAX_LOGGED)) {
			RagdollClient.LOGGER.warn("[pose watch] {}: {} ({} degrees, {} blocks; part at {} {} {} angles {} {} {} scale {} {} {}; above {}; target {})", id, what,
					number(degrees), number(blocks), number(part.x), number(part.y), number(part.z), number(part.xRot), number(part.yRot), number(part.zRot),
					number(part.xScale), number(part.yScale), number(part.zScale), row(above), row(target));
		}
	}

	private static String row(Matrix4f m) {
		return number(m.m00()) + " " + number(m.m01()) + " " + number(m.m02()) + " / " + number(m.m10()) + " " + number(m.m11()) + " " + number(m.m12()) + " / "
				+ number(m.m20()) + " " + number(m.m21()) + " " + number(m.m22());
	}

	private static String number(double value) {
		return String.format(java.util.Locale.ROOT, "%.3f", value);
	}
}
