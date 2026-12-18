package com.frostfleee.lib.client;

import com.frostfleee.lib.mixin.ModelPartAccessor;
import com.frostfleee.lib.physics.Body;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.InputStream;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.model.Model;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Burn marks, pixel by pixel. A body that goes into lava gets its own copy of the mob's texture, and every pixel of
 * its skin that was actually under the lava's surface is burnt black on it, for good. Around the black there are two
 * softer rings: first the original colours much darker, then only a little darker. A leg dipped in lava comes out
 * with a black foot and a scorched shin on an otherwise untouched body.
 *
 * <p>Each pixel of the texture is found on the model (every face of every cube knows which patch of the texture it
 * shows), placed in the world from where the body part is, and tested against the lava there. This only runs on
 * ticks when part of the body is in lava.
 *
 * <p>Armor and other layers (horse armor, a llama's carpet, a horse's markings, a villager's clothes) burn the same
 * way, each on a copy of its own texture, placed by the model it is drawn on: a layer model's parts sit at the same
 * pivots as the mob's, so they follow the same bodies.
 *
 * <p>A body whose model draws several parts from one patch of the texture (a cow's four legs) gets the mob's texture
 * stacked several times, one band each (see SkinBands), so blood and burns on one leg stay on that leg.
 */
final class Scorch {
	/** How dark each stage is: the burnt pixels themselves, then the two rings around them. */
	private static final float BURNT = 0.08F, RING_NEAR = 0.38F, RING_FAR = 0.72F;
	/** How many pixels wide each ring is. */
	private static final int RING = 2;
	private static int counter;

	/** The burnt copy's texture id; its type is the game version's own resource id class. */
	final Object id;
	private final NativeImage original;
	/** A texture whose pixels this changes (each game version's own kind; see Compat#newTexture). */
	private final Object texture;
	/** The texture's size; the copy is {@code rows} high, the texture once per band. */
	private final int width, height, rows;
	/** The bands of the mob's own skin, or null when it has none (and for every layer). */
	final SkinBands bands;
	private final boolean[] burnt;
	private final byte[] distance;
	private boolean closed;
	/** How much blood is on each pixel (see BloodPaint), or null while there is none. */
	private float[] blood;

	/** The layer model this texture is drawn on, or null for the mob's own model. */
	private final Model model;
	/** The parts of the layer model that are drawn with this texture (a helmet's head, a chestplate's body and arms), or null for all. */
	private final Set<ModelPart> drawnParts;

	private final Matrix4f matrix = new Matrix4f();
	private final Quaternionf rotation = new Quaternionf();
	private final Vector3f point = new Vector3f();
	private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

	private Scorch(NativeImage original, Model model, Set<ModelPart> drawnParts, SkinBands bands) {
		this.original = original;
		this.model = model;
		this.drawnParts = drawnParts;
		this.bands = bands;
		width = original.getWidth();
		height = original.getHeight();
		rows = height * (bands == null ? 1 : bands.count);
		burnt = new boolean[width * rows];
		distance = new byte[width * rows];
		NativeImage copy = new NativeImage(width, rows, false);
		for (int y = 0; y < rows; y++) {
			for (int x = 0; x < width; x++) {
				Compat.setPixel(copy, x, y, Compat.getPixel(original, x, y % height));
			}
		}
		texture = Compat.newTexture("frostfleeelib scorch", copy);
		id = Compat.registerTexture(RagdollClient.MOD_ID, "scorch/" + counter++, texture);
	}

	/** A scorchable copy of a texture, or null when its pixels cannot be read (a player's skin, say). */
	static Scorch of(Object base) {
		return of(base, null, null, null);
	}

	/** The same for the mob's own skin, stacked once per band when it has bands. */
	static Scorch of(Object base, SkinBands bands) {
		return of(base, null, null, bands);
	}

	/** The same for a layer: its texture, the model it is drawn on, and which of that model's parts it covers. */
	static Scorch of(Object base, Model model, Set<ModelPart> drawnParts) {
		return of(base, model, drawnParts, null);
	}

	private static Scorch of(Object base, Model model, Set<ModelPart> drawnParts, SkinBands bands) {
		if (base == null) {
			return null;
		}
		try {
			try (InputStream in = Compat.openResource(base)) {
				return in == null ? null : new Scorch(NativeImage.read(in), model, drawnParts, bands);
			}
		} catch (Exception e) {
			return null;
		}
	}

	void close() {
		if (!closed) {
			closed = true;
			Compat.releaseTexture(id);
			original.close();
		}
	}

	/** Whether lava has reached any pixel of this texture. */
	boolean anyBurnt() {
		for (boolean pixel : burnt) {
			if (pixel) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Paints blood on the skin: {@code blobs} splotches anywhere (the same pattern a living mob of this texture shows,
	 * see Wounds) and {@code woundBlobs} bigger ones on the faces of {@code wound}, the part that was struck.
	 */
	void bleed(long seed, int blobs, ModelPart wound, int woundBlobs) {
		if (closed) {
			return;
		}
		if (blood == null) {
			blood = new float[width * rows];
		}
		java.util.Random random = new java.util.Random(seed);
		// The first band: the same splotches a living mob of this texture shows.
		BloodPaint.blobs(original, blood, width, rows, random, blobs, new int[] {0, 0, width, height}, 1.0F);
		if (wound != null && woundBlobs > 0) {
			java.util.List<int[]> rects = new java.util.ArrayList<>();
			faces(wound, rects);
			for (int i = 0; i < woundBlobs && !rects.isEmpty(); i++) {
				BloodPaint.blobs(original, blood, width, rows, random, 1, rects.get(random.nextInt(rects.size())), 1.5F);
			}
		}
		if (bands != null && blobs > 0) {
			// Every other band gets splotches of its own, as many for its size, kept on the parts it is the skin of.
			float[] own = new float[width * height];
			for (int b = 1; b < bands.count; b++) {
				java.util.Arrays.fill(own, 0.0F);
				BloodPaint.blobs(original, own, width, height, new java.util.Random(seed * 31 + b), blobs, null, 1.0F);
				java.util.List<int[]> rects = new java.util.ArrayList<>();
				for (ModelPart owner : bands.owners(b)) {
					patches(owner, b, rects);
				}
				for (int[] r : rects) {
					for (int y = Math.max(0, r[1]); y < Math.min(height, r[3]); y++) {
						for (int x = Math.max(0, r[0]); x < Math.min(width, r[2]); x++) {
							int at = (y + b * height) * width + x;
							blood[at] = Math.max(blood[at], own[y * width + x]);
						}
					}
				}
			}
		}
		repaint();
	}

	/** For the self-test: how many bands after the first have blood that differs from the first band's on their parts. */
	int bandsWithOwnBlood() {
		if (bands == null || blood == null) {
			return 0;
		}
		int differ = 0;
		for (int b = 1; b < bands.count; b++) {
			java.util.List<int[]> rects = new java.util.ArrayList<>();
			for (ModelPart owner : bands.owners(b)) {
				patches(owner, b, rects);
			}
			boolean different = false;
			for (int[] r : rects) {
				for (int y = Math.max(0, r[1]); y < Math.min(height, r[3]) && !different; y++) {
					for (int x = Math.max(0, r[0]); x < Math.min(width, r[2]); x++) {
						if (blood[(y + b * height) * width + x] != blood[y * width + x]) {
							different = true;
							break;
						}
					}
				}
			}
			if (different) {
				differ++;
			}
		}
		return differ;
	}

	/** The texture patches of a part and of what it carries in the same band, as {x0, y0, x1, y1} on the texture itself. */
	private void patches(ModelPart part, int band, java.util.List<int[]> rects) {
		for (ModelPart.Cube cube : SkinBands.cubes(part)) {
			for (ModelPart.Polygon face : Compat.polygons(cube)) {
				int[] rect = rect(face);
				if (rect != null) {
					rects.add(rect);
				}
			}
		}
		for (ModelPart child : ((ModelPartAccessor) (Object) part).frostfleeelib$children().values()) {
			if (bands.bandOf(child) == band) {
				patches(child, band, rects);
			}
		}
	}

	/** A face's texture patch in pixels, or null for a face with none. */
	private int[] rect(ModelPart.Polygon face) {
		ModelPart.Vertex[] v = Compat.vertices(face);
		if (v.length < 4) {
			return null;
		}
		int x0 = (int) Math.floor(Math.min(Compat.vu(v[0]), Compat.vu(v[1])) * width), x1 = (int) Math.ceil(Math.max(Compat.vu(v[0]), Compat.vu(v[1])) * width);
		int y0 = (int) Math.floor(Math.min(Compat.vv(v[1]), Compat.vv(v[2])) * height), y1 = (int) Math.ceil(Math.max(Compat.vv(v[1]), Compat.vv(v[2])) * height);
		return new int[] {x0, y0, x1, y1};
	}

	/**
	 * The texture patches of a part's faces (of its halves, for a limb cut in two), as {x0, y0, x1, y1}, in the part's
	 * own band.
	 */
	private void faces(ModelPart part, java.util.List<int[]> rects) {
		ModelPartAccessor access = (ModelPartAccessor) (Object) part;
		Map<String, ModelPart> children = access.frostfleeelib$children();
		if (children.containsKey(LimbSplitter.UPPER)) {
			for (ModelPart half : children.values()) {
				faces(half, rects);
			}
			return;
		}
		int offset = bands == null ? 0 : bands.bandOf(part) * height;
		for (ModelPart.Cube cube : SkinBands.cubes(part)) {
			for (ModelPart.Polygon face : Compat.polygons(cube)) {
				int[] r = rect(face);
				if (r != null && r[2] - r[0] >= 2 && r[3] - r[1] >= 2) {
					rects.add(new int[] {r[0], r[1] + offset, r[2], r[3] + offset});
				}
			}
		}
	}

	/** Burns every pixel of the body's skin that is under lava right now. */
	void update(PhysicsRagdoll ragdoll) {
		Model drawnOn = model != null ? model : ragdoll.mainModel;
		if (closed || drawnOn == null) {
			return;
		}
		ModelPart root = Compat.root(drawnOn);
		Level level = ragdoll.entity.level();
		// Which parts are placed by a body; the rest are carried along inside one of those.
		Map<ModelPart, PhysicsRagdoll.Link> driven = new IdentityHashMap<>();
		for (PhysicsRagdoll.Link link : ragdoll.links) {
			ModelPart part = find(root, link.path());
			if (part != null) {
				driven.put(part, link);
			}
		}
		Map<ModelPart, PhysicsRagdoll.Link> burning = driven;
		if (drawnParts != null) {
			// A layer burns only on the parts it is drawn on: a chestplate on its model's body and arms, not its head.
			burning = new IdentityHashMap<>(driven);
			burning.keySet().retainAll(drawnParts);
		}
		Body origin = ragdoll.bodies[ragdoll.torso];
		boolean changed = false;
		for (Map.Entry<ModelPart, PhysicsRagdoll.Link> entry : burning.entrySet()) {
			int index = entry.getValue().body();
			// Only a part that is in lava this tick can burn: testing every pixel of a body (and of its armor) every
			// tick cost several milliseconds, enough for the physics to let bodies go early.
			if (ragdoll.lavaNow != null && !ragdoll.lavaNow[index]) {
				continue;
			}
			Body body = ragdoll.bodies[index];
			// Relative to the torso, so the numbers stay small enough for float matrices.
			matrix.translation((float) (body.x - origin.x), (float) (body.y - origin.y), (float) (body.z - origin.z))
					.rotate(rotation.set((float) body.qx, (float) body.qy, (float) body.qz, (float) body.qw))
					.mul(entry.getValue().offset());
			changed |= burn(entry.getKey(), new Matrix4f(matrix), driven, level, origin);
		}
		if (changed) {
			repaint();
		}
	}

	private boolean burn(ModelPart part, Matrix4f space, Map<ModelPart, PhysicsRagdoll.Link> driven, Level level, Body origin) {
		boolean changed = false;
		ModelPartAccessor access = (ModelPartAccessor) (Object) part;
		Map<String, ModelPart> children = access.frostfleeelib$children();
		// A limb cut in two is drawn as its halves, not as itself.
		if (!children.containsKey(LimbSplitter.UPPER)) {
			int offset = bands == null ? 0 : bands.bandOf(part) * height * width;
			for (ModelPart.Cube cube : SkinBands.cubes(part)) {
				for (ModelPart.Polygon face : Compat.polygons(cube)) {
					changed |= burn(face, space, level, origin, offset);
				}
			}
		}
		for (ModelPart child : children.values()) {
			if (!driven.containsKey(child) && child.visible) {
				changed |= burn(child, ModelMath.mul(new Matrix4f(space), child), driven, level, origin);
			}
		}
		return changed;
	}

	/** One face of a cube: the patch of texture it shows, each pixel of it placed on the face and tested. */
	private boolean burn(ModelPart.Polygon face, Matrix4f space, Level level, Body origin, int offset) {
		ModelPart.Vertex[] v = Compat.vertices(face);
		if (v.length < 4) {
			return false;
		}
		// The face is a parallelogram and its texture patch a rectangle: corner 1 is the patch's origin, corner 0
		// lies along U from it and corner 2 along V.
		float du = Compat.vu(v[0]) - Compat.vu(v[1]), dv = Compat.vv(v[2]) - Compat.vv(v[1]);
		if (Math.abs(du) < 1.0E-6F || Math.abs(dv) < 1.0E-6F) {
			return false;
		}
		int x0 = Math.max(0, (int) Math.floor(Math.min(Compat.vu(v[0]), Compat.vu(v[1])) * width)), x1 = Math.min(width, (int) Math.ceil(Math.max(Compat.vu(v[0]), Compat.vu(v[1])) * width));
		int y0 = Math.max(0, (int) Math.floor(Math.min(Compat.vv(v[1]), Compat.vv(v[2])) * height)), y1 = Math.min(height, (int) Math.ceil(Math.max(Compat.vv(v[1]), Compat.vv(v[2])) * height));
		boolean changed = false;
		for (int y = y0; y < y1; y++) {
			for (int x = x0; x < x1; x++) {
				int at = offset + y * width + x;
				if (burnt[at]) {
					continue;
				}
				float s = ((x + 0.5F) / width - Compat.vu(v[1])) / du, t = ((y + 0.5F) / height - Compat.vv(v[1])) / dv;
				point.set((Compat.vx(v[1]) + s * (Compat.vx(v[0]) - Compat.vx(v[1])) + t * (Compat.vx(v[2]) - Compat.vx(v[1]))) / 16.0F,
						(Compat.vy(v[1]) + s * (Compat.vy(v[0]) - Compat.vy(v[1])) + t * (Compat.vy(v[2]) - Compat.vy(v[1]))) / 16.0F,
						(Compat.vz(v[1]) + s * (Compat.vz(v[0]) - Compat.vz(v[1])) + t * (Compat.vz(v[2]) - Compat.vz(v[1]))) / 16.0F);
				space.transformPosition(point);
				double wx = origin.x + point.x, wy = origin.y + point.y, wz = origin.z + point.z;
				cursor.set(wx, wy, wz);
				FluidState fluid = level.getFluidState(cursor);
				if (fluid.is(FluidTags.LAVA) && wy < cursor.getY() + fluid.getHeight(level, cursor)) {
					burnt[at] = true;
					changed = true;
				}
			}
		}
		return changed;
	}

	/** Redraws the texture: black where burnt, the two rings around that, the original everywhere else. */
	private void repaint() {
		int far = RING * 2;
		for (int i = 0; i < distance.length; i++) {
			distance[i] = burnt[i] ? 0 : (byte) (far + 1);
		}
		// Spread outwards one pixel at a time, as far as the outer ring reaches.
		for (int step = 1; step <= far; step++) {
			for (int y = 0; y < rows; y++) {
				for (int x = 0; x < width; x++) {
					int at = y * width + x;
					if (distance[at] <= step) {
						continue;
					}
					boolean near = false;
					for (int oy = -1; oy <= 1 && !near; oy++) {
						for (int ox = -1; ox <= 1; ox++) {
							int nx = x + ox, ny = y + oy;
							// Not across into the next band: that is another copy of the texture.
							if (nx >= 0 && ny >= 0 && nx < width && ny < rows && ny / height == y / height && distance[ny * width + nx] == step - 1) {
								near = true;
								break;
							}
						}
					}
					if (near) {
						distance[at] = (byte) step;
					}
				}
			}
		}
		NativeImage pixels = Compat.texturePixels(texture);
		if (pixels == null) {
			return;
		}
		for (int y = 0; y < rows; y++) {
			for (int x = 0; x < width; x++) {
				int d = distance[y * width + x];
				float keep = d == 0 ? BURNT : d <= RING ? RING_NEAR : d <= far ? RING_FAR : 1.0F;
				int argb = Compat.getPixel(original, x, y % height);
				if (blood != null) {
					argb = BloodPaint.blend(argb, blood[y * width + x]);
				}
				int r = (int) ((argb >> 16 & 0xFF) * keep), g = (int) ((argb >> 8 & 0xFF) * keep), b = (int) ((argb & 0xFF) * keep);
				Compat.setPixel(pixels, x, y, argb & 0xFF000000 | r << 16 | g << 8 | b);
			}
		}
		Compat.uploadTexture(texture);
	}

	static ModelPart find(ModelPart root, String[] path) {
		ModelPart part = root;
		for (String name : path) {
			part = part == null ? null : ((ModelPartAccessor) (Object) part).frostfleeelib$children().get(name);
		}
		return part;
	}
}
