package com.frostfleee.lib.client;

import com.frostfleee.lib.mixin.ModelPartAccessor;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * An outline drawn flat on the screen around one body, seen only by this player, like a highlight: the exact edge of
 * everything drawn for it. Of a body that came apart only the piece aimed at or held is outlined. As each of the body's models is drawn (the mob itself, its armor, its other layers), every
 * box of every visible part is projected onto the screen; their shapes are joined into the body's silhouette, and its
 * edge (holes included, such as the gap between two legs) is the outline. Nothing inside is filled. A mod picks the body
 * and the color with {@link #set} and draws the lines from {@link #lines} on its HUD, after the world is drawn.
 */
public final class BodyOutline {
	private static int entityId = -1;
	/** The part outlined, or -1 for the whole body: with one, only the parts still joined to it are (see {@link #set}). */
	private static int part = -1;
	private static boolean serverPart;
	/** For the self-test: the pieces (see Island.groups) whose boxes were put on the screen since it was last cleared. */
	static final java.util.Set<Integer> outlinedPieces = new java.util.HashSet<>();
	private static int color;
	/** The screen shapes of the outlined body's boxes, as drawn this frame: x0, y0, x1, y1... from -1 to 1. */
	private static final List<double[]> shapes = new ArrayList<>();
	/** More boxes than any body draws in a few frames. */
	private static final int MAX_SHAPES = 4096;

	private BodyOutline() {
	}

	/** Outlines the body of this entity in this color (0xAARRGGBB), or nothing when the id is -1. */
	public static void set(int outlinedEntityId, int argb) {
		set(outlinedEntityId, -1, false, argb);
	}

	/**
	 * Outlines the body of this entity, seen by one of its parts: for a body that came apart (Dismemberment; a skeleton, a
	 * blaze, a breeze), only the piece with that part. A whole body is outlined whole.
	 *
	 * @param server whether the part is given by the server's index, for a body the server runs
	 */
	static void set(int outlinedEntityId, int outlinedPart, boolean server, int argb) {
		entityId = outlinedEntityId;
		part = outlinedPart;
		serverPart = server;
		color = argb;
	}

	public static int color() {
		return color;
	}

	/**
	 * Called as each model is about to be drawn, posed: if it belongs to the outlined body, every box of it is put on
	 * the screen for this frame's outline.
	 *
	 * @param pose the model's space relative to the camera's position (not turned with it)
	 */
	public static void capture(Model model, Object state, Matrix4f pose) {
		if (entityId < 0 || !(state instanceof net.minecraft.client.renderer.entity.state.EntityRenderState renderState)) {
			return;
		}
		PhysicsRagdoll ragdoll = RagdollRenderData.physics(renderState);
		if (ragdoll == null || !ragdoll.built() || ragdoll.entity.getId() != entityId) {
			return;
		}
		Vec3 camera = Compat.cameraPosition();
		List<Texels> texels = new ArrayList<>();
		for (Object texture : ragdoll.texturesOf(model)) {
			Texels t = Texels.of(texture);
			if (t == null) {
				// A texture that cannot be read (a downloaded skin): every box of the model counts.
				texels = null;
				break;
			}
			texels.add(t);
		}
		if (DEBUG && LOGGED.add(model)) {
			RagdollClient.LOGGER.info("OUTLINE model {} drawn with {} (readable {})", model.getClass().getSimpleName(), ragdoll.texturesOf(model), texels != null);
			debugWalk(Compat.root(model), "", texels == null || texels.isEmpty() ? null : texels);
		}
		ModelPart root = Compat.root(model);
		int[] pieces = ragdoll.island.groups();
		int body = part < 0 || !ragdoll.island.apart() ? -1 : serverPart ? ragdoll.bodyOfServer(part) : part;
		Pieces only = new Pieces(ragdoll.drivenParts(root), pieces, body < 0 || body >= pieces.length ? -1 : pieces[body]);
		// What no part of the body moves (an elytra) goes with the torso.
		walk(root, new Matrix4f(pose), camera, texels == null || texels.isEmpty() ? null : texels, only, pieces[ragdoll.torso]);
	}

	/** -Dfrostfleeelib.outlinedebug=true logs, once per model, every part and box the outline looks at and what it decides. */
	private static final boolean DEBUG = Boolean.getBoolean("frostfleeelib.outlinedebug");
	private static final java.util.Set<Model> LOGGED = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

	private static void debugWalk(ModelPart part, String path, List<Texels> texels) {
		var cubes = SkinBands.cubes(part);
		StringBuilder line = new StringBuilder();
		for (ModelPart.Cube cube : cubes) {
			line.append(String.format(java.util.Locale.ROOT, " [%.1f %.1f %.1f - %.1f %.1f %.1f shown %s]", cube.minX, cube.minY, cube.minZ, cube.maxX, cube.maxY, cube.maxZ,
					texels == null ? "all" : String.valueOf(shown(texels, cube))));
		}
		RagdollClient.LOGGER.info("OUTLINE   {} visible {} skipDraw {}{}", path.isEmpty() ? "(root)" : path, part.visible, part.skipDraw, line);
		for (var child : ((ModelPartAccessor) (Object) part).frostfleeelib$children().entrySet()) {
			debugWalk(child.getValue(), path + "/" + child.getKey(), texels);
		}
	}

	private static final java.util.Map<ModelPart.Cube, float[]> DRAWN = new java.util.WeakHashMap<>();

	/** The corners a box is really drawn at (its faces' vertices), in model pixels: min x, y, z, then max x, y, z. */
	static float[] drawnBox(ModelPart.Cube cube) {
		return DRAWN.computeIfAbsent(cube, c -> {
			float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
			for (var face : Compat.polygons(c)) {
				for (var v : Compat.vertices(face)) {
					b[0] = Math.min(b[0], Compat.vx(v));
					b[1] = Math.min(b[1], Compat.vy(v));
					b[2] = Math.min(b[2], Compat.vz(v));
					b[3] = Math.max(b[3], Compat.vx(v));
					b[4] = Math.max(b[4], Compat.vy(v));
					b[5] = Math.max(b[5], Compat.vz(v));
				}
			}
			return b[0] <= b[3] ? b : new float[] {c.minX, c.minY, c.minZ, c.maxX, c.maxY, c.maxZ};
		});
	}

	/** Whether any of the textures the model is drawn with shows this box. */
	private static boolean shown(List<Texels> texels, ModelPart.Cube cube) {
		for (Texels t : texels) {
			if (t.shows(cube)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Which piece of the body each part of a model belongs to.
	 *
	 * @param driven the body part that moves each driven model part
	 * @param pieces the piece of each body part
	 * @param wanted the piece to outline, or -1 for all of them
	 */
	private record Pieces(java.util.Map<ModelPart, Integer> driven, int[] pieces, int wanted) {
	}

	private static void walk(ModelPart part, Matrix4f parent, Vec3 camera, List<Texels> texels, Pieces only, int above) {
		if (!part.visible) {
			return;
		}
		Integer body = only.driven.get(part);
		int piece = body == null ? above : only.pieces[body];
		Matrix4f matrix = ModelMath.mul(new Matrix4f(parent), part);
		if (!part.skipDraw && (only.wanted < 0 || piece == only.wanted)) {
			// Its own boxes, not those that point into its band of the body's skin (SkinBands): the game's texture, looked at
			// there, is often see-through, and an arm or a leg had no outline.
			for (ModelPart.Cube cube : SkinBands.cubes(part)) {
				// A box the texture leaves see-through (a villager's hat brim when it wears no hat) is not there.
				if (texels != null && !shown(texels, cube)) {
					continue;
				}
				double[] shape = new double[16];
				int n = 0;
				boolean seen = true;
				// The box as it is drawn: a layer grown outward (a villager's robe, a hat, a sleeve) is bigger than its size.
				float[] box = drawnBox(cube);
				for (int c = 0; c < 8 && seen; c++) {
					Vector3f p = matrix.transformPosition(new Vector3f((c & 4) != 0 ? box[3] : box[0], (c & 2) != 0 ? box[4] : box[1],
							(c & 1) != 0 ? box[5] : box[2]).div(16.0F));
					Vec3 screen = Compat.projectToScreen(new Vec3(camera.x + p.x, camera.y + p.y, camera.z + p.z));
					if (screen == null) {
						seen = false;
					} else {
						shape[n++] = screen.x;
						shape[n++] = screen.y;
					}
				}
				// With the HUD hidden (F1) nothing takes the frame's shapes: they are not kept past a few frames' worth.
				if (seen && shapes.size() < MAX_SHAPES) {
					shapes.add(shape);
					outlinedPieces.add(piece);
				}
			}
		}
		for (ModelPart child : List.copyOf(((ModelPartAccessor) (Object) part).frostfleeelib$children().values())) {
			walk(child, matrix, camera, texels, only, piece);
		}
	}

	/**
	 * This frame's outline as straight pieces in screen coordinates of the given size (the HUD's own, so it follows the
	 * GUI scale): x0, y0, x1, y1 for each piece. It forgets the frame's shapes; empty when no body was outlined.
	 */
	public static List<float[]> lines(int width, int height) {
		List<float[]> out = new ArrayList<>();
		if (shapes.isEmpty()) {
			return out;
		}
		Area silhouette = new Area();
		for (double[] shape : shapes) {
			double[] xs = new double[8], ys = new double[8];
			for (int i = 0; i < 8; i++) {
				xs[i] = (shape[i * 2] + 1.0) * 0.5 * width;
				ys[i] = (1.0 - shape[i * 2 + 1]) * 0.5 * height;
			}
			silhouette.add(new Area(hull(xs, ys)));
		}
		shapes.clear();
		double[] c = new double[6];
		double startX = 0, startY = 0, lastX = 0, lastY = 0;
		for (PathIterator it = silhouette.getPathIterator(null); !it.isDone(); it.next()) {
			switch (it.currentSegment(c)) {
				case PathIterator.SEG_MOVETO -> {
					startX = lastX = c[0];
					startY = lastY = c[1];
				}
				case PathIterator.SEG_LINETO -> {
					out.add(new float[] {(float) lastX, (float) lastY, (float) c[0], (float) c[1]});
					lastX = c[0];
					lastY = c[1];
				}
				case PathIterator.SEG_CLOSE -> {
					out.add(new float[] {(float) lastX, (float) lastY, (float) startX, (float) startY});
					lastX = startX;
					lastY = startY;
				}
				default -> {
				}
			}
		}
		return out;
	}

	/** Which boxes of a model a texture shows: those with at least one pixel that is not see-through. */
	private static final class Texels {
		private static final java.util.Map<Object, Texels> CACHE = new java.util.HashMap<>();
		private final com.mojang.blaze3d.platform.NativeImage image;
		private final java.util.Map<ModelPart.Cube, Boolean> shown = new java.util.IdentityHashMap<>();

		private Texels(com.mojang.blaze3d.platform.NativeImage image) {
			this.image = image;
		}

		/** The texture's pixels, read once; null when they cannot be read (a downloaded skin): every box then counts. */
		static Texels of(Object texture) {
			if (texture == null) {
				return null;
			}
			return CACHE.computeIfAbsent(texture, t -> {
				try (java.io.InputStream in = Compat.openResource(t)) {
					return in == null ? null : new Texels(com.mojang.blaze3d.platform.NativeImage.read(in));
				} catch (java.io.IOException | RuntimeException e) {
					return null;
				}
			});
		}

		boolean shows(ModelPart.Cube cube) {
			return shown.computeIfAbsent(cube, c -> {
				int w = image.getWidth(), h = image.getHeight();
				for (var face : Compat.polygons(c)) {
					float u0 = 1, v0 = 1, u1 = 0, v1 = 0;
					for (var v : Compat.vertices(face)) {
						u0 = Math.min(u0, Compat.vu(v));
						v0 = Math.min(v0, Compat.vv(v));
						u1 = Math.max(u1, Compat.vu(v));
						v1 = Math.max(v1, Compat.vv(v));
					}
					int x0 = Math.max(0, (int) Math.floor(u0 * w)), x1 = Math.min(w, (int) Math.ceil(u1 * w));
					int y0 = Math.max(0, (int) Math.floor(v0 * h)), y1 = Math.min(h, (int) Math.ceil(v1 * h));
					for (int y = y0; y < y1; y++) {
						for (int x = x0; x < x1; x++) {
							if (Compat.texelAlpha(image, x, y) != 0) {
								return true;
							}
						}
					}
				}
				return false;
			});
		}
	}

	/** Forgets the frame's shapes without drawing them (nothing to outline this frame). */
	public static void clearFrame() {
		shapes.clear();
	}

	/** The convex hull of a box's eight corners on the screen (gift wrapping: eight points need nothing faster). */
	private static Path2D hull(double[] xs, double[] ys) {
		int start = 0;
		for (int i = 1; i < xs.length; i++) {
			if (xs[i] < xs[start] || xs[i] == xs[start] && ys[i] < ys[start]) {
				start = i;
			}
		}
		Path2D.Double path = new Path2D.Double();
		int p = start;
		int guard = 0;
		do {
			if (p == start) {
				path.moveTo(xs[p], ys[p]);
			} else {
				path.lineTo(xs[p], ys[p]);
			}
			int q = (p + 1) % xs.length;
			for (int r = 0; r < xs.length; r++) {
				double cross = (xs[q] - xs[p]) * (ys[r] - ys[p]) - (ys[q] - ys[p]) * (xs[r] - xs[p]);
				if (cross < 0 || cross == 0 && dist(xs, ys, p, r) > dist(xs, ys, p, q)) {
					q = r;
				}
			}
			p = q;
		} while (p != start && ++guard < 16);
		path.closePath();
		return path;
	}

	private static double dist(double[] xs, double[] ys, int a, int b) {
		return (xs[a] - xs[b]) * (xs[a] - xs[b]) + (ys[a] - ys[b]) * (ys[a] - ys[b]);
	}
}
