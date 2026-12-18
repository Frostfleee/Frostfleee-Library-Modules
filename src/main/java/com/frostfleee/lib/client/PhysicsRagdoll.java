package com.frostfleee.lib.client;

import com.frostfleee.lib.mixin.ModelPartAccessor;
import com.frostfleee.lib.physics.Body;
import com.frostfleee.lib.physics.Island;
import com.frostfleee.lib.physics.Joint;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import com.frostfleee.lib.core.JointRole;
import com.frostfleee.lib.core.LimbBend;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One dead mob as a physics body: the simulated parts, and which model part each one moves.
 *
 * <p>It is built from the model exactly as it was drawn on the frame the mob died (see {@link RagdollBuilder}), so
 * the body starts in the pose the player last saw. After that the game's own animation no longer matters: every
 * frame each driven model part is given the transform that puts it where its body is.
 */
final class PhysicsRagdoll {
	/** Physics steps per game tick; the engine's step is 1/60 s and a tick is 1/20 s. */
	static final int STEPS_PER_TICK = 3;

	/**
	 * A model part moved by a body.
	 *
	 * @param path the part's names from the model root down, so the same part can be found in armor and other
	 *             layer models
	 * @param offset the part's space as seen from the body: body pose × offset is where the part must be drawn
	 * @param rest the rest pose of the part in the model the ragdoll was built from
	 * @param hidden a part that is not drawn once the mob is dead (a breeze's whirlwind)
	 * @param splitY where the part is cut into two halves (its own Y, in pixels) when it is a limb with a knee or
	 *               an elbow, else NaN
	 */
	/** A part of a resource pack's model that no body drives, and the pose the pack's animations gave it (see RagdollBuilder.packPose). */
	record PackPart(String[] path, float[] pose, boolean visible) {
	}

	/**
	 * For each resource pack model (Entity Model Features) this body is drawn with, the mob's own and its layers': the pose
	 * its undriven parts are put back to before every frame. Empty for any other model.
	 */
	final Map<ModelPart, List<PackPart>> packPoses = new IdentityHashMap<>();

	record Link(String[] path, int body, Matrix4f offset, Rest rest, float splitY, boolean hidden) {
	}

	/**
	 * A link found in one particular model.
	 *
	 * @param hinge for the lower half of a limb, the knee or elbow it hangs from, else null
	 * @param limb for the same, the limb's two halves
	 */
	private record Binding(ModelPart part, Link link, Matrix4f correction, int parent, ModelPart[] between, LimbSplitter.Split split,
			Joint hinge, LimbSplitter.Split limb, Rest rest) {
	}

	final LivingEntity entity;
	/** The mob's own model (not an armor or other layer model), noted each frame before anything is drawn. */
	Model mainModel;
	/** The camera the current frame's matrices are relative to. */
	double camX, camY, camZ;
	/** How far into the current tick the frame being drawn is. */
	float alpha;
	boolean failed;
	/** Skeletons, slimes, the snow golem, blazes and breezes do more than fall; null for everything else. */
	SpecialBodies special;
	// How each body is drawn reshaped: scaled along its most upright axis and across it, and lowered so that its
	// underside stays where it is.
	private double[] stretch, across, lowered;
	private int[] upAxis;
	/** What each body is (head, body, arm, leg), in body order. */
	JointRole[] roles;
	/** For each part, how many ticks in a row its piece has had some part in lava: a part that came off sinks on its own. */
	int[] lavaTicks;
	/**
	 * Do not draw the head's own cube: a snow golem's pumpkin is drawn around its snow head, and once the head has
	 * rolled off the body the snow shows through the pumpkin's underside. A sheared golem keeps its head.
	 */
	boolean hideHead;
	/** Parts whose cubes were hidden for a ragdoll, by model, so the model is whole again for living mobs. */
	private static final Map<ModelPart, List<ModelPart>> HIDDEN = new java.util.WeakHashMap<>();

	/** Shows every part hidden for a ragdoll again; called whenever a model is about to be drawn for anything. */
	static void showHidden(ModelPart root) {
		if (HIDDEN.isEmpty()) {
			return;
		}
		List<ModelPart> parts = HIDDEN.remove(root);
		if (parts != null) {
			for (ModelPart part : parts) {
				part.skipDraw = false;
			}
		}
	}

	// For impact sounds: each part's speed after the last tick, whether it was in water, and the wait before the next sound.
	double[] heard;
	boolean[] wasWet;
	boolean[] wet;
	int quiet;
	/** Physics was running over budget and this was the oldest body: it vanishes now. */
	boolean retired;
	/** The body has touched lava. */
	boolean charred;
	/** The texture the mob is drawn with, noted each frame, and this body's own burnt copy of it once it has one. */
	Object baseTexture;
	/**
	 * Whether the body was in plain view of the camera last frame, and whether its own model was posed for drawing since
	 * then (see frameCheck): a body in view that is not drawn flickers (GitHub issue 7, with VulkanMod).
	 */
	private boolean inViewLastFrame, drawnThisFrame;
	/** For the self-test: frames this body was in plain view, and of those, frames it was not drawn. */
	public static long framesInView, framesMissed;

	/**
	 * Once a frame, when the game asks whether to draw the mob, before anything is drawn: closes the last frame (in view
	 * and not drawn is a missed frame) and notes whether the body is in plain view now (its middle within 30 degrees of
	 * the look and 40 blocks).
	 */
	void frameCheck(double camX, double camY, double camZ, net.minecraft.world.phys.Vec3 look) {
		if (inViewLastFrame) {
			framesInView++;
			if (!drawnThisFrame) {
				framesMissed++;
			}
		}
		drawnThisFrame = false;
		inViewLastFrame = false;
		if (!built() || failed || look == null) {
			return;
		}
		net.minecraft.world.phys.Vec3 middle = bounds().getCenter();
		double dx = middle.x - camX, dy = middle.y - camY, dz = middle.z - camZ;
		double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
		inViewLastFrame = distance > 2.0 && distance < 40.0 && (dx * look.x + dy * look.y + dz * look.z) / distance > Math.cos(Math.toRadians(30.0));
	}
	/** The game's own texture for the mob, before a resource pack's variant of it (ETF) took its place in baseTexture. */
	Object gameTexture;
	/**
	 * The textures each model of the body is drawn with besides its own (armor, clothes, markings), for the outline. A
	 * layer often draws the mob's own model again with another texture: a villager's clothes are its own model.
	 */
	final Map<Model, java.util.Set<Object>> drawnWith = new IdentityHashMap<>();

	/** Every texture this model of the body is drawn with; empty when none is known. */
	java.util.List<Object> texturesOf(Model model) {
		java.util.List<Object> out = new java.util.ArrayList<>();
		if (model == mainModel && baseTexture != null) {
			out.add(baseTexture);
		}
		out.addAll(drawnWith.getOrDefault(model, java.util.Set.of()));
		return out;
	}
	Scorch scorch;
	private boolean scorchFailed;
	/**
	 * Whether the mob's texture was just chosen as the body's own copy, and what the draw that uses it is drawn with (a
	 * buffer or a render type): only that draw takes each repeated part's own patch of the copy (see SkinBands).
	 */
	boolean skinNext;
	Object skinType;

	/** The bands of this body's own skin, or null when no two of its parts share texture (see SkinBands). */
	private SkinBands skinBands() {
		if (mainModel == null || !built()) {
			return null;
		}
		List<String[]> paths = new ArrayList<>();
		for (Link link : links) {
			paths.add(link.path());
		}
		return SkinBands.of(Compat.root(mainModel), paths);
	}

	/** Draws the mob's own model from its skin's bands when this draw is the skin's. */
	void drawSkin(Model model, Object drawnWith, boolean firstIsSkin) {
		if (drawnWith == null || model != mainModel || scorch == null || scorch.bands == null) {
			return;
		}
		if (firstIsSkin && skinNext) {
			skinType = drawnWith;
			skinNext = false;
		}
		if (drawnWith == skinType) {
			scorch.bands.use(Compat.root(model));
		}
	}

	/** For the self-test: how many bands the skin has (1 for none), and how many of the others bleed their own way. */
	int[] skinBandReport() {
		return scorch == null || scorch.bands == null ? new int[] {1, 0} : new int[] {scorch.bands.count, scorch.bandsWithOwnBlood()};
	}

