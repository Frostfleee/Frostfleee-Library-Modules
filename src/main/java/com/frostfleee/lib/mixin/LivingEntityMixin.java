package com.frostfleee.lib.mixin;

import com.frostfleee.lib.client.RagdollTracker;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {
	// The death poof is skipped only for bodies this mod is animating; every other use of the poof is untouched.
	@Inject(method = "makePoofParticles", at = @At("HEAD"), cancellable = true)
	private void frostfleeelib$skipDeathPoof(CallbackInfo ci) {
		if (RagdollTracker.INSTANCE.suppressPoof((LivingEntity) (Object) this)) {
			ci.cancel();
		}
	}

	// A player's burning noted as the client hears of it, not only once a tick: a client behind its server can hear of the
	// fire, the death and the fire put out all in one tick (see RagdollTracker.diedBurning).
	@Inject(method = "onSyncedDataUpdated(Lnet/minecraft/network/syncher/EntityDataAccessor;)V", at = @At("TAIL"))
	private void frostfleeelib$noteBurning(EntityDataAccessor<?> key, CallbackInfo ci) {
		LivingEntity self = (LivingEntity) (Object) this;
		if (self instanceof Player && self.level() != null && self.level().isClientSide()) {
			RagdollTracker.INSTANCE.noteBurning(self);
		}
	}
}
