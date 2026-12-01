package com.frostfleee.lib.mixin;

import com.frostfleee.lib.world.Pistons;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Notes every block a piston starts to move on this client (see Pistons): when the game hitches, the whole move can
 * start and end between two ticks, and the moving block is gone before the physics looks for it.
 */
@Mixin(Level.class)
abstract class PistonStartMixin {
	@Inject(method = "setBlockEntity", at = @At("HEAD"))
	private void frostfleeelib$pistonStarts(BlockEntity entity, CallbackInfo ci) {
		if (entity instanceof PistonMovingBlockEntity moving && ((Level) (Object) this).isClientSide()) {
			Pistons.started((Level) (Object) this, moving);
		}
	}
}
