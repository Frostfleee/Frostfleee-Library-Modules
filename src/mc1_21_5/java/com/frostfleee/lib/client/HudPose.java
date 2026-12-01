package com.frostfleee.lib.client;

import java.lang.reflect.Method;
import net.minecraft.client.gui.GuiGraphics;

/**
 * GuiGraphics.pose() on 1.21.5 to 1.21.8, which share one jar: it returns a PoseStack on 1.21.5 and a 2D matrix stack
 * from 1.21.6, so a call compiled against one is missing on the other. The method is found once, when the game runs,
 * by taking no arguments and returning one of the two.
 */
public final class HudPose {
	private static Method pose, drawString;
	private static boolean looked, lookedText;

	private HudPose() {
	}

	/** The HUD's pose stack: a PoseStack or an org.joml.Matrix3x2fStack, or null if neither is found. */
	public static Object of(GuiGraphics graphics) {
		try {
			if (!looked) {
				looked = true;
				for (Method method : GuiGraphics.class.getMethods()) {
					Class<?> type = method.getReturnType();
					if (method.getParameterCount() == 0 && (type == com.mojang.blaze3d.vertex.PoseStack.class || type == org.joml.Matrix3x2fStack.class)) {
						pose = method;
						break;
					}
				}
				if (pose == null) {
					RagdollClient.LOGGER.warn("The HUD's pose stack was not found: the outline of a body looked at is not drawn");
				}
			}
			return pose == null ? null : pose.invoke(graphics);
		} catch (ReflectiveOperationException e) {
			return null;
		}
	}

	/**
	 * GuiGraphics.drawString(Font, Component, x, y, colour, shadow): it returns the text's end on 1.21.5 and nothing from
	 * 1.21.6, so a call compiled against 1.21.6 is missing on 1.21.5 (the game crashed there as soon as a body was looked
	 * at). It is found once, when the game runs, by its arguments, whatever it returns.
	 */
	public static void text(GuiGraphics graphics, net.minecraft.client.gui.Font font, net.minecraft.network.chat.Component text, int x, int y, int argb) {
		try {
			if (!lookedText) {
				lookedText = true;
				for (Method method : GuiGraphics.class.getMethods()) {
					Class<?>[] p = method.getParameterTypes();
					if (p.length == 6 && p[0] == net.minecraft.client.gui.Font.class && p[1] == net.minecraft.network.chat.Component.class && p[2] == int.class
							&& p[3] == int.class && p[4] == int.class && p[5] == boolean.class) {
						drawString = method;
						break;
					}
				}
				if (drawString == null) {
					RagdollClient.LOGGER.warn("GuiGraphics.drawString was not found: the hints under the crosshair are not drawn");
				}
			}
			if (drawString != null) {
				drawString.invoke(graphics, font, text, x, y, argb, true);
			}
		} catch (ReflectiveOperationException e) {
			// not drawn
		}
	}
}
