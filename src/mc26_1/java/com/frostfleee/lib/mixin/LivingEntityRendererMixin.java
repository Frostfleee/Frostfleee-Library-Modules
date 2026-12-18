package com.frostfleee.lib.mixin;

import com.frostfleee.lib.client.JointApplier;
import com.frostfleee.lib.client.PhysicsPoseApplier;
import com.frostfleee.lib.client.RagdollRenderData;
import com.frostfleee.lib.client.RagdollTransforms;
import com.frostfleee.lib.core.RagdollPose;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
abstract class LivingEntityRendererMixin {
	@Inject(
			method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
			at = @At("HEAD"),
			cancellable = true)
	private void frostfleeelib$skipVanishedBody(LivingEntityRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
		RagdollPose pose = RagdollRenderData.pose(state);
		if (pose != null && pose.hidden) {
			ci.cancel();
			return;
		}
		// The armor and held-item layers submitted below ask which body they belong to.
		PhysicsPoseApplier.drawing = pose != null || RagdollRenderData.physics(state) != null ? state : null;
	}

	@Inject(
			method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
			at = @At("TAIL"))
	private void frostfleeelib$doneSubmitting(LivingEntityRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
		PhysicsPoseApplier.drawing = null;
	}

	@Inject(
			method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
			at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V", ordinal = 0, shift = At.Shift.AFTER))
	private void frostfleeelib$applyPose(LivingEntityRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
		RagdollPose pose = RagdollRenderData.pose(state);
		if (pose != null) {
			RagdollTransforms.apply(pose, poseStack);
		}
		PhysicsPoseApplier.begin((LivingEntityRenderer<?, ?, ?>) (Object) this, state, camera.pos);
	}

	@Inject(
			method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/model/EntityModel;setupAnim(Ljava/lang/Object;)V", shift = At.Shift.AFTER))
	private void frostfleeelib$poseLayerJoints(LivingEntityRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
		// Layers that hang things on the model (held items, heads) read its parts right after this.
		var model = ((LivingEntityRenderer<?, ?, ?>) (Object) this).getModel();
		if (!PhysicsPoseApplier.apply(model, state, poseStack.last().pose())) {
			JointApplier.apply(model, state);
		}
	}

	// A body burnt by lava is drawn with its own copy of the mob's texture, with the burnt pixels on it.
	@ModifyExpressionValue(
			method = "getRenderType",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;getTextureLocation(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;)Lnet/minecraft/resources/Identifier;"))
	private net.minecraft.resources.Identifier frostfleeelib$scorched(net.minecraft.resources.Identifier texture, @Local(argsOnly = true) LivingEntityRenderState state) {
		return RagdollRenderData.texture(state, texture);
	}

	// The render type the mob is submitted with: when it is the body's own skin copy, its repeated parts are drawn from
	// their own bands of it (see SkinBands).
	@com.llamalad7.mixinextras.injector.ModifyReturnValue(method = "getRenderType", at = @At("RETURN"))
	private net.minecraft.client.renderer.rendertype.RenderType frostfleeelib$skinType(net.minecraft.client.renderer.rendertype.RenderType renderType, @Local(argsOnly = true) LivingEntityRenderState state) {
		return RagdollRenderData.skinType(state, renderType);
	}

	// A body that has been in lava is drawn burnt: its own colours are multiplied down to almost black.
	@ModifyExpressionValue(
			method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;getModelTint(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;)I"))
	private int frostfleeelib$charred(int tint, @Local(argsOnly = true) LivingEntityRenderState state) {
		return RagdollRenderData.charred(state) ? 0xFF1A1716 : tint;
	}

	@ModifyExpressionValue(
			method = "setupRotations",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;getFlipDegrees()F", ordinal = 0))
	private float frostfleeelib$replaceVanillaFlip(float flipDegrees, @Local(argsOnly = true) LivingEntityRenderState state) {
		return RagdollRenderData.pose(state) != null ? 0.0F : flipDegrees;
	}

	// The arrows stuck in the mob, placed on the model as it is posed for this frame.
	@Inject(
			method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
			at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;popPose()V", ordinal = 0))
	private void frostfleeelib$stuckArrows(LivingEntityRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
		com.frostfleee.lib.client.Compat.stuckArrows(((LivingEntityRenderer<?, ?, ?>) (Object) this).getModel(), state, poseStack, collector);
	}
}
