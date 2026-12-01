package com.frostfleee.lib.mixin;

import com.frostfleee.lib.client.BodyHandling;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Looking at a body, the mouse buttons handle it: the left one holds it, the right one pushes it, instead of hitting,
 * breaking or using whatever is behind it.
 */
@Mixin(Minecraft.class)
abstract class BodyInputMixin {
	@Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
	private void frostfleeelib$hold(CallbackInfoReturnable<Boolean> cir) {
		if (BodyHandling.onAttack()) {
			cir.setReturnValue(false);
		}
	}

	@Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
	private void frostfleeelib$noMining(boolean attacking, CallbackInfo ci) {
		if (BodyHandling.blocksMining()) {
			ci.cancel();
		}
	}

	@Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
	private void frostfleeelib$push(CallbackInfo ci) {
		if (BodyHandling.onUse()) {
			ci.cancel();
		}
	}
}
