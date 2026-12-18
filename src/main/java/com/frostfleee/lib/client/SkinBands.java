package com.frostfleee.lib.client;

import com.frostfleee.lib.mixin.ModelPartAccessor;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.model.geom.ModelPart;

/**
 * Its own skin for every repeated part of a body. A model often draws several parts from one patch of its texture: a
 * cow's four legs, a spider's eight. Blood and lava burns are painted on the body's own copy of the texture (see Scorch),
 * so on a shared patch a cut on one leg showed on all four.
 *
 * <p>A body with such parts gets a copy of its texture that is several copies of it stacked, one band per part sharing
 * a patch, and each of those parts is drawn from its own band. The parts' texture coordinates are moved into their
 * band only while the body's own skin is drawn: the model is shared with every living mob of its kind, and other
 * things drawn with it (eyes, clothes, horse markings) keep its own layout.
 */
final class SkinBands {
	/** More bands than this and the body keeps one shared skin, as before. */
	private static final int MAX_BANDS = 16;
	/** How many times a model was drawn from its bands; the self-test checks that it happens. */
	static long drawn;

	/** How many copies of the texture are stacked: 2 or more. */
	final int count;
	/** The band of every part of the model, each driven part with the parts it carries. */
	private final Map<ModelPart, Integer> band = new IdentityHashMap<>();
	/** The parts each band is the own skin of (driven parts only), by band. */
	private final List<List<ModelPart>> owners = new ArrayList<>();
	/** Each part's cubes with their texture coordinates moved into its band. */
	private final Map<ModelPart, List<ModelPart.Cube>> banded = new IdentityHashMap<>();
	private final List<ModelPart> driven;
	/** How many parts the model had when this was made: a limb cut in two later (see LimbSplitter) adds two. */
	private int parts;

	/** The cubes a part had before it was drawn from its band; only while it is. */
	private static final Map<ModelPart, List<ModelPart.Cube>> OWN = new WeakHashMap<>();
	/** Each model drawn from bands right now, and which of its parts were changed. */
	private static final Map<ModelPart, List<ModelPart>> SWAPPED = new WeakHashMap<>();
	/** One layout per model and set of driven parts: every body of a kind shares it. */
	private static final Map<ModelPart, SkinBands> KNOWN = new WeakHashMap<>();

	private SkinBands(int count, List<ModelPart> driven) {
		this.count = count;
		this.driven = driven;
	}

	/**
	 * The bands for a model whose parts at these paths are moved by bodies, or null when no two of them share a patch
	 * of the texture. A resource pack's model (EMF) gets them too: its parts are model parts with cubes like the game's.
	 */
	static SkinBands of(ModelPart root, List<String[]> paths) {
		if (root == null) {
			return null;
		}
		rest(root);
		List<ModelPart> parts = new ArrayList<>();
		for (String[] path : paths) {
			ModelPart part = Scorch.find(root, path);
			if (part != null && !parts.contains(part)) {
				parts.add(part);
			}
		}
		SkinBands known = KNOWN.get(root);
		if (known != null && known.driven.equals(parts) && known.parts == count(root)) {
			return known;
		}
		SkinBands made = make(root, parts);
		KNOWN.put(root, made);
		return made;
	}

	private static SkinBands make(ModelPart root, List<ModelPart> driven) {
		// Each driven part takes the first band where no part already there uses any of the same texture.
		List<List<float[]>> patches = new ArrayList<>();
		int[] bandOf = new int[driven.size()];
		int count = 1;
		for (int i = 0; i < driven.size(); i++) {
			List<float[]> mine = new ArrayList<>();
			patches(driven.get(i), driven, mine, true);
			patches.add(mine);
			int b = 0;
			while (clashes(i, b, bandOf, patches)) {
				b++;
			}
			bandOf[i] = b;
			count = Math.max(count, b + 1);
		}
		if (count < 2 || count > MAX_BANDS) {
			return null;
		}
		SkinBands bands = new SkinBands(count, driven);
		for (int b = 0; b < count; b++) {
			bands.owners.add(new ArrayList<>());
		}
		Map<ModelPart, Integer> drivenBand = new IdentityHashMap<>();
		for (int i = 0; i < driven.size(); i++) {
			drivenBand.put(driven.get(i), bandOf[i]);
			bands.owners.get(bandOf[i]).add(driven.get(i));
		}
		if (!bands.assign(root, 0, drivenBand)) {
			return null;
		}
		return bands;
	}

	/** Whether the i-th driven part uses texture that a part already in band b uses. */
	private static boolean clashes(int i, int b, int[] bandOf, List<List<float[]>> patches) {
		for (int j = 0; j < i; j++) {
			if (bandOf[j] != b) {
				continue;
			}
			for (float[] p : patches.get(i)) {
				for (float[] q : patches.get(j)) {
					if (Math.min(p[2], q[2]) - Math.max(p[0], q[0]) > 1.0E-5F && Math.min(p[3], q[3]) - Math.max(p[1], q[1]) > 1.0E-5F) {
						return true;
					}
				}
			}
		}
		return false;
	}