	/** Which bodies have been in lava, in body order; null until one has. A held item burns with the hand that held it. */
	boolean[] burnt;
	/** The living things near the body this tick, which push it (see BodyPushing); null when none were looked for. */
	List<LivingEntity> walkers;
	/** Which burnt texture's turn it is: one is tested a tick, to spread the cost. */
	private int scorchTurn;
	/** Which bodies are in lava this tick: only their pixels are tested for burning (see Scorch). */
	boolean[] lavaNow;

	/** An armor piece or other layer drawn on this body: its texture, its model, and its burnt copy once it has one. */
	private static final class Layer {
		final Object base;
		final Model model;
		/** The model's parts this texture is drawn on, noted as they are drawn (a helmet: the head and hat). */
		final java.util.Set<ModelPart> parts = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		Scorch scorch;
		boolean failed;

		Layer(Object base, Model model) {
			this.base = base;
			this.model = model;
		}
	}

	/** At most this many layers burn: a body never wears more, and a strange mod cannot make it grow. */
	private static final int MAX_LAYERS = 12;
	private final List<Layer> layers = new ArrayList<>();

	/** Burns the pixels that are in lava this tick, on the body and on every layer it wears. */
	void scorchTick() {
		if (scorch == null && !scorchFailed) {
			scorch = Scorch.of(baseTexture, skinBands());
			// A texture that cannot be read (a player's skin) leaves the whole body darkened instead.
			scorchFailed = scorch == null && baseTexture != null;
		}
		for (Layer layer : layers) {
			if (layer.scorch == null && !layer.failed) {
				layer.scorch = Scorch.of(layer.base, layer.model, layer.parts);
				layer.failed = layer.scorch == null;
			}
		}
		// One texture a tick, the skin and each layer in turn: testing them all every tick cost enough time for the
		// physics to let bodies go early. A burn shows a few ticks later at most.
		List<Scorch> all = new ArrayList<>();
		if (scorch != null) {
			all.add(scorch);
		}
		for (Layer layer : layers) {
			if (layer.scorch != null) {
				all.add(layer.scorch);
			}
		}
		if (!all.isEmpty()) {
			all.get(scorchTurn++ % all.size()).update(this);
		}
	}

	/** Lets go of every burnt texture copy; the body is gone. */
	void closeScorches() {
		if (scorch != null) {
			scorch.close();
		}
		for (Layer layer : layers) {
			if (layer.scorch != null) {
				layer.scorch.close();
			}
		}
	}

	/**
	 * The texture to draw a layer with (armor, horse armor, a carpet, or a second skin such as a horse's markings or a
	 * villager's clothes): its own burnt copy once lava has reached it, else the texture it has. An item that does not
	 * burn in lava (netherite) keeps its own. Notes, as it is drawn, which parts of the layer's model the texture covers,
	 * so only those burn. A second skin is often drawn on the mob's own model, with a texture of its own.
	 */
	@SuppressWarnings("unchecked")
	<T> T layerTexture(T base, Model model, net.minecraft.world.item.ItemStack stack) {
		if (base != null && model != null) {
			drawnWith.computeIfAbsent(model, m -> new java.util.LinkedHashSet<>()).add(base);
		}
		if (base == null || model == null || !built() || fireproof(stack) || model == mainModel && base.equals(baseTexture)) {
			return base;
		}
		Layer layer = null;
		for (Layer candidate : layers) {
			if (candidate.scorch != null && candidate.scorch.id.equals(base)) {
				// Already this layer's burnt copy (a game version that hands the texture on to a second method).
				return base;
			}
		}
		for (Layer candidate : layers) {
			if (candidate.model == model && candidate.base.equals(base)) {
				layer = candidate;
				break;
			}
		}
		if (layer == null) {
			if (layers.size() >= MAX_LAYERS) {
				return base;
			}
			layer = new Layer(base, model);
			layers.add(layer);
		}
		ModelPart root = Compat.root(model);
		for (Link link : links) {
			ModelPart part = Scorch.find(root, link.path());
			if (part != null && part.visible) {
				layer.parts.add(part);
			}
		}
		return layer.scorch != null ? (T) layer.scorch.id : base;
	}

	/** For the self-test: each layer noted on this body, with whether it has burnt, e.g. "netherite.png kept". */
	List<String> layerReport() {
		List<String> lines = new ArrayList<>();
		for (Layer layer : layers) {
			String name = layer.base.toString();
			lines.add(name.substring(name.lastIndexOf('/') + 1) + (layer.scorch != null ? " burnt" : " kept"));
		}
		return lines;
	}

	/** For the self-test: whether a layer whose texture has this in its name has pixels burnt by lava. */
	boolean layerBurnt(String name) {
		for (Layer layer : layers) {
			if (layer.base.toString().contains(name) && layer.scorch != null && layer.scorch.anyBurnt()) {
				return true;
			}
		}
		return false;
	}

	/** Whether the item shrugs off lava, as netherite does when it is dropped in it. */
	boolean fireproof(net.minecraft.world.item.ItemStack stack) {
		return stack != null && !stack.isEmpty() && !stack.canBeHurtBy(entity.level().damageSources().lava());
	}

	/**
	 * Whether the item held in that hand is burnt: the arm holding it went into lava, and the item burns. A mob with no
	 * arm of that name (an item held in a fox's mouth) burns its item once any of it went into lava.
	 */
	boolean heldItemBurnt(net.minecraft.world.entity.HumanoidArm arm) {
		if (!charred || burnt == null) {
			return false;
		}
		net.minecraft.world.item.ItemStack stack = arm == entity.getMainArm() ? entity.getMainHandItem() : entity.getOffhandItem();
		if (fireproof(stack)) {
			return false;
		}
		String name = arm == net.minecraft.world.entity.HumanoidArm.RIGHT ? "right_arm" : "left_arm";
		boolean found = false;
		for (Link link : links) {
			String[] path = link.path();
			if (path.length > 0 && path[path.length - 1].equals(name)) {
				found = true;
				if (burnt[link.body()]) {
					return true;
				}
			}
		}
		return !found;
	}

	/** Whether the body is burnt but has no texture of its own to show it on. */
	boolean charredWhole() {
		return charred && scorch == null && scorchFailed;
	}
	/** The fall reflexes and the twitches after landing, while there are any. */
	Reflexes reflexes;
	/** What the killing blow was read as, for the debug log. */
	String blow = "";
	/** Where the torso was when the body was built, to tell how far it was thrown. */
	double startX, startY, startZ;

	Island island;
	Body[] bodies;
	Link[] links;
	int torso;

	/** Each body's pose at the start of the current tick and after each of its physics steps: x, y, z, then the quaternion. */
	private double[][] frames;
	private final Map<ModelPart, Binding[]> bindings = new IdentityHashMap<>();
	private Matrix4f[] drawn = new Matrix4f[0];

	// Scratch for the render thread.
	private final Matrix4f rootMatrix = new Matrix4f();
	/** The mob's own model's root as last drawn, and scratch for layer models that follow the torso whole. */
	private final Matrix4f mainRoot = new Matrix4f(), torsoDelta = new Matrix4f(), carried = new Matrix4f(), blockPose = new Matrix4f();
	private boolean mainRootSet;
	/**
	 * The mob's own pose from the last normal pass, and the mob's place against the camera then. A shader's shadow pass
	 * draws before the normal one with the sun's view in front of the game's pose; this recovers that view.
	 */
	private final Matrix4f normalPose = new Matrix4f(), view = new Matrix4f();
	private boolean normalPoseSet, viewing;
	private double normalX, normalY, normalZ;
	/** How many times a layer model with no part of its own on this body (an elytra) was carried by its torso. */
	long layersCarried;
	private final Matrix4f inverse = new Matrix4f();
	private final Matrix4f target = new Matrix4f();
	private final Matrix4f local = new Matrix4f();
	private final Matrix4f above = new Matrix4f();
	private final PoseWatch watch = new PoseWatch();
	// What is drawn eases after the physics (see LimbBend.follow): each part's turn relative to the torso, each knee's bend.
	private double[] easedTurn, easedBend, easedAt;
	private final Quaternionf torsoTurn = new Quaternionf(), bodyTurn = new Quaternionf(), relative = new Quaternionf(), eased = new Quaternionf(),
			drawnTurn = new Quaternionf();
	private final Vector3f pivot = new Vector3f(), torsoAt = new Vector3f();
	private final Quaternionf torsoFix = new Quaternionf();
	/** How many physics ticks this body has had. */
	private long ticksRun;
	private final Quaternionf rotation = new Quaternionf();
	private final Vector3f angles = new Vector3f();
	private final double[] at = new double[7];

