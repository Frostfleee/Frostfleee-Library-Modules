package com.frostfleee.lib.mixin;

import com.frostfleee.lib.core.GameFixes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A crash in the game itself (26.1 to 26.4 at least): an environment attribute's value is kept for one tick, and the
 * game checks that kept value for null, then reads it a second time to return it. The server clears it every tick,
 * while new land is made on other threads; land that spawns its first mobs asks for the moon's brightness, and when
 * the clearing falls between the check and the read, it gets null and the game crashes ("moonPhase" is null, in
 * ServerLevel.getMoonBrightness). It crashed the library's self-test on Fabric 26.1.2 on 2026-12-11. Here the kept
 * value is read once.
 *
 * <p>The class is named as text and the mixin is {@link Pseudo}: versions without it skip this.
 */
@Pseudo
@Mixin(targets = "net.minecraft.world.attribute.EnvironmentAttributeSystem$ValueSampler")
abstract class EnvironmentAttributeSafeReadMixin {
	@Shadow
	private Object cachedTickValue;

	@Shadow
	abstract Object computeValueNotPositional();

	@Inject(method = "getDimensionValue()Ljava/lang/Object;", at = @At("HEAD"), cancellable = true)
	private void frostfleeelib$readOnce(CallbackInfoReturnable<Object> cir) {
		Object value = cachedTickValue;
		if (value == null) {
			value = computeValueNotPositional();
			cachedTickValue = value;
		}
		GameFixes.safeAttributeReads++;
		cir.setReturnValue(value);
	}
}