	/** The texture patches ({u0, v0, u1, v1}) of a part's faces and of the parts it carries. */
	private static void patches(ModelPart part, List<ModelPart> driven, List<float[]> out, boolean top) {
		if (!top && driven.contains(part)) {
			return;
		}
		ModelPartAccessor access = (ModelPartAccessor) (Object) part;
		for (ModelPart.Cube cube : access.frostfleeelib$cubes()) {
			for (ModelPart.Polygon face : Compat.polygons(cube)) {
				ModelPart.Vertex[] v = Compat.vertices(face);
				if (v.length < 4) {
					continue;
				}
				float u0 = Float.MAX_VALUE, v0 = Float.MAX_VALUE, u1 = -Float.MAX_VALUE, v1 = -Float.MAX_VALUE;
				for (ModelPart.Vertex corner : v) {
					u0 = Math.min(u0, Compat.vu(corner));
					u1 = Math.max(u1, Compat.vu(corner));
					v0 = Math.min(v0, Compat.vv(corner));
					v1 = Math.max(v1, Compat.vv(corner));
				}
				out.add(new float[] {u0, v0, u1, v1});
			}
		}
		for (Map.Entry<String, ModelPart> child : access.frostfleeelib$children().entrySet()) {
			// A limb's two halves (see LimbSplitter) show the limb's own texture again.
			if (!child.getKey().startsWith("frostfleeelib_")) {
				patches(child.getValue(), driven, out, false);
			}
		}
	}

	/** Gives every part of the model its band (a driven part's own, carried parts their carrier's) and banded cubes. */
	private boolean assign(ModelPart part, int inherited, Map<ModelPart, Integer> drivenBand) {
		int b = drivenBand.getOrDefault(part, inherited);
		band.put(part, b);
		parts++;
		ModelPartAccessor access = (ModelPartAccessor) (Object) part;
		List<ModelPart.Cube> cubes = access.frostfleeelib$cubes();
		if (!cubes.isEmpty()) {
			List<ModelPart.Cube> moved = new ArrayList<>(cubes.size());
			for (ModelPart.Cube cube : cubes) {
				ModelPart.Cube copy = moved(cube, b);
				if (copy == null) {
					return false;
				}
				moved.add(copy);
			}
			banded.put(part, moved);
		}
		for (ModelPart child : access.frostfleeelib$children().values()) {
			if (!assign(child, b, drivenBand)) {
				return false;
			}
		}
		return true;
	}

	/** A copy of a cube whose texture coordinates point into band b of the stacked texture. */
	private ModelPart.Cube moved(ModelPart.Cube cube, int b) {
		List<ModelPart.Polygon> faces = new ArrayList<>();
		for (ModelPart.Polygon face : Compat.polygons(cube)) {
			ModelPart.Vertex[] from = Compat.vertices(face);
			ModelPart.Vertex[] to = new ModelPart.Vertex[from.length];
			for (int k = 0; k < from.length; k++) {
				ModelPart.Vertex v = from[k];
				to[k] = Compat.vertex(Compat.vx(v), Compat.vy(v), Compat.vz(v), Compat.vu(v), (Compat.vv(v) + b) / count);
			}
			faces.add(Compat.newPolygon(to, Compat.normal(face)));
		}
		return LimbSplitter.cube(cube.minX, cube.minY, cube.minZ, cube.maxX, cube.maxY, cube.maxZ, faces, 0.0F, 0.0F, 0.0F, 1.0F);
	}

	private static int count(ModelPart part) {
		int n = 1;
		for (ModelPart child : ((ModelPartAccessor) (Object) part).frostfleeelib$children().values()) {
			n += count(child);
		}
		return n;
	}

	/** The band a part's skin is in; 0 for a part this layout does not know. */
	int bandOf(ModelPart part) {
		return band.getOrDefault(part, 0);
	}

	/** The driven parts whose own skin is band b. */
	List<ModelPart> owners(int b) {
		return owners.get(b);
	}

	/** Draws the model from its bands until it is put back (see rest), which happens before anything else draws it. */
	void use(ModelPart root) {
		rest(root);
		List<ModelPart> changed = new ArrayList<>(banded.size());
		for (Map.Entry<ModelPart, List<ModelPart.Cube>> entry : banded.entrySet()) {
			ModelPartAccessor access = (ModelPartAccessor) (Object) entry.getKey();
			OWN.put(entry.getKey(), access.frostfleeelib$cubes());
			access.frostfleeelib$setCubes(entry.getValue());
			changed.add(entry.getKey());
		}
		SWAPPED.put(root, changed);
		drawn++;
	}

	/** Puts a model's own cubes back; called whenever it is about to be drawn for anything. */
	static void rest(ModelPart root) {
		if (SWAPPED.isEmpty() || root == null) {
			return;
		}
		List<ModelPart> changed = SWAPPED.remove(root);
		if (changed == null) {
			return;
		}
		for (ModelPart part : changed) {
			List<ModelPart.Cube> own = OWN.remove(part);
			if (own != null) {
				((ModelPartAccessor) (Object) part).frostfleeelib$setCubes(own);
			}
		}
	}

	/** A part's own cubes, with the model's own texture coordinates, even while it is drawn from a band. */
	static List<ModelPart.Cube> cubes(ModelPart part) {
		List<ModelPart.Cube> own = OWN.isEmpty() ? null : OWN.get(part);
		return own != null ? own : ((ModelPartAccessor) (Object) part).frostfleeelib$cubes();
	}
}