	/**
	 * For a rider that died on its mount: the speed it leaves its seat with, in blocks per second (the mount's momentum,
	 * a push away from the blow and a little hop). Null for everything else, which starts with the speed it really had.
	 */
	Vec3 seatThrow;
	/** Whether this mob has blood (see Blood), the body the killing blow struck, and how long it has dripped. */
	boolean bleeds;
	/** The entity's hurt time last tick, for a living body the server runs: a new hurt (a hit, a fall) bleeds. */
	int lastHurtTime;
	int bleedingBody = -1;
	/** With Dismemberment: the joints let go where the head and limbs came off, which bleed from both sides (see Blood). */
	com.frostfleee.lib.physics.Joint[] cuts = new com.frostfleee.lib.physics.Joint[0];
	/** For the self-test: how many parts came off this body. */
	int partsOff;
	int bleedTicks;
	/** How many stains of the pool under the wound have spread so far. */
	int pooled;
	/** Whether the blood on the skin has been painted (it needs the texture, known once the body is drawn). */
	private boolean bloodPainted;

	/**
	 * Paints blood on the body's skin, once: around the wound and here and there over the rest (see Scorch#bleed). It
	 * shares the texture copy that lava burns, so a bloody body that goes into lava burns too.
	 */
	void paintBlood() {
		if (bloodPainted || baseTexture == null || mainModel == null || !built()) {
			return;
		}
		bloodPainted = true;
		if (scorch == null && !scorchFailed) {
			scorch = Scorch.of(baseTexture, skinBands());
			scorchFailed = scorch == null;
		}
		if (scorch != null) {
			scorch.bleed(Wounds.seed(baseTexture, Wounds.pattern(entity)), Wounds.DEAD_BLOBS, partOf(bleedingBody), 3);
			// Each part that came off (Dismemberment) is bloody where it was cut.
			for (int i = 0; i < cuts.length; i++) {
				scorch.bleed(entity.getUUID().getLeastSignificantBits() + i, 0, partOf(java.util.Arrays.asList(bodies).indexOf(cuts[i].b)), 2);
			}
		}
	}

	/** Whether blood has been painted on this body's skin. */
	boolean bloodPainted() {
		return bloodPainted && scorch != null;
	}

	/** A part that hit something hard gets a little more blood on it. */
	void bloodOn(int body) {
		if (bloodPainted && scorch != null && body >= 0) {
			scorch.bleed(entity.getUUID().getMostSignificantBits() ^ bleedTicks, 0, partOf(body), 1);
		}
	}

	/** The part of the mob's own model that a body moves, or null. */
	private ModelPart partOf(int body) {
		Link best = null;
		for (Link link : links) {
			if (link.body() == body && (best == null || link.path().length < best.path().length)) {
				best = link;
			}
		}
		return best == null || mainModel == null ? null : Scorch.find(Compat.root(mainModel), best.path());
	}

	PhysicsRagdoll(LivingEntity entity) {
		this.entity = entity;
	}

	boolean built() {
		return island != null;
	}

	/** Built again (see {@link #unbuild}): what the first build already did once, like the blood of the blow, is not done twice. */
	boolean rebuilt;
	/** Built from a resource pack's model (Entity Model Features): its limbs stay straight, with no knees or elbows. */
	boolean packModel;

