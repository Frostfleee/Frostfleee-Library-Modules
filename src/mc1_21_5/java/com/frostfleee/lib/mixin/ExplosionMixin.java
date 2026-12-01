package com.frostfleee.lib.mixin;

import com.frostfleee.lib.server.ServerRagdolls;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerExplosion.class)
abstract class ExplosionMixin {
	@Shadow
	@Final
	private ServerLevel level;

	// Bodies the server runs (Ragdoll Stuff) that lie near an explosion or a wind charge's burst are thrown by it. This
	// copy is for 1.21.2 to 1.21.8, where explode() returns nothing.
	@Inject(method = "explode", at = @At("HEAD"))
	private void frostfleeelib$throwBodies(CallbackInfo ci) {
		ServerExplosion self = (ServerExplosion) (Object) this;
		ServerRagdolls.blast(level, self.center(), self.radius(), ServerRagdolls.isWindCharge(self.getDirectSourceEntity()));
	}
}
