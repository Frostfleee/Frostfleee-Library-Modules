package com.frostfleee.lib.mixin;

import com.frostfleee.lib.client.PhysicsPoseApplier;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.layers.WolfCollarLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** A wolf's collar burns where lava touched it (see Scorch). */
@Mixin(WolfCollarLayer.class)
abstract class WolfCollarBurnMixin {
	@ModifyArg(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/WolfRenderState;FF)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderType;entityCutoutNoCull(Lnet/minecraft/resources/ResourceLocation;)Lnet/minecraft/client/renderer/RenderType;"))
	@SuppressWarnings("rawtypes")
	private net.minecraft.resources.ResourceLocation frostfleeelib$burnt(net.minecraft.resources.ResourceLocation texture) {
		return PhysicsPoseApplier.layerTexture(texture, ((RenderLayer) (Object) this).getParentModel(), null);
	}
}