	/** Whether this body has knees and elbows: arms and legs in two parts each. */
	boolean bends() {
		for (Link link : links) {
			String[] path = link.path();
			if (path.length > 0 && path[path.length - 1].equals(LimbSplitter.LOWER)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Forgets the body built, so it is built again on the next frame: the server's body for this mob came with other
	 * parts than this client built (knees and elbows, or none), and this one must match it to follow it.
	 */
	void unbuild() {
		island = null;
		remote = null;
		remoteIndex = null;
		remoteRelative = null;
		special = null;
		reflexes = null;
		cuts = new com.frostfleee.lib.physics.Joint[0];
		rebuilt = true;
	}

	void finishBuild(Island island, Body[] bodies, Link[] links, int torso) {
		this.island = island;
		this.bodies = bodies;
		this.links = links;
		this.torso = torso;
		startX = bodies[torso].x;
		startY = bodies[torso].y;
		startZ = bodies[torso].z;
		stretch = new double[bodies.length];
		across = new double[bodies.length];
		lowered = new double[bodies.length];
		upAxis = new int[bodies.length];
		lavaTicks = new int[bodies.length];
		piecesSeen = null;
		java.util.Arrays.fill(stretch, 1.0);
		java.util.Arrays.fill(across, 1.0);
		java.util.Arrays.fill(upAxis, -1);
		frames = new double[STEPS_PER_TICK + 1][bodies.length * 7];
		easedTurn = new double[bodies.length * 4];
		easedBend = new double[bodies.length];
		easedAt = new double[bodies.length];
		java.util.Arrays.fill(easedAt, -1.0);
		for (int i = 0; i <= STEPS_PER_TICK; i++) {
			capture(i);
		}
	}

	/**
	 * Draws a body squashed or stretched: scaled by {@code height} along whichever of its own axes points most
	 * nearly up, and by {@code spread} across it.
	 *
	 * @param keepUnderside lower it so that its underside stays where it is (a blob squashing onto the ground). When
	 *                      false it is scaled about its middle and the axis, once chosen, is kept (melting snow,
	 *                      whose box shrinks with it).
	 * @return the axis it is scaled along: 0, 1 or 2
	 */
	int reshape(int body, double height, double spread, boolean keepUnderside) {
		Body b = bodies[body];
		if (keepUnderside || upAxis[body] < 0) {
			// The middle row of the body's rotation says how much each of its axes points up.
			double ux = Math.abs(2 * (b.qx * b.qy + b.qw * b.qz));
			double uy = Math.abs(1 - 2 * (b.qx * b.qx + b.qz * b.qz));
			double uz = Math.abs(2 * (b.qy * b.qz - b.qw * b.qx));
			upAxis[body] = ux > uy && ux > uz ? 0 : uy >= uz ? 1 : 2;
		}
		stretch[body] = height;
		across[body] = spread;
		lowered[body] = keepUnderside ? b.halfHeight() * (1.0 - height) : 0.0;
		return upAxis[body];
	}

	/** The tick is over: its last pose becomes the next tick's first. */
	void startTick() {
		ticksRun++;
		double[] last = frames[STEPS_PER_TICK];
		for (int i = 0; i < STEPS_PER_TICK; i++) {
			System.arraycopy(last, 0, frames[i], 0, last.length);
		}
	}

	/** For the self-test only: moves the whole body, as if it had been carried there, with the poses it is drawn from. */
	void moveForTest(double dx, double dy, double dz) {
		watch.reset();
		for (Body b : bodies) {
			b.x += dx;
			b.y += dy;
			b.z += dz;
		}
		for (double[] f : frames) {
			for (int k = 0; k + 2 < f.length; k += 7) {
				f[k] += dx;
				f[k + 1] += dy;
				f[k + 2] += dz;
			}
		}
		island.wake();
	}

	/** For the self-test only: moves the piece with this part, as if it had been carried there. */
	void movePieceForTest(int part, double dx, double dy, double dz) {
		int[] groups = island.groups();
		for (int i = 0; i < bodies.length; i++) {
			if (groups[i] != groups[part]) {
				continue;
			}
			Body b = bodies[i];
			b.x += dx;
			b.y += dy;
			b.z += dz;
			b.vx = b.vy = b.vz = 0.0;
			for (double[] f : frames) {
				f[i * 7] += dx;
				f[i * 7 + 1] += dy;
				f[i * 7 + 2] += dz;
			}
		}
		island.wake();
	}

	/** The server's body this one follows instead of being simulated here (see RemoteRagdolls), or null. */
	RemoteRagdolls.Remote remote;
	/** For each body, the server's body with the same part, or -1 for a part the server has no body for. */
	private int[] remoteIndex;
	/** For each body the server has none for: its pose as seen from the torso, which it keeps. */
	private double[][] remoteRelative;

	/**
	 * Follows the server's body from now on: each body takes the pose of the server's body for the same model part.
	 * A part the server has no body for (knees and elbows switched off on one side) rides along with the torso.
	 */
	void follow(RemoteRagdolls.Remote server) {
		remote = server;
		remoteIndex = new int[bodies.length];
		remoteRelative = new double[bodies.length][];
		for (int i = 0; i < bodies.length; i++) {
			String key = RigDump.keyOf(this, i);
			remoteIndex[i] = -1;
			for (int j = 0; j < server.keys.length; j++) {
				if (server.keys[j].equals(key)) {
					remoteIndex[i] = j;
					break;
				}
			}
		}
		if (remoteIndex[torso] < 0 && server.keys.length > 0) {
			remoteIndex[torso] = 0;
		}
		Body t = bodies[torso];
		for (int i = 0; i < bodies.length; i++) {
			if (remoteIndex[i] >= 0) {
				continue;
			}
			// The body's pose as seen from the torso: inverse(torso) × body.
			Body b = bodies[i];
			double[] d = rotate(-t.qx, -t.qy, -t.qz, t.qw, b.x - t.x, b.y - t.y, b.z - t.z);
			double[] q = mul(-t.qx, -t.qy, -t.qz, t.qw, b.qx, b.qy, b.qz, b.qw);
			remoteRelative[i] = new double[] {d[0], d[1], d[2], q[0], q[1], q[2], q[3]};
		}
		island.asleep = true;
		if (SelfTest.ANY) {
			StringBuilder parts = new StringBuilder();
			for (int i = 0; i < bodies.length; i++) {
				Body b = bodies[i];
				parts.append(String.format(java.util.Locale.ROOT, " %s->%d (%.2f from the torso)", RigDump.keyOf(this, i), remoteIndex[i],
						Math.sqrt((b.x - t.x) * (b.x - t.x) + (b.y - t.y) * (b.y - t.y) + (b.z - t.z) * (b.z - t.z))));
			}
			RagdollClient.LOGGER.info("[physics] {} follows the server's body (parts {}):{}", EntityFilter.idOf(entity.getType()), String.join(" ", server.keys), parts);
		}
	}

	/** What the server last said about which parts are joined, already taken over here (see {@link #followPieces}). */
	private int[] piecesSeen;

	/**
	 * A body the server runs comes apart here as it did there: every joint between two parts the server has in different
	 * pieces lets go, and a part that vanished there vanishes here with its puff. Without this a skeleton's bones, or a
	 * cut-off arm, were still drawn, outlined and aimed at as parts of the body.
	 */
	void followPieces() {
		int[] pieces = remote.pieces;
		if (pieces == null || pieces == piecesSeen || !built()) {
			return;
		}
		piecesSeen = pieces;
		for (Joint joint : island.joints) {
			int a = pieceOf(pieces, joint.a), b = pieceOf(pieces, joint.b);
			if (a < 0 || b < 0 || a == com.frostfleee.lib.net.RagdollMessages.GONE || b == com.frostfleee.lib.net.RagdollMessages.GONE) {
				continue;
			}
			if (a != b && !joint.broken) {
				island.release(joint);
			} else if (a == b) {
				island.join(joint);
			}
		}
		for (int i = 0; i < bodies.length; i++) {
			if (!bodies[i].gone && pieceOf(pieces, bodies[i]) == com.frostfleee.lib.net.RagdollMessages.GONE) {
				vanishPiece(i, true);
			}
		}
		// It is never simulated here.
		island.asleep = true;
	}

	/** Which of the server's pieces a part is in; a part the server has none for goes with the torso. */
	private int pieceOf(int[] pieces, Body body) {
		int at = java.util.Arrays.asList(bodies).indexOf(body);
		int server = at < 0 ? -1 : remoteIndex[at];
		if (server < 0) {
			server = remoteIndex[torso];
		}
		return server < 0 || server >= pieces.length ? -1 : pieces[server];
	}

	/** This client's part for one of the server's, or -1. */
	int bodyOfServer(int part) {
		for (int i = 0; i < bodies.length; i++) {
			if (serverIndexOf(i) == part) {
				return i;
			}
		}
		return -1;
	}

	/** The piece with this part vanishes on its own, the rest of the body stays. */
	private void vanishPiece(int part, boolean puff) {
		if (puff) {
			puff(island.groups()[part]);
		}
		island.vanish(part);
	}

	/**
	 * Once a tick, for a body this client runs that came apart: each piece ends on its own when it has sunk in lava (Sink
	 * in Lava), with its puff, or when the ground under it is no longer loaded. The other pieces stay.
	 */
	void vanishPieces(com.frostfleee.lib.core.RagdollConfig config) {
		if (remote != null || failed || !built() || !island.apart()) {
			return;
		}
		int[] groups = island.groups();
		for (int i = 0; i < bodies.length; i++) {
			Body b = bodies[i];
			if (groups[i] != i || b.gone) {
				continue;
			}
			if (com.frostfleee.lib.core.DeathFluids.goneInLava(lavaTicks[i], config)) {
				vanishPiece(i, true);
			} else if (!entity.level().getChunkSource().hasChunk(net.minecraft.util.Mth.floor(b.x) >> 4, net.minecraft.util.Mth.floor(b.z) >> 4)) {
				vanishPiece(i, false);
			}
		}
	}

	/** The body ends in pieces: each one still there leaves a puff of its own where it lies. */
	void puffPieces() {
		int[] groups = island.groups();
		for (int i = 0; i < bodies.length; i++) {
			if (groups[i] == i && !bodies[i].gone) {
				puff(i);
			}
		}
	}

	private void puff(int piece) {
		if (SelfTest.ANY) {
			PiecesTest.PUFFS.merge(entity.getId(), 1, Integer::sum);
		}
		int[] groups = island.groups();
		double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
		double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
		for (int i = piece; i < bodies.length; i++) {
			if (groups[i] != piece) {
				continue;
			}
			Body b = bodies[i];
			// About its box as it lies: its height is exact, sideways it is taken as round.
			double up = b.halfHeight(), side = Math.min(Math.max(b.hx, b.hz), Math.max(b.hy, Math.min(b.hx, b.hz)));
			minX = Math.min(minX, b.x - side);
			minY = Math.min(minY, b.y - up);
			minZ = Math.min(minZ, b.z - side);
			maxX = Math.max(maxX, b.x + side);
			maxY = Math.max(maxY, b.y + up);
			maxZ = Math.max(maxZ, b.z + side);
		}
		Vec3 under = new Vec3((minX + maxX) / 2.0, minY, (minZ + maxZ) / 2.0);
		double width = Math.max(0.15, Math.max(maxX - minX, maxZ - minZ) / 2.0), height = Math.max(0.2, maxY - minY);
		if (piece == torso) {
			DeathParticles.spawn(entity.level(), under, new com.frostfleee.lib.core.RagdollPose(), width, height, entity.getRandom());
		} else {
			DeathParticles.spawnPart(entity.level(), under, width, height, entity.getRandom());
		}
	}

	/**
	 * How far (squared) this body is from a point, to tell whether it is near enough to draw: a whole body from the middle
	 * of it, one that came apart from its nearest piece. The middle between a torso carried away and the head left
	 * lying was far from both, and neither was drawn any more.
	 */
	Vec3 nearestTo(double x, double y, double z) {
		if (!island.apart()) {
			return bounds().getCenter();
		}
		Body nearest = bodies[torso];
		double best = Double.MAX_VALUE;
		for (Body b : bodies) {
			double d = (b.x - x) * (b.x - x) + (b.y - y) * (b.y - y) + (b.z - z) * (b.z - z);
			if (!b.gone && d < best) {
				best = d;
				nearest = b;
			}
		}
		return new Vec3(nearest.x, nearest.y, nearest.z);
	}

	/** Which part moves each driven part of a model as last drawn; a part not listed goes with the one it hangs from. */
	Map<ModelPart, Integer> drivenParts(ModelPart root) {
		Map<ModelPart, Integer> driven = new IdentityHashMap<>();
		Binding[] bound = bindings.get(root);
		if (bound != null) {
			for (Binding b : bound) {
				driven.put(b.part, b.link.body());
			}
		}
		return driven;
	}

	/** The server's body that this body follows, or -1. */
	int serverIndexOf(int body) {
		return remoteIndex == null || body < 0 || body >= remoteIndex.length ? -1 : remoteIndex[body];
	}

	/** Places every body as the server says, for the given step of this tick (1 to {@link #STEPS_PER_TICK}). */
	void followStep(int step) {
		float[] from = remote.previous, to = remote.latest;
		double f = step / (double) STEPS_PER_TICK;
		for (int i = 0; i < bodies.length; i++) {
			int j = remoteIndex[i];
			if (j < 0 || j * 7 + 6 >= to.length || j * 7 + 6 >= from.length) {
				continue;
			}
			int k = j * 7;
			Body b = bodies[i];
			b.x = from[k] + (to[k] - from[k]) * f;
			b.y = from[k + 1] + (to[k + 1] - from[k + 1]) * f;
			b.z = from[k + 2] + (to[k + 2] - from[k + 2]) * f;
			double ax = from[k + 3], ay = from[k + 4], az = from[k + 5], aw = from[k + 6];
			double bx = to[k + 3], by = to[k + 4], bz = to[k + 5], bw = to[k + 6];
			// The shorter way round, then a normalized blend: close enough for a twentieth of a second.
			if (ax * bx + ay * by + az * bz + aw * bw < 0.0) {
				bx = -bx;
				by = -by;
				bz = -bz;
				bw = -bw;
			}
			double qx = ax + (bx - ax) * f, qy = ay + (by - ay) * f, qz = az + (bz - az) * f, qw = aw + (bw - aw) * f;
			double n = Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
			if (n > 1.0e-6) {
				b.qx = qx / n;
				b.qy = qy / n;
				b.qz = qz / n;
				b.qw = qw / n;
			}
		}
		Body t = bodies[torso];
		for (int i = 0; i < bodies.length; i++) {
			double[] r = remoteRelative[i];
			if (r == null) {
				continue;
			}
			Body b = bodies[i];
			double[] d = rotate(t.qx, t.qy, t.qz, t.qw, r[0], r[1], r[2]);
			b.x = t.x + d[0];
			b.y = t.y + d[1];
			b.z = t.z + d[2];
			double[] q = mul(t.qx, t.qy, t.qz, t.qw, r[3], r[4], r[5], r[6]);
			b.qx = q[0];
			b.qy = q[1];
			b.qz = q[2];
			b.qw = q[3];
		}
	}

	private static double[] mul(double ax, double ay, double az, double aw, double bx, double by, double bz, double bw) {
		return new double[] {aw * bx + ax * bw + ay * bz - az * by, aw * by - ax * bz + ay * bw + az * bx, aw * bz + ax * by - ay * bx + az * bw,
				aw * bw - ax * bx - ay * by - az * bz};
	}

	/** Turns a vector by a unit quaternion. */
	private static double[] rotate(double qx, double qy, double qz, double qw, double x, double y, double z) {
		// v + 2w(q × v) + 2 q × (q × v)
		double cx = qy * z - qz * y, cy = qz * x - qx * z, cz = qx * y - qy * x;
		double ccx = qy * cz - qz * cy, ccy = qz * cx - qx * cz, ccz = qx * cy - qy * cx;
		return new double[] {x + 2.0 * (qw * cx + ccx), y + 2.0 * (qw * cy + ccy), z + 2.0 * (qw * cz + ccz)};
	}

	/** Records every body's pose after the given physics step of this tick (1 to {@link #STEPS_PER_TICK}). */
	void capture(int step) {
		double[] f = frames[step];
		for (int i = 0, k = 0; i < bodies.length; i++, k += 7) {
			Body b = bodies[i];
			f[k] = b.x;
			f[k + 1] = b.y;
			f[k + 2] = b.z;
			f[k + 3] = b.qx;
			f[k + 4] = b.qy;
			f[k + 5] = b.qz;
			f[k + 6] = b.qw;
		}
	}

	/** A body's pose drawn at this point of the tick: x, y, z, then the rotation. A copy, for the outline. */
	double[] drawnPose(int body, float partialTicks) {
		float keep = alpha;
		alpha = partialTicks;
		interpolate(body);
		alpha = keep;
		return at.clone();
	}

	/** A body's pose for the frame being drawn, between two recorded steps, into {@link #at}. */
	private void interpolate(int body) {
		double s = Math.clamp(alpha, 0.0F, 1.0F) * STEPS_PER_TICK;
		int i = Math.min(STEPS_PER_TICK - 1, (int) s);
		double t = s - i;
		double[] a = frames[i], b = frames[i + 1];
		int k = body * 7;
		at[0] = a[k] + (b[k] - a[k]) * t;
		at[1] = a[k + 1] + (b[k + 1] - a[k + 1]) * t;
		at[2] = a[k + 2] + (b[k + 2] - a[k + 2]) * t;
		// The two quaternions may describe the same turn with opposite signs; blend along the short way.
		double sign = a[k + 3] * b[k + 3] + a[k + 4] * b[k + 4] + a[k + 5] * b[k + 5] + a[k + 6] * b[k + 6] < 0.0 ? -1.0 : 1.0;
		double qx = a[k + 3] + (sign * b[k + 3] - a[k + 3]) * t;
		double qy = a[k + 4] + (sign * b[k + 4] - a[k + 4]) * t;
		double qz = a[k + 5] + (sign * b[k + 5] - a[k + 5]) * t;
		double qw = a[k + 6] + (sign * b[k + 6] - a[k + 6]) * t;
		double n = 1.0 / Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
		at[3] = qx * n;
		at[4] = qy * n;
		at[5] = qz * n;
		at[6] = qw * n;
	}

	/** Where the torso is on the frame being drawn. */
	Vec3 torsoPosition(float partialTicks) {
		float keep = alpha;
		alpha = partialTicks;
		interpolate(torso);
		alpha = keep;
		return new Vec3(at[0], at[1], at[2]);
	}

	/** Where the head is on the frame being drawn, or the torso for a body without one. */
	Vec3 headPosition(float partialTicks) {
		int head = torso;
		for (int i = 0; i < roles.length; i++) {
			if (roles[i] == JointRole.HEAD) {
				head = i;
				break;
			}
		}
		float keep = alpha;
		alpha = partialTicks;
		interpolate(head);
		alpha = keep;
		return new Vec3(at[0], at[1], at[2]);
	}

	/** A box around every part, for culling. */
	AABB bounds() {
		double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
		double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
		for (Body b : bodies) {
			if (b.gone && !island.allGone()) {
				continue;
			}
			double reach = Math.sqrt(b.hx * b.hx + b.hy * b.hy + b.hz * b.hz) + 0.25;
			minX = Math.min(minX, b.x - reach);
			minY = Math.min(minY, b.y - reach);
			minZ = Math.min(minZ, b.z - reach);
			maxX = Math.max(maxX, b.x + reach);
			maxY = Math.max(maxY, b.y + reach);
			maxZ = Math.max(maxZ, b.z + reach);
		}
		return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
	}

	/**
	 * Gives every driven part of a model the transform that draws it on its body.
	 *
	 * @param pose the matrix the model is about to be drawn with: model space to camera-relative world space, or, in a
	 *             shader's shadow pass, the sun's view times that
	 * @return false when nothing was written: a shadow pass before any normal one leaves the game's pose
	 */
	boolean write(Model model, Matrix4f pose, boolean shadow) {
		if (!shadow && model == mainModel) {
			drawnThisFrame = true;
		}
		if (shadow) {
			if (model == mainModel) {
				viewing = shadowView(pose);
			}
			if (!viewing) {
				return false;
			}
		} else {
			viewing = false;
			if (model == mainModel) {
				normalPose.set(pose);
				normalPoseSet = true;
				normalX = entityX() - camX;
				normalY = entityY() - camY;
				normalZ = entityZ() - camZ;
			}
		}
		ModelPart root = Compat.root(model);
		restorePackPose(root, shadow);
		Binding[] bound = bindings.get(root);
		if (bound == null) {
			bound = bind(root);
			bindings.put(root, bound);
			if (bound.length > drawn.length) {
				drawn = new Matrix4f[bound.length];
				for (int i = 0; i < drawn.length; i++) {
					drawn[i] = new Matrix4f();
				}
			}
		}
		rootMatrix.set(pose);
		ModelMath.mul(rootMatrix, root);
		if (model == mainModel) {
			mainRoot.set(rootMatrix);
			mainRootSet = true;
		}
		double now = ticksRun + alpha;
		interpolate(torso);
		torsoTurn.set((float) at[3], (float) at[4], (float) at[5], (float) at[6]);
		torsoAt.set((float) (at[0] - camX), (float) (at[1] - lowered[torso] - camY), (float) (at[2] - camZ));
		steadyTorso(now);
		for (int i = 0; i < bound.length; i++) {
			Binding b = bound[i];
			int body = b.link.body();
			interpolate(body);
			target.translation((float) (at[0] - camX), (float) (at[1] - lowered[body] - camY), (float) (at[2] - camZ))
					.rotate(rotation.set((float) at[3], (float) at[4], (float) at[5], (float) at[6]));
			if (stretch[body] != 1.0 || across[body] != 1.0) {
				float along = (float) stretch[body], side = (float) across[body];
				target.scale(upAxis[body] == 0 ? along : side, upAxis[body] == 1 ? along : side, upAxis[body] == 2 ? along : side);
			}
			target.mul(b.link.offset());
			if (b.correction != null) {
				target.mul(b.correction);
			}
			if (!brokenFree(body)) {
				if (body != torso && b.hinge == null) {
					steady(body, now);
				}
				// The whole body turns together about its middle, so every part stays joined.
				target.translateLocal(-torsoAt.x, -torsoAt.y, -torsoAt.z).rotateLocal(torsoFix).translateLocal(torsoAt);
			}
			if (viewing) {
				view.mul(target, target);
			}
			// What the part hangs from: the model root, or another driven part, then any plain parts in between.
			inverse.set(b.parent < 0 ? rootMatrix : drawn[b.parent]);
			for (ModelPart step : b.between) {
				ModelMath.mul(inverse, step);
			}
			above.set(inverse);
			inverse.invertAffine().mul(target, local);
			if (b.hinge != null && !b.hinge.broken) {
				bendLimb(b);
				target.set(above).mul(local);
			}
			drawn[i].set(target);
			ModelMath.store(local, b.part, rotation, angles);
			if (PoseWatch.ON && !viewing && !brokenFree(b.link.body())) {
				watch.check(this, b, b.part, b.link.path(), above, target, ticksRun + alpha, camX, camY, camZ);
			}
			if (hideHead && roles[body] == JointRole.HEAD && !b.part.skipDraw) {
				b.part.skipDraw = true;
				HIDDEN.computeIfAbsent(root, r -> new ArrayList<>()).add(b.part);
			}
			if (b.link.hidden()) {
				b.part.xScale = b.part.yScale = b.part.zScale = 0.0F;
			}
			if (b.split != null) {
				LimbSplitter.show(b.split);
			}
			if (bodies[body].gone) {
				hideGone(root, bound, i);
			}
		}
		if (bound.length == 0 && model != mainModel) {
			carryWithTorso(root);
		}
		return true;
	}

	/** Leaves a part that vanished on its own out of the drawing, with what is worn or held there. */
	private void hideGone(ModelPart root, Binding[] bound, int at) {
		ModelPart part = bound[at].part;
		boolean carries = false;
		for (Binding other : bound) {
			carries |= other.parent == at && !bodies[other.link.body()].gone;
		}
		if (!carries) {
			part.xScale = part.yScale = part.zScale = 0.0F;
			return;
		}
		// Another piece's part hangs from it in the model, and would shrink away with it: only its own boxes are hidden.
		hideBoxes(root, part, drivenParts(root));
	}

	private static void hideBoxes(ModelPart root, ModelPart part, Map<ModelPart, Integer> driven) {
		if (!part.skipDraw) {
			part.skipDraw = true;
			HIDDEN.computeIfAbsent(root, r -> new ArrayList<>()).add(part);
		}
		for (ModelPart child : ((ModelPartAccessor) (Object) part).frostfleeelib$children().values()) {
			if (!driven.containsKey(child)) {
				hideBoxes(root, child, driven);
			}
		}
	}

	/**
	 * A resource pack's model is put together by its own animations, which are paused on a body, and the game puts every
	 * part back to its raw pose each frame: the pose the pack gave its parts is put back (the mob's own model's was taken
	 * when the body was built; a layer's, such as a saddle, the first time it is drawn).
	 */
	private void restorePackPose(ModelPart root, boolean shadow) {
		List<PackPart> parts = packPoses.get(root);
		if (parts == null) {
			if (shadow || EmfCompat.vanillaRoot(root) == null || !EmfCompat.animateNow(root)) {
				return;
			}
			parts = RagdollBuilder.packPose(root, java.util.Arrays.asList(links));
			packPoses.put(root, parts);
			return;
		}
		for (PackPart pack : parts) {
			ModelPart part = Scorch.find(root, pack.path());
			if (part == null) {
				continue;
			}
			float[] p = pack.pose();
			part.x = p[0];
			part.y = p[1];
			part.z = p[2];
			part.xRot = p[3];
			part.yRot = p[4];
			part.zRot = p[5];
			part.xScale = p[6];
			part.yScale = p[7];
			part.zScale = p[8];
			part.visible = pack.visible();
		}
	}

	private double entityX() {
		return entity.xo + (entity.getX() - entity.xo) * alpha;
	}

	private double entityY() {
		return entity.yo + (entity.getY() - entity.yo) * alpha;
	}

	private double entityZ() {
		return entity.zo + (entity.getZ() - entity.zo) * alpha;
	}

	/** The shadow pass's view (see ShaderPass.view); false before any normal pass has drawn the mob. */
	private boolean shadowView(Matrix4f pose) {
		if (!normalPoseSet) {
			return false;
		}
		ShaderPass.view(pose, normalPose, entityX() - camX - normalX, entityY() - camY - normalY, entityZ() - camZ - normalZ, view);
		return true;
	}

	/**
	 * A layer model none of whose parts are on the body (an elytra's two wings, which the game hangs from the mob's
	 * root, not from its body) moves rigidly with the torso: each of its top parts keeps where it sits against the
	 * torso in the pose the game gave it.
	 */
	private void carryWithTorso(ModelPart root) {
		if (!torsoDelta(torsoDelta)) {
			return;
		}
		inverse.set(rootMatrix).invertAffine();
		for (ModelPart part : ((ModelPartAccessor) (Object) root).frostfleeelib$children().values()) {
			carried.set(rootMatrix);
			ModelMath.mul(carried, part);
			torsoDelta.mul(carried, carried);
			inverse.mul(carried, local);
			ModelMath.store(local, part, rotation, angles);
		}
		layersCarried++;
	}

	/**
	 * Where the torso is drawn this frame against where the game's own pose puts it: the matrix (camera-relative, like
	 * the pose stack) that carries anything the game draws fixed to the mob's pose along with the body. Valid once the
	 * mob's own model has been drawn this frame; false before that.
	 */
	/**
	 * Moves a pose the game set up for something fixed to the mob (the block inside a sulfur cube) onto where the body
	 * is drawn. Counted for the self-test.
	 */
	void carryPose(com.mojang.blaze3d.vertex.PoseStack poseStack) {
		Matrix4f pose = poseStack.last().pose();
		if (!torsoDelta(torsoDelta)) {
			return;
		}
		// pose⁻¹ · delta · pose, so that multiplying it on (as the stack does) puts delta in front of the pose.
		blockPose.set(pose).invertAffine().mul(torsoDelta).mul(pose);
		// The matrices themselves, which every game version has (the stack's own helper for this came later).
		pose.mul(blockPose);
		poseStack.last().normal().mul(new org.joml.Matrix3f(blockPose));
		carriedBlocks++;
	}

	/** How many times a block inside a mob was carried with its body. */
	static long carriedBlocks;

	boolean torsoDelta(Matrix4f out) {
		Link torsoLink = null;
		for (Link link : links) {
			if (link.body() == torso && (torsoLink == null || link.path().length < torsoLink.path().length)) {
				torsoLink = link;
			}
		}
		if (torsoLink == null || !mainRootSet || failed) {
			return false;
		}
		interpolate(torso);
		Matrix4f drawnTorso = carried.translation((float) (at[0] - camX), (float) (at[1] - lowered[torso] - camY), (float) (at[2] - camZ))
				.rotate(rotation.set((float) at[3], (float) at[4], (float) at[5], (float) at[6]))
				.mul(torsoLink.offset());
		if (!brokenFree(torso)) {
			drawnTorso.translateLocal(-torsoAt.x, -torsoAt.y, -torsoAt.z).rotateLocal(torsoFix).translateLocal(torsoAt);
		}
		if (viewing) {
			view.mul(drawnTorso, drawnTorso);
		}
		// From where the torso would be in the game's pose to where it is drawn.
		ModelMath.mul(out.set(mainRoot), torsoLink.rest()).invertAffine();
		drawnTorso.mul(out, out);
		return true;
	}

	/** Eases the torso after its physics, which can jolt on landing; {@link #torsoFix} is the difference to draw. */
	private void steadyTorso(double now) {
		torsoFix.identity();
		if (brokenFree(torso)) {
			return;
		}
		int k = torso * 4;
		if (easedAt[torso] < 0.0) {
			store(k, torsoTurn);
			easedAt[torso] = now;
			return;
		}
		eased.set((float) easedTurn[k], (float) easedTurn[k + 1], (float) easedTurn[k + 2], (float) easedTurn[k + 3]);
		double ticks = now - easedAt[torso];
		if (ticks > 0.0) {
			// Written out: Quaternionf.dot(Quaternionfc) is not in the JOML of 26.2 and older (this jar is built on 26.3).
			double dot = Math.min(1.0, Math.abs(eased.x * torsoTurn.x + eased.y * torsoTurn.y + eased.z * torsoTurn.z + eased.w * torsoTurn.w));
			eased.slerp(torsoTurn, (float) LimbBend.follow(2.0 * Math.acos(dot), ticks)).normalize();
			store(k, eased);
			easedAt[torso] = now;
		}
		eased.mul(torsoTurn.conjugate(relative), torsoFix);
	}

	/** Turns the part being placed from where its physics body is to where it is drawn, about the part's own pivot. */
	private void steady(int body, double now) {
		bodyTurn.set((float) at[3], (float) at[4], (float) at[5], (float) at[6]);
		torsoTurn.conjugate(relative).mul(bodyTurn);
		int k = body * 4;
		if (easedAt[body] < 0.0) {
			store(k, relative);
			easedAt[body] = now;
			return;
		}
		eased.set((float) easedTurn[k], (float) easedTurn[k + 1], (float) easedTurn[k + 2], (float) easedTurn[k + 3]);
		double ticks = now - easedAt[body];
		if (ticks > 0.0) {
			double dot = Math.min(1.0, Math.abs(eased.x * relative.x + eased.y * relative.y + eased.z * relative.z + eased.w * relative.w));
			eased.slerp(relative, (float) LimbBend.follow(2.0 * Math.acos(dot), ticks)).normalize();
			store(k, eased);
			easedAt[body] = now;
		}
		// From the physics pose to the drawn one, with the pivot left on its joint.
		torsoTurn.mul(eased, drawnTurn).mul(bodyTurn.conjugate());
		target.getTranslation(pivot);
		target.translateLocal(-pivot.x, -pivot.y, -pivot.z).rotateLocal(drawnTurn).translateLocal(pivot);
	}

	private void store(int k, Quaternionf q) {
		easedTurn[k] = q.x;
		easedTurn[k + 1] = q.y;
		easedTurn[k + 2] = q.z;
		easedTurn[k + 3] = q.w;
	}

	/**
	 * Draws the lower half of a limb exactly on its hinge. The physics only comes close (its joints give a little under
	 * load), and on screen even a small slip would open the limb or bend it the wrong way.
	 */
	private void bendLimb(Binding b) {
		double angle = Math.atan2(local.m12(), local.m11());
		boolean knee = roles[b.link.body()] == JointRole.LEG;
		if (!Double.isNaN(LimbBend.testDegrees)) {
			angle = Math.toRadians(knee ? LimbBend.testDegrees : -LimbBend.testDegrees);
		}
		angle = knee ? LimbBend.clampKnee(angle) : LimbBend.clampElbow(angle);
		if (Double.isNaN(LimbBend.testDegrees)) {
			int body = b.link.body();
			double now = ticksRun + alpha;
			if (easedAt[body] < 0.0) {
				easedBend[body] = angle;
				easedAt[body] = now;
			} else if (now > easedAt[body]) {
				easedBend[body] += (angle - easedBend[body]) * LimbBend.follow(Math.abs(angle - easedBend[body]), now - easedAt[body]);
				easedAt[body] = now;
			}
			angle = easedBend[body];
		}
		lastBend = angle;
		float slide = (float) LimbBend.slide(b.limb.thickness(), angle);
		local.translation(b.rest.x() / 16.0F, b.rest.y() / 16.0F, b.rest.z() / 16.0F)
				.rotateX((float) angle)
				.translate(0.0F, slide / 16.0F, 0.0F);
	}

	/** For the pose watch: whether this part has come off its joint (a skeleton's bones fly apart, spinning, on purpose). */
	private boolean brokenFree(int body) {
		for (Joint joint : island.joints) {
			if (joint.broken && (joint.b == bodies[body] || joint.a == bodies[body])) {
				return true;
			}
		}
		return false;
	}

	/** For the self-test: whether a player's left sleeve is cut in two with the arm under it. */
	boolean sleeveBends() {
		ModelPart root = Compat.root(mainModel);
		ModelPart beside = Scorch.find(root, new String[] {"left_sleeve"});
		if (beside != null) {
			return Scorch.find(beside, new String[] {LimbSplitter.LOWER}) != null;
		}
		return Scorch.find(root, new String[] {"left_arm", LimbSplitter.LOWER, "frostfleeelib_left_sleeve"}) != null;
	}

	/** For the self-test: the bend of the knee or elbow drawn last, in radians. */
	double lastBend;

	/** For the self-test: how many knees and elbows the body has, and whether the physics keeps each near its limits. */
	int hinges(double[] worstDegreesOutside) {
		int count = 0;
		for (Joint joint : island.joints) {
			if (joint.type != Joint.Type.HINGE || joint.broken) {
				continue;
			}
			count++;
			worstDegreesOutside[0] = Math.max(worstDegreesOutside[0], Math.toDegrees(joint.pastStop()));
		}
		return count;
	}

	/** Finds this ragdoll's driven parts in a model: the mob's own, or a layer's with the same part names. */
	private Binding[] bind(ModelPart root) {
		List<Binding> found = new ArrayList<>();
		List<String[]> paths = new ArrayList<>();
		Map<ModelPart, LimbSplitter.Split> splits = new IdentityHashMap<>();
		for (Link link : links) {
			ModelPart part = root;
			for (String name : link.path()) {
				part = part == null ? null : ((ModelPartAccessor) (Object) part).frostfleeelib$children().get(name);
			}
			if (part == null) {
				continue;
			}
			// A limb with a knee or an elbow gets its two halves in this model too (armor has legs of its own).
			LimbSplitter.Split split = Float.isNaN(link.splitY()) ? null : LimbSplitter.split(root, part, link.splitY(), roles[link.body()] == JointRole.LEG);
			if (split != null) {
				splits.put(part, split);
			}
			// The lower half of a limb, and the hinge it turns on.
			Joint hinge = null;
			LimbSplitter.Split limb = null;
			if (link.path()[link.path().length - 1].equals(LimbSplitter.LOWER)) {
				ModelPart whole = Scorch.find(root, java.util.Arrays.copyOf(link.path(), link.path().length - 1));
				limb = splits.get(whole);
				for (Joint joint : island.joints) {
					if (limb != null && joint.type == Joint.Type.HINGE && joint.b == bodies[link.body()]) {
						hinge = joint;
					}
				}
			}
			// The nearest driven part above this one, and the undriven parts between the two.
			int parent = -1;
			int parentDepth = 0;
			for (int i = 0; i < paths.size(); i++) {
				String[] other = paths.get(i);
				if (other.length < link.path().length && other.length > parentDepth && startsWith(link.path(), other)) {
					parent = i;
					parentDepth = other.length;
				}
			}
			List<ModelPart> between = new ArrayList<>();
			ModelPart walk = root;
			for (int depth = 0; depth < link.path().length - 1; depth++) {
				walk = ((ModelPartAccessor) (Object) walk).frostfleeelib$children().get(link.path()[depth]);
				if (depth >= parentDepth) {
					between.add(walk);
				}
			}
			Matrix4f correction = null;
			if (!sameRest(Rest.of(part), link.rest())) {
				correction = ModelMath.mul(new Matrix4f(), link.rest()).invertAffine();
				ModelMath.mul(correction, Rest.of(part));
			}
			found.add(new Binding(part, link, correction, parent, between.toArray(ModelPart[]::new), split, hinge, limb, Rest.of(part)));
			paths.add(link.path());
		}
		return found.toArray(Binding[]::new);
	}

	private static boolean startsWith(String[] path, String[] prefix) {
		for (int i = 0; i < prefix.length; i++) {
			if (!path[i].equals(prefix[i])) {
				return false;
			}
		}
		return true;
	}

	private static boolean sameRest(Rest a, Rest b) {
		return Math.abs(a.x() - b.x()) + Math.abs(a.y() - b.y()) + Math.abs(a.z() - b.z()) < 1.0E-3F
				&& Math.abs(a.xRot() - b.xRot()) + Math.abs(a.yRot() - b.yRot()) + Math.abs(a.zRot() - b.zRot()) < 1.0E-3F
				&& Math.abs(a.xScale() - b.xScale()) + Math.abs(a.yScale() - b.yScale()) + Math.abs(a.zScale() - b.zScale()) < 1.0E-3F;
	}

	/** For the visual test: the fastest any part is moving, in blocks per second. */
	double maxSpeed() {
		double max = 0.0;
		for (Body b : bodies) {
			max = Math.max(max, Math.sqrt(b.vx * b.vx + b.vy * b.vy + b.vz * b.vz));
		}
		return max;
	}

	/** For the visual test: how the torso is drawn reshaped, and its real box. */
	String shapeReport() {
		Body b = bodies[torso];
		return String.format(java.util.Locale.ROOT, " drawn height x%.2f spread x%.2f axis %d lowered %.2f, box half (%.2f %.2f %.2f) q (%.2f %.2f %.2f %.2f)",
				stretch[torso], across[torso], upAxis[torso], lowered[torso], b.hx, b.hy, b.hz, b.qx, b.qy, b.qz, b.qw);
	}

	/** For the visual test: where each part whose centre is inside a block is, and in what. */
	String insideReport() {
		Level level = entity.level();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < bodies.length; i++) {
			Body b = bodies[i];
			pos.set(b.x, b.y, b.z);
			VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
			for (AABB box : shape.toAabbs()) {
				if (box.deflate(0.03).contains(b.x - pos.getX(), b.y - pos.getY(), b.z - pos.getZ())) {
					out.append(String.format(java.util.Locale.ROOT, " part %d at (%.2f, %.2f, %.2f) half (%.2f, %.2f, %.2f) in %s;", i, b.x, b.y, b.z, b.hx, b.hy, b.hz,
							level.getBlockState(pos).getBlock().getDescriptionId()));
					break;
				}
			}
		}
		return out.toString();
	}

	/** For the pose watch: what the physics says about the part a jump was seen on, to tell what caused it. */
	/** How many physics ticks it has run. */
	long ticksRun() {
		return ticksRun;
	}

	private boolean dumped;

	/**
	 * Logs, once, everything about this body and the bodies near it: where each part is and how it moves, its joints,
	 * how long it has run, and the camera. For the self-test's pose watch, so a glitch it sees can be traced.
	 */
	void dumpOnce(String why) {
		if (dumped) {
			return;
		}
		dumped = true;
		StringBuilder out = new StringBuilder(String.format(java.util.Locale.ROOT, "[physics dump] %s: %s, %d ticks run, asleep %b, camera (%.2f %.2f %.2f), entity at %s",
				why, EntityFilter.idOf(entity.getType()), ticksRun, island.asleep, camX, camY, camZ, entity.position()));
		for (int i = 0; i < bodies.length; i++) {
			Body b = bodies[i];
			out.append(String.format(java.util.Locale.ROOT, "%n  part %d at (%.3f %.3f %.3f) last (%.3f %.3f %.3f) v (%.2f %.2f %.2f) w (%.2f %.2f %.2f) half (%.3f %.3f %.3f) mass %.2f",
					i, b.x, b.y, b.z, b.lastX, b.lastY, b.lastZ, b.vx, b.vy, b.vz, b.wx, b.wy, b.wz, b.hx, b.hy, b.hz, b.mass));
		}
		for (var joint : island.joints) {
			out.append(String.format(java.util.Locale.ROOT, "%n  joint %d-%d apart %.3f broken %b", java.util.Arrays.asList(bodies).indexOf(joint.a),
					java.util.Arrays.asList(bodies).indexOf(joint.b), joint.separation(), joint.broken));
		}
		for (PhysicsRagdoll other : PhysicsHost.INSTANCE.ragdolls()) {
			if (other != this && other.built() && other.bodies.length > 0) {
				Body t = other.bodies[other.torso];
				double dx = t.x - bodies[torso].x, dy = t.y - bodies[torso].y, dz = t.z - bodies[torso].z;
				if (dx * dx + dy * dy + dz * dz < 16.0) {
					out.append(String.format(java.util.Locale.ROOT, "%n  near: %s torso at (%.3f %.3f %.3f) v (%.2f %.2f %.2f), asleep %b, %d ticks run", EntityFilter.idOf(other.entity.getType()),
							t.x, t.y, t.z, t.vx, t.vy, t.vz, other.island.asleep, other.ticksRun));
				}
			}
		}
		RagdollClient.LOGGER.warn(out.toString());
	}

	String shakeReport() {
		StringBuilder out = new StringBuilder(String.format(java.util.Locale.ROOT, "physics tick %d", ticksRun));
		for (Body b : bodies) {
			out.append(String.format(java.util.Locale.ROOT, "; at %.2f %.2f %.2f v %.1f %.1f %.1f w %.1f %.1f %.1f", b.x, b.y, b.z, b.vx, b.vy, b.vz, b.wx, b.wy, b.wz));
		}
		return out.toString();
	}

	String watchReport(Object key) {
		if (!(key instanceof Binding binding)) {
			return "";
		}
		int index = binding.link().body();
		Body b = bodies[index];
		double s = Math.clamp(alpha, 0.0F, 1.0F) * STEPS_PER_TICK;
		int i = Math.min(STEPS_PER_TICK - 1, (int) s);
		double[] from = frames[i], to = frames[i + 1];
		int k = index * 7;
		return String.format(java.util.Locale.ROOT,
				"physics tick %d, alpha %.2f, body %d at %.2f %.2f %.2f moving %.1f %.1f %.1f, drawn between %.2f %.2f %.2f and %.2f %.2f %.2f, asleep %b, %d walkers, %s model",
				ticksRun, alpha, index, b.x, b.y, b.z, b.vx, b.vy, b.vz, from[k], from[k + 1], from[k + 2], to[k], to[k + 1], to[k + 2], island.asleep,
				walkers == null ? 0 : walkers.size(), binding.part() == null ? "?" : bindings.size() + " bound");
	}

	/** For the visual test: how many parts have their centre inside a block's collision shape. */
	int partsInsideBlocks() {
		Level level = entity.level();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int inside = 0;
		for (Body b : bodies) {
			pos.set(b.x, b.y, b.z);
			VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
			if (shape.isEmpty()) {
				continue;
			}
			double lx = b.x - pos.getX(), ly = b.y - pos.getY(), lz = b.z - pos.getZ();
			for (AABB box : shape.toAabbs()) {
				if (box.deflate(0.03).contains(lx, ly, lz)) {
					inside++;
					break;
				}
			}
		}
		return inside;
	}
}
