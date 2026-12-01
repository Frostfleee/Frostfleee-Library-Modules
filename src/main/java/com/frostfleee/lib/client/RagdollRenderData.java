package com.frostfleee.lib.client;

import com.frostfleee.lib.core.JointPose;
import com.frostfleee.lib.core.RagdollPose;
import net.minecraft.client.renderer.entity.state.EntityRenderState;

/** The ragdoll data carried on an entity's render state. EntityRenderStateMixin adds the fields to every state. */
public final class RagdollRenderData {
	private RagdollRenderData() {
	}

	public static RagdollPose pose(EntityRenderState state) {
		return ((Holder) state).frostfleeelib$pose();
	}

	public static JointPose joints(EntityRenderState state) {
		return ((Holder) state).frostfleeelib$joints();
	}

	public static void set(EntityRenderState state, RagdollPose pose, JointPose joints) {
		((Holder) state).frostfleeelib$set(pose, joints);
	}

	/** The physics ragdoll this state is drawn from, or null. */
	public static PhysicsRagdoll physics(EntityRenderState state) {
		return (PhysicsRagdoll) ((Holder) state).frostfleeelib$physics();
	}

	/** Whether the state is a body that lava has burnt black. */
	public static boolean charred(EntityRenderState state) {
		PhysicsRagdoll ragdoll = physics(state);
		return ragdoll != null && ragdoll.charredWhole();
	}

	/** The texture to draw the state with: the body's own burnt copy when it has one. Also notes the mob's texture. */
	@SuppressWarnings("unchecked")
	public static <T> T texture(EntityRenderState state, T base) {
		PhysicsRagdoll ragdoll = physics(state);
		int wounds = ((Holder) state).frostfleeelib$wounds();
		if (ragdoll == null) {
			return Wounds.texture(base, wounds, !arrowsOnDead(state));
		}
		ragdoll.baseTexture = base;
		return ragdoll.scorch != null ? (T) ragdoll.scorch.id : Wounds.texture(base, wounds, false);
	}

	static void setPhysics(EntityRenderState state, PhysicsRagdoll ragdoll) {
		((Holder) state).frostfleeelib$setPhysics(ragdoll);
	}

	public interface Holder {
		RagdollPose frostfleeelib$pose();

		JointPose frostfleeelib$joints();

		void frostfleeelib$set(RagdollPose pose, JointPose joints);

		Object frostfleeelib$physics();

		void frostfleeelib$setPhysics(Object ragdoll);

		/** The light to draw the body with, or -1 for the entity's own; for versions whose state has no light. */
		int frostfleeelib$light();

		void frostfleeelib$setLight(int light);

		/** How many stuck arrows to draw on this mob, and the mob's id, which decides where they sit. */
		int frostfleeelib$arrows();

		int frostfleeelib$arrowSeed();

		boolean frostfleeelib$arrowsOnDead();

		void frostfleeelib$setArrows(int count, int seed, boolean dead);

		/** How much blood a hurt mob shows (see Wounds), 0 for none. */
		int frostfleeelib$wounds();

		void frostfleeelib$setWounds(int wounds);
	}

	static void setWounds(EntityRenderState state, int wounds) {
		((Holder) state).frostfleeelib$setWounds(wounds);
	}

	/** Forgets everything about the last body this state was filled for: some versions reuse one state per renderer. */
	public static void clear(EntityRenderState state) {
		set(state, null, null);
		setPhysics(state, null);
		((Holder) state).frostfleeelib$setLight(-1);
		setArrows(state, 0, 0, false);
		setWounds(state, 0);
	}

	public static int arrows(EntityRenderState state) {
		return ((Holder) state).frostfleeelib$arrows();
	}

	public static int arrowSeed(EntityRenderState state) {
		return ((Holder) state).frostfleeelib$arrowSeed();
	}

	public static boolean arrowsOnDead(EntityRenderState state) {
		return ((Holder) state).frostfleeelib$arrowsOnDead();
	}

	static void setArrows(EntityRenderState state, int count, int seed, boolean dead) {
		((Holder) state).frostfleeelib$setArrows(count, seed, dead);
	}

	/** The light to draw the state with: the body's own when it set one, else the light the game passes. */
	public static int light(EntityRenderState state, int light) {
		int own = ((Holder) state).frostfleeelib$light();
		return own >= 0 ? own : light;
	}

	static void setLight(EntityRenderState state, int light) {
		((Holder) state).frostfleeelib$setLight(light);
	}
}
