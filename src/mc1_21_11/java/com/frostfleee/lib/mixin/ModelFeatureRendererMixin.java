package com.frostfleee.lib.mixin;

import com.frostfleee.lib.client.JointApplier;
import com.frostfleee.lib.client.PhysicsPoseApplier;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModelFeatureRenderer.class)
abstract class ModelFeatureRendererMixin {
	@Inject(
			method = "renderModel",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/model/Model;setupAnim(Ljava/lang/Object;)V", shift = At.Shift.AFTER))
	// The submit is taken as a local: the method has more parameters in some versions than in others.
	private void frostfleeelib$poseJoints(CallbackInfo ci, @Local(argsOnly = true) SubmitNodeStorage.ModelSubmit<?> submit,
			@Local(argsOnly = true) net.minecraft.client.renderer.rendertype.RenderType renderType) {
		if (!PhysicsPoseApplier.drawBatched(submit.model(), submit.state(), submit.pose().pose(), renderType)) {
			JointApplier.apply(submit.model(), submit.state());
		}
		com.frostfleee.lib.client.BodyOutline.capture(submit.model(), submit.state(), submit.pose().pose());
	}
}
