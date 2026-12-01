package com.frostfleee.lib.mixin;

import com.frostfleee.lib.client.SelfTest;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Drives the self-test and the rig dump, which do nothing unless the game was started with them switched on. */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	@Inject(method = "tick", at = @At("TAIL"))
	private void frostfleeelib$selfTest(CallbackInfo ci) {
		if (SelfTest.testGame()) {
			SelfTest.keepQuiet((Minecraft) (Object) this);
		}
		if (SelfTest.ENABLED) {
			SelfTest.clientTick((Minecraft) (Object) this);
		}
		if (com.frostfleee.lib.client.RigDump.ENABLED) {
			com.frostfleee.lib.client.RigDump.clientTick((Minecraft) (Object) this);
		}
	}
}
