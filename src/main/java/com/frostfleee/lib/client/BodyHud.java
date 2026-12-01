package com.frostfleee.lib.client;

import net.minecraft.network.chat.Component;

/**
 * What is drawn on the HUD for holding bodies (see BodyHandling), with the crosshair: the outline of the body looked at
 * or held, like a highlight (one smooth solid line, three quarters of a HUD pixel wide, along the exact edge of everything
 * drawn for the body, nothing inside; white, or red when someone else holds the body), and the guide (Body Interactions
 * Guide): each control as a small key cap and what it does, in a column right of the crosshair, the one in use lit. A
 * body someone else holds says so in red under the crosshair. It is drawn in the HUD's own pixels, so it follows the GUI
 * scale, and in every camera view. Each game version's crosshair hook hands it a way to draw.
 */
public final class BodyHud {
	/** The HUD's drawing calls, as each game version has them. */
	public interface Canvas {
		int width();

		int height();

		/** A straight line from (x0, y0) to (x1, y1), this many HUD pixels wide, drawn smooth (not in whole pixels). */
		void line(float x0, float y0, float x1, float y1, float width, int argb);

		/** A filled rectangle from (x0, y0) to (x1, y1), in whole HUD pixels. */
		void fill(int x0, int y0, int x1, int y1, int argb);

		int textWidth(Component text);

		int lineHeight();

		/** Text with its shadow, its top left corner at (x, y). */
		void text(Component text, int x, int y, int argb);
	}

	/** How wide the outline is, in HUD pixels. */
	private static final float LINE = 0.75F;

	private BodyHud() {
	}

	/** How many outlines have been drawn, and how many frames showed the guide (with how many controls last), for the self-test. */
	static int drawn, guides, lastGuideRows;

	/** The guide's look: key caps (fill, edge; brighter for the control in use) and the text of what each does. */
	private static final int CAP_FILL = 0x90000000, CAP_EDGE = 0x50FFFFFF, CAP_FILL_ACTIVE = 0x60FFFFFF, CAP_EDGE_ACTIVE = 0xD0FFFFFF;
	private static final int KEY_TEXT = 0xFFFFFFFF, ACTION_TEXT = 0xFFD8D8D8, ACTION_TEXT_ACTIVE = 0xFFFFFFFF;
	/** Space round a key cap's text, between a cap and its text, and between rows; how far right of the crosshair the column starts. */
	private static final int CAP_PAD = 3, GAP = 4, ROW_GAP = 2, FROM_CROSSHAIR = 12;

	public static void draw(Canvas canvas) {
		int width = canvas.width(), height = canvas.height();
		var pieces = BodyOutline.lines(width, height);
		int color = BodyOutline.color();
		for (float[] p : pieces) {
			canvas.line(p[0], p[1], p[2], p[3], LINE, color);
		}
		if (!pieces.isEmpty()) {
			drawn++;
		}
		Component taken = BodyHandling.takenLine();
		if (taken != null) {
			canvas.text(taken, (width - canvas.textWidth(taken)) / 2, height / 2 + 10, BodyHandling.TAKEN_COLOR);
		}
		guide(canvas, BodyHandling.hints());
	}

	/** The controls in a column right of the crosshair: every key cap as wide as the widest, so the texts line up. */
	private static void guide(Canvas canvas, java.util.List<BodyHandling.Hint> hints) {
		if (hints.isEmpty()) {
			return;
		}
		int line = canvas.lineHeight();
		int capWidth = 0;
		for (BodyHandling.Hint hint : hints) {
			capWidth = Math.max(capWidth, canvas.textWidth(hint.key()));
		}
		capWidth += CAP_PAD * 2;
		int capHeight = line + CAP_PAD;
		int rowHeight = capHeight + ROW_GAP;
		int x = canvas.width() / 2 + FROM_CROSSHAIR;
		int y = canvas.height() / 2 - (hints.size() * rowHeight - ROW_GAP) / 2;
		for (BodyHandling.Hint hint : hints) {
			boolean active = hint.active();
			int edge = active ? CAP_EDGE_ACTIVE : CAP_EDGE;
			canvas.fill(x, y, x + capWidth, y + capHeight, active ? CAP_FILL_ACTIVE : CAP_FILL);
			canvas.fill(x, y, x + capWidth, y + 1, edge);
			canvas.fill(x, y + capHeight - 1, x + capWidth, y + capHeight, edge);
			canvas.fill(x, y + 1, x + 1, y + capHeight - 1, edge);
			canvas.fill(x + capWidth - 1, y + 1, x + capWidth, y + capHeight - 1, edge);
			int textY = y + (capHeight - line) / 2 + 1;
			canvas.text(hint.key(), x + (capWidth - canvas.textWidth(hint.key())) / 2, textY, KEY_TEXT);
			canvas.text(hint.action(), x + capWidth + GAP, textY, active ? ACTION_TEXT_ACTIVE : ACTION_TEXT);
			y += rowHeight;
		}
		guides++;
		lastGuideRows = hints.size();
	}
}
