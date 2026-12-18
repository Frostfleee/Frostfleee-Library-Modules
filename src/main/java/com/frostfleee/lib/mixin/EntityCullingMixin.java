package com.frostfleee.lib.mixin;

import com.frostfleee.lib.client.RagdollTracker;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EntityRenderer.class)
abstract class EntityCullingMixin {
	// The game hides an entity farther than its render distance from the camera, measured from the entity, which stays
	// where the mob died; a body thrown or carried far from there vanished. It is measured from the body instead, with
	// the game's own distance rule for that mob.
	@ModifyExpressionValue(
			method = "shouldRender",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;shouldRender(DDD)Z"))
	private boolean frostfleeelib$distanceFromBody(boolean near, @Local(argsOnly = true) Entity entity, @Local(argsOnly = true, ordinal = 0) double camX,
			@Local(argsOnly = true, ordinal = 1) double camY, @Local(argsOnly = true, ordinal = 2) double camZ) {
		if (near || !(entity instanceof LivingEntity living)) {
			return near;
		}
		net.minecraft.world.phys.Vec3 body = RagdollTracker.INSTANCE.drawnPosition(living);
		return body != null && entity.shouldRenderAtSqrDistance(body.distanceToSqr(camX, camY, camZ));
	}

	// A dead player whose corpse a stand-in draws (Ragdoll Stuff's corpse with their items) is not drawn at all: the
	// stand-in is their body, and they would otherwise lie there twice.
	@org.spongepowered.asm.mixin.injection.Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
	private void frostfleeelib$hideStoodIn(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir,
			@Local(argsOnly = true) Entity entity, @Local(argsOnly = true, ordinal = 0) double camX, @Local(argsOnly = true, ordinal = 1) double camY,
			@Local(argsOnly = true, ordinal = 2) double camZ) {
		// Once a frame per mob, before anything is drawn: a body in view that was not drawn last frame flickered.
		if (entity instanceof LivingEntity living) {
			RagdollTracker.INSTANCE.frameCheck(living, camX, camY, camZ);
		}
		if (com.frostfleee.lib.client.RemoteRagdolls.drawnElsewhere(entity)) {
			cir.setReturnValue(false);
		}
	}

	// A pushed, falling or thrown body can be drawn well away from the hitbox; it is culled by where it is drawn.
	// The method is matched by name only: 26.3 added a partial-ticks parameter to it.
	@ModifyExpressionValue(
			method = "shouldRender",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/culling/Frustum;isVisible(Lnet/minecraft/world/phys/AABB;)Z", ordinal = 0))
	private boolean frostfleeelib$cullByRagdoll(boolean visible, @Local(argsOnly = true) Entity entity, @Local(argsOnly = true) Frustum culler) {
		if (visible || !(entity instanceof LivingEntity living)) {
			return visible;
		}
		// A body the server runs is built from the mob's model the first time it is drawn; one that died out of view is
		// drawn (off screen) once, so it is there when the player turns to it.
		if (com.frostfleee.lib.client.RemoteRagdolls.of(living.getId()) != null && !RagdollTracker.INSTANCE.drawsBody(living)) {
			return true;
		}
		AABB bounds = RagdollTracker.INSTANCE.renderBounds(living);
		return bounds != null && culler.isVisible(bounds);
	}
}
