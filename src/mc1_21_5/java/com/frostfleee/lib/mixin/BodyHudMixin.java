package com.frostfleee.lib.mixin;

import com.frostfleee.lib.client.BodyHud;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws the HUD for holding bodies (the outline of the body looked at, the text under the crosshair) just before the
 * crosshair (at the start of the crosshair's method: it returns early in third person, and the held body's outline is drawn there too). This copy is for 1.21.5 to 1.21.8, one jar: 1.21.5 turns the HUD with a PoseStack and 1.21.6 with a 2D
 * matrix stack, so the stack {@code GuiGraphics.pose()} returns, and {@code drawString}, which returns int on 1.21.5 and nothing from
 * 1.21.6, are found when the game runs (see HudPose).
 */
@Mixin(Gui.class)
abstract class BodyHudMixin {
	@Inject(method = "renderCrosshair", at = @At("HEAD"))
	private void frostfleeelib$bodyHud(GuiGraphics graphics, DeltaTracker delta, CallbackInfo ci) {
		var font = Minecraft.getInstance().font;
		BodyHud.draw(new BodyHud.Canvas() {
			@Override
			public int width() {
				return graphics.guiWidth();
			}

			@Override
			public int height() {
				return graphics.guiHeight();
			}

			@Override
			public void line(float x0, float y0, float x1, float y1, float width, int argb) {
				// A thin rectangle, turned and stretched from one end to the other.
				Object stack = com.frostfleee.lib.client.HudPose.of(graphics);
				float angle = (float) Math.atan2(y1 - y0, x1 - x0), length = (float) Math.hypot(x1 - x0, y1 - y0);
				if (stack instanceof com.mojang.blaze3d.vertex.PoseStack pose) {
					pose.pushPose();
					pose.translate(x0, y0, 0.0F);
					// The matrix itself is turned: PoseStack.mulPose takes another type of rotation on some of these versions.
					pose.last().pose().rotateZ(angle);
					pose.scale(length, width, 1.0F);
					pose.translate(0.0F, -0.5F, 0.0F);
					graphics.fill(0, 0, 1, 1, argb);
					pose.popPose();
				} else if (stack instanceof org.joml.Matrix3x2fStack pose) {
					pose.pushMatrix();
					pose.translate(x0, y0);
					pose.rotate(angle);
					pose.scale(length, width);
					pose.translate(0.0F, -0.5F);
					graphics.fill(0, 0, 1, 1, argb);
					pose.popMatrix();
				}
			}

			@Override
			public void fill(int x0, int y0, int x1, int y1, int argb) {
				graphics.fill(x0, y0, x1, y1, argb);
			}

			@Override
			public int textWidth(Component text) {
				return font.width(text);
			}

			@Override
			public int lineHeight() {
				return font.lineHeight;
			}

			@Override
			public void text(Component text, int x, int y, int argb) {
				// found when the game runs: it returns int on 1.21.5 and void from 1.21.6 (see HudPose)
				com.frostfleee.lib.client.HudPose.text(graphics, font, text, x, y, argb);
			}
		});
	}
}
