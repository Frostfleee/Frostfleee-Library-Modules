package com.frostfleee.lib.mixin;

import com.frostfleee.lib.client.BodyHud;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws the HUD for holding bodies (the outline of the body looked at, the text under the crosshair) just before the crosshair (at the start of the crosshair's method: it returns early in third person, and the held body's outline is drawn there too). This copy is for 26.2 and later, whose HUD has a class of its own. */
@Mixin(Hud.class)
abstract class BodyHudMixin {
	@Inject(method = "extractCrosshair", at = @At("HEAD"))
	private void frostfleeelib$bodyHud(GuiGraphicsExtractor graphics, DeltaTracker delta, CallbackInfo ci) {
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
				var pose = graphics.pose();
				pose.pushMatrix();
				pose.translate(x0, y0);
				pose.rotate((float) Math.atan2(y1 - y0, x1 - x0));
				pose.scale((float) Math.hypot(x1 - x0, y1 - y0), width);
				pose.translate(0.0F, -0.5F);
				graphics.fill(0, 0, 1, 1, argb);
				pose.popMatrix();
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
				graphics.text(font, text, x, y, argb, true);
			}
		});
	}
}
