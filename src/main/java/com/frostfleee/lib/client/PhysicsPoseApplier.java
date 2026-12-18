package com.frostfleee.lib.client;

import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.joml.Matrix4f;

/**
 * The render side of physics ragdolls. Called wherever a model has just been posed for drawing (the mob's own model
 * and every armor or other layer model): the first time, with the mob's own model, the ragdoll is built from that
 * pose; from then on the model's parts are moved onto the simulated bodies.
 */
public final class PhysicsPoseApplier {
	/**
	 * The render state of the ragdoll mob being drawn (or, from 1.21.9, submitted) right now; null otherwise. Armor
	 * and held-item layers ask it which body they belong to. Drawing runs on one thread.
	 */
	public static Object drawing;

	/**
	 * Called just before a block inside the mob being drawn (a sulfur cube's) is drawn: it moves with the body instead
	 * of staying where the mob stood.
	 */
	public static void carryBlock(com.mojang.blaze3d.vertex.PoseStack poseStack) {
		PhysicsRagdoll ragdoll = drawingPhysics();
		if (ragdoll != null && !ragdoll.failed && ragdoll.built()) {
			ragdoll.carryPose(poseStack);
		}
	}

	private static PhysicsRagdoll drawingPhysics() {
		return drawing instanceof EntityRenderState state ? RagdollRenderData.physics(state) : null;
	}

	/**
	 * The texture to draw an armor (or other layer) piece with while a physics body is drawn: its burnt copy once lava
	 * has reached it. Anything else keeps its texture.
	 */
	public static <T> T layerTexture(T texture, Model model, net.minecraft.world.item.ItemStack stack) {
		PhysicsRagdoll ragdoll = drawingPhysics();
		return ragdoll == null || ragdoll.failed ? texture : ragdoll.layerTexture(texture, model, stack);
	}

	/** The light to draw a held item with: none (burnt black) when the hand holding it went into lava, else its own. */
	public static int heldItemLight(net.minecraft.world.entity.HumanoidArm arm, int light) {
		PhysicsRagdoll ragdoll = drawingPhysics();
		return ragdoll != null && !ragdoll.failed && ragdoll.built() && ragdoll.heldItemBurnt(arm) ? 0 : light;
	}

	/** How many times a model was posed onto a physics body; the self-test reports it to show bodies are drawn. */
	public static long writes;

	private PhysicsPoseApplier() {
	}

	/** Notes, before anything of this mob is drawn this frame, which model is its own and where the camera is. */
	public static void begin(LivingEntityRenderer renderer, EntityRenderState state, net.minecraft.world.phys.Vec3 camera) {
		PhysicsRagdoll ragdoll = RagdollRenderData.physics(state);
		if (ragdoll == null) {
			return;
		}
		ragdoll.mainModel = renderer.getModel();
		ragdoll.camX = camera.x;
		ragdoll.camY = camera.y;
		ragdoll.camZ = camera.z;
	}

	/**
	 * Poses a model that is not being drawn this moment (layers read its parts right after).
	 *
	 * @param pose the matrix the model is drawn with
	 * @return true when the state belongs to a physics ragdoll, so the classic joint animation must not run
	 */
	public static boolean apply(Model model, Object state, Matrix4f pose) {
		return apply(model, state, pose, null, false);
	}

	/**
	 * Poses a model about to be drawn into this buffer, for versions that draw a mob straight away. The first draw of
	 * the mob's own model after its texture was chosen is its skin; that buffer is noted, so the same draw reached twice
	 * (a model whose draw calls its parent's) is the skin both times, and a layer drawn on it later is not.
	 */
	public static boolean drawNow(Model model, Object state, Matrix4f pose, Object buffer) {
		return apply(model, state, pose, buffer, true);
	}

	/**
	 * Poses a model about to be drawn with this render type, for versions that draw what was submitted later, in
	 * batches: the skin is the draw with the render type the mob's own was submitted with (see RagdollRenderData#skinType).
	 */
	public static boolean drawBatched(Model model, Object state, Matrix4f pose, Object renderType) {
		return apply(model, state, pose, renderType, false);
	}

	private static boolean apply(Model model, Object state, Matrix4f pose, Object drawnWith, boolean firstIsSkin) {
		// A model that has knees and elbows for ragdolls is drawn with whole limbs for everything else, and with the
		// texture layout it has (see SkinBands).
		LimbSplitter.rest(Compat.root(model));
		PhysicsRagdoll.showHidden(Compat.root(model));
		SkinBands.rest(Compat.root(model));
		if (!(state instanceof EntityRenderState renderState)) {
			return false;
		}
		PhysicsRagdoll ragdoll = RagdollRenderData.physics(renderState);
		if (ragdoll == null || ragdoll.failed) {
			return false;
		}
		try {
			boolean shadow = ShaderPass.shadow();
			if (!ragdoll.built()) {
				// Until the mob's own model comes by, everything keeps the pose the game gave it: that is the pose
				// the ragdoll will start from. Never from a shader's shadow pass, whose matrices look from the sun:
				// built from those, the body started metres away and was flung (GitHub issue 5).
				if (model == ragdoll.mainModel && !shadow) {
					RagdollBuilder.build(ragdoll, model, state, pose);
					PhysicsHost.INSTANCE.add(ragdoll);
				}
				return true;
			}
			if (ragdoll.write(model, pose, shadow) && !shadow) {
				writes++;
			}
			ragdoll.drawSkin(model, drawnWith, firstIsSkin);
			return true;
		} catch (RuntimeException e) {
			ragdoll.failed = true;
			RagdollClient.LOGGER.error("Physics ragdoll failed for {}; it falls back to the classic death", EntityFilter.idOf(ragdoll.entity.getType()), e);
			return false;
		}
	}
}
