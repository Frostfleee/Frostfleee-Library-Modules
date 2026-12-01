package com.frostfleee.lib.mixin;

import com.frostfleee.lib.client.SelfTest;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A test game never takes the mouse. Its window is hidden (test-window-guard.ps1), but the game can still think it has
 * the focus, and grabbing the mouse then put the cursor in the middle of the screen and held it inside the hidden
 * window while the owner was using the computer. The tests press their keys and buttons themselves.
 */
@Mixin(MouseHandler.class)
abstract class MouseGrabMixin {
	@Inject(method = "grabMouse", at = @At("HEAD"), cancellable = true)
	private void frostfleeelib$noGrabInTests(CallbackInfo ci) {
		if (SelfTest.testGame()) {
			ci.cancel();
		}
	}
}
