package com.frostfleee.lib.mixin;

import com.frostfleee.lib.server.ServerRagdolls;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Explosion.class)
abstract class ExplosionMixin {
	@Shadow
	@Final
	private Level level;

	// Bodies the server runs (Ragdoll Stuff) that lie near an explosion or a wind charge's burst are thrown by it. This
	// copy is for 1.21 and 1.21.1, where one Explosion class does it all and explode() is only called on the server.
	@Inject(method = "explode", at = @At("HEAD"))
	private void frostfleeelib$throwBodies(CallbackInfo ci) {
		if (level instanceof ServerLevel server) {
			Explosion self = (Explosion) (Object) this;
			ServerRagdolls.blast(server, self.center(), self.radius(), ServerRagdolls.isWindCharge(self.getDirectSourceEntity()));
		}
	}
}
