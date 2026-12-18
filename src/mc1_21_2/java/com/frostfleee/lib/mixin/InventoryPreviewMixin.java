package com.frostfleee.lib.mixin;

import com.frostfleee.lib.client.RagdollTracker;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The player (or a mob) a screen draws as a preview, such as the inventory's, is drawn as it stands, never as its body:
 * a limp player's preview vanished until they stood up. By name, so one mixin covers every game version (the method
 * was renamed in 26.1).
 */
@Mixin(InventoryScreen.class)
abstract class InventoryPreviewMixin {
	@Inject(method = {"extractEntityInInventoryFollowsMouse", "renderEntityInInventoryFollowsMouse"}, at = @At("HEAD"), require = 1)
	private static void frostfleeelib$previewStart(CallbackInfo ci) {
		RagdollTracker.drawingInGui = true;
	}

	@Inject(method = {"extractEntityInInventoryFollowsMouse", "renderEntityInInventoryFollowsMouse"}, at = @At("RETURN"), require = 1)
	private static void frostfleeelib$previewEnd(CallbackInfo ci) {
		RagdollTracker.drawingInGui = false;
	}
}
