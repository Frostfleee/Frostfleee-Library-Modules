package com.frostfleee.lib.core;

/**
 * How water and lava hold a dead body up and slow it, by Ragdoll Deaths' settings (Water Behavior, Sink in Lava): the
 * same numbers for a body a client runs and a corpse the server runs, so a corpse floats and sinks the same either way.
 */
public final class DeathFluids {
	public static final double GRAVITY = 32.0;
	/** How readily each part floats, as its buoyancy against its weight: above 1 it rises, below it sinks. */
	public static final double TORSO_FLOAT = 1.35;
	public static final double TORSO_NEUTRAL = 1.0;
	public static final double TORSO_SINK = 0.75;
	public static final double HEAD_FLOAT = 1.1;
	public static final double LIMB_FLOAT = 0.97;
	/** Lava is denser than water: everything floats higher in it, until it starts to sink in. */
	public static final double LAVA_FLOAT = 1.6;
	public static final double LAVA_SINKING = 0.9;
	/** How strongly water and lava hold a fully submerged part back, per second, moving and turning. */
	public static final double WATER_DRAG = 2.2;
	public static final double WATER_SPIN_DRAG = 2.5;
	public static final double LAVA_DRAG = 7.0;
	/**
	 * Drag that grows with speed, per block of speed: a body hitting the water fast is stopped within a block or two,
	 * as water really does, while one floating gently is held back no more than before.
	 */
	public static final double WATER_SPEED_DRAG = 0.3;
	public static final double LAVA_SPEED_DRAG = 0.6;
	/** After this long in lava, with Sink in Lava on, the body starts to go under. */
	public static final int LAVA_SINK_TICKS = 50;
	/** And after this long it is gone. */
	public static final int LAVA_GONE_TICKS = LAVA_SINK_TICKS + 40;

	private DeathFluids() {
	}

	/** How readily a part floats in water. */
	public static double waterFloat(JointRole role, boolean torso, RagdollConfig config) {
		if (torso) {
			return switch (config.waterBehavior) {
				case FLOAT -> TORSO_FLOAT;
				case SINK -> TORSO_SINK;
				case NEUTRAL -> TORSO_NEUTRAL;
			};
		}
		double sink = config.waterBehavior == WaterBehavior.SINK ? 0.85 : 1.0;
		return (role == JointRole.HEAD ? HEAD_FLOAT : LIMB_FLOAT) * sink;
	}

	/** How readily a part floats in lava, once the body has been in it this many ticks. */
	public static double lavaFloat(int lavaTicks, RagdollConfig config) {
		return config.lavaSink && lavaTicks > LAVA_SINK_TICKS ? LAVA_SINKING : LAVA_FLOAT;
	}

	/** Whether a body in lava this many ticks is gone (Sink in Lava). */
	public static boolean goneInLava(int lavaTicks, RagdollConfig config) {
		return config.lavaSink && lavaTicks > LAVA_GONE_TICKS;
	}
}
