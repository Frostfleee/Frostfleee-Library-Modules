package com.frostfleee.lib.mixin;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The game's field of view for the frame, for placing the body outline on the screen (see Compat.projectToScreen). */
@Mixin(GameRenderer.class)
public interface GameRendererFovInvoker {
	@Invoker("getFov")
	double frostfleeelib$getFov(Camera camera, float partialTicks, boolean useFovSetting);
}
