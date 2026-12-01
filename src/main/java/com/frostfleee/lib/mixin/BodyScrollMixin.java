package com.frostfleee.lib.mixin;

import com.frostfleee.lib.client.BodyHandling;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While a body is held, the scroll wheel moves it closer or further (see BodyHandling) instead of changing the hotbar
 * slot. The method has the same name and arguments (window, sideways, up) on every supported game version.
 */
@Mixin(MouseHandler.class)
abstract class BodyScrollMixin {
	@Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
	private void frostfleeelib$moveHeldBody(long window, double sideways, double up, CallbackInfo ci) {
		if (BodyHandling.onScroll(up)) {
			ci.cancel();
		}
	}
}
