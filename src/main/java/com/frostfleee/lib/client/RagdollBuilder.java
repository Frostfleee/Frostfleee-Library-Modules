package com.frostfleee.lib.client;

import com.frostfleee.lib.core.JointNames;
import com.frostfleee.lib.core.JointRole;
import com.frostfleee.lib.mixin.ModelPartAccessor;
import com.frostfleee.lib.physics.Body;
import com.frostfleee.lib.physics.Island;
import com.frostfleee.lib.physics.Joint;
import com.frostfleee.lib.physics.Wings;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Turns a mob's model into a ragdoll at the moment it dies.
 *
 * <p>It works from the model as posed for the frame being drawn and the matrix that frame draws it with, so every
 * body starts exactly where its part is on screen, whatever the mob was doing. Each part with a role (head, body,
 * arm, leg) becomes a box fitted to its cubes, hung from the torso by a joint at the part's own pivot. With the
 * knees-and-elbows beta on, arms and legs are cut in two (see {@link LimbSplitter}) and get an elbow or a knee.
 * Anything else rides on the torso.
 */
final class RagdollBuilder {
	/** A zombie's weight in kilograms; other sizes scale by the volume of their hitbox. */
	private static final double ZOMBIE_MASS = 70.0;
	private static final double ZOMBIE_VOLUME = 0.6 * 0.6 * 1.95;
	/** A teleport or a lag spike can make a mob seem to have moved absurdly fast in one tick. */
	private static final double MAX_CARRIED_SPEED = 60.0;
	private static final double TICKS_PER_SECOND = 20.0;
	private static final float MIN_PIECE_PIXELS = 3.0F;
	/** How far ahead, in ticks, the walk animation is sampled to measure how fast the limbs are swinging. */
	private static final float SWING_SAMPLE_TICKS = 0.5F;

	private RagdollBuilder() {
	}

	/** One model part measured in the world: its matrix, its cubes' box and the body made for it. */
	private static final class Piece {
		String[] path;
		ModelPart part;
		JointRole role;
		Matrix4f matrix;
		Rest rest;
		/** Where this part's limb is cut, when this is the upper half of one. */
		float splitY = Float.NaN;
		/** The upper half this lower half hangs from, or null for a part hung from the torso. */
		Piece upper;
		/** The piece this one is inside in the model and hangs from, or null to hang from the torso. */
		Piece parent;
		/** The matrix of the part this one is attached to in the model, as posed. */
		Matrix4f parentSpace;
		final Vector3f centre = new Vector3f();
		final Vector3f half = new Vector3f();
		double weight;
		Body body;
		/** For a rod of a resource pack's model: the pack's part that draws it (see packRods), or null. */
		String[] rod;
		/** The same rod's own space, middle and half size, which its body's box is laid along; null for any other piece. */
		Matrix4f rodMatrix;
		Vector3f rodCentre, rodHalf;
		/** For a resource pack's model: the pose the pack's animations gave the part, which the body is built from (see socket). */
		Rest posed;
		/** The pack's parts this piece drives instead of its own empty one (see drawStandIns). */
		final List<String[]> standIns = new ArrayList<>();
	}

	/**
	 * @param pose model space to camera-relative world space, as the model is about to be drawn
	 * @throws IllegalStateException when the model has no torso to build around; the caller falls back
	 */
	static void build(PhysicsRagdoll ragdoll, Model model, Object state, Matrix4f pose) {
		ModelPart root = Compat.root(model);
		// A resource pack's model is put together by its own animations, which are paused on a body: they run once here,
		// for the pose the body is built from and keeps (see EmfCompat.animateNow).
		if (EmfCompat.vanillaRoot(root) != null) {
			String before = null;
			if (SelfTest.ANY && !PACK_LOGGED.contains(EntityFilter.idOf(ragdoll.entity.getType()).replace("minecraft:", ""))) {
				StringBuilder tree = new StringBuilder();
				tree(root, "", tree);
				before = tree.toString();
			}
			boolean posed = EmfCompat.animateNow(root);
			if (before != null) {
				RagdollClient.LOGGER.info("[pack model] {} posed by EMF {}, before:{}", EntityFilter.idOf(ragdoll.entity.getType()), posed, before);
			}
		}
		Matrix4f rootMatrix = ModelMath.mul(new Matrix4f(pose), root);

		List<Piece> pieces = new ArrayList<>();
		// Top-level parts that are not bodies themselves ride on the torso; anything inside them follows them.
		List<String[]> riders = new ArrayList<>();
		shellModel = ragdoll.entity instanceof net.minecraft.world.entity.monster.Shulker;
		// A body the server runs is drawn from the server's parts: its limbs bend here exactly when the server's do,
		// whatever this client's Knees and Elbows says. Built with knees against a server body without them, each upper
		// half was put where the server's whole limb is, a quarter of a limb too low: a gap at the waist (2026-12-01).
		RemoteRagdolls.Remote remote = RemoteRagdolls.of(ragdoll.entity.getId());
		knees = remote != null && !remote.ended() ? remote.bends() : ConfigStore.get().bends();
		vanillaRoot = EmfCompat.vanillaRoot(root);
		ragdoll.packModel = vanillaRoot != null;
		collect(root, root, new String[0], rootMatrix, null, true, pieces, riders);
		if (vanillaRoot != null) {
			packRods(root, rootMatrix, pieces);
		}
		Piece torso = null;
		for (Piece piece : pieces) {
			if (piece.role == JointRole.BODY && piece.upper == null && (torso == null || piece.weight > torso.weight)) {
				torso = piece;
			}
		}
		if (torso == null) {
			// No part is called a body (a slime-like blob, an odd modded model): the heaviest part carries the rest.
			for (Piece piece : pieces) {
				if (piece.upper == null && (torso == null || piece.weight > torso.weight)) {
					torso = piece;
				}
			}
		}
		if (torso == null) {
			// Nothing in the model has a role at all (a slime is a cube with eyes): the whole model is one lump.
			torso = lump(root, rootMatrix);
			if (torso == null) {
				throw new IllegalStateException("the model has no part to build a ragdoll around");
			}
			pieces.add(torso);
		}
		// A second body part (a spider's abdomen, a wolf's chest) is just another piece hung from the torso.
		pieces.remove(torso);
		pieces.addFirst(torso);
		for (Piece piece : pieces) {
			if (piece.parent == torso.parent && piece != torso && piece.upper == null && piece.parent != null) {
				// Hung beside the torso inside the same body piece: it hangs from the torso instead.
				piece.parent = null;
			}
		}
		torso.parent = null;
		if (vanillaRoot != null) {
			dropUndrawn(root, rootMatrix, pieces, riders);
		}

		LivingEntity entity = ragdoll.entity;
		double total = 0.0;
		for (Piece piece : pieces) {
			total += piece.weight;
		}
		double mass = ZOMBIE_MASS * com.frostfleee.lib.world.Wearer.standingWidth(entity) * com.frostfleee.lib.world.Wearer.standingWidth(entity) * com.frostfleee.lib.world.Wearer.standingHeight(entity) / ZOMBIE_VOLUME;
		Vec3 velocity = ragdoll.seatThrow != null ? ragdoll.seatThrow : velocityOf(entity);

		Body[] bodies = new Body[pieces.size()];
		List<PhysicsRagdoll.Link> links = new ArrayList<>();
		for (int i = 0; i < bodies.length; i++) {
			Piece piece = pieces.get(i);
			piece.body = body(piece, mass * piece.weight / total, ragdoll, velocity);
			bodies[i] = piece.body;
			if (piece.path.length > 0) {
				links.add(new PhysicsRagdoll.Link(piece.path, i, offset(piece.body, piece.matrix, ragdoll), piece.rest, piece.splitY, false));
			}
		}
		for (String[] path : riders) {
			if (path.length == 1 && followsItsOwner(links, path[0])) {
				continue;
			}
			ModelPart part = find(root, path);
			Matrix4f matrix = ModelMath.mul(new Matrix4f(rootMatrix), part);
			// A breeze's whirlwind dies with it.
			boolean hidden = JointNames.roleOf(JointNames.tokens(path[0])) == JointRole.WIND;
			links.add(new PhysicsRagdoll.Link(path, 0, offset(torso.body, matrix, ragdoll), Rest.of(part), Float.NaN, hidden));
		}
		if (vanillaRoot != null) {
			drawStandIns(root, rootMatrix, pieces, links, ragdoll);
			ragdoll.packPoses.put(root, packPose(root, java.util.Arrays.asList(links.toArray(PhysicsRagdoll.Link[]::new))));
		}
		// Each part's place is worked out from the part it hangs from, so that one has to be placed first.
		links.sort(java.util.Comparator.comparingInt(link -> link.path().length));

		List<Joint> joints = new ArrayList<>();
		for (int i = 1; i < pieces.size(); i++) {
			Piece piece = pieces.get(i);
			joints.add(piece.upper != null ? hinge(piece.upper, piece, ragdoll) : socket(piece.parent != null ? piece.parent : nearestBody(pieces, piece), piece, ragdoll));
		}
		Joint[] jointArray = joints.toArray(Joint[]::new);
		carrySwing(model, state, pieces, rootMatrix, ragdoll);
		JointRole[] roles = new JointRole[bodies.length];
		for (int i = 0; i < roles.length; i++) {
			roles[i] = pieces.get(i).role;
		}
		// An elytra on the back gets a part of its own (it is still drawn with the torso), so its wings stop at the ground
		// and walls, and the body's arms and legs stop at them. It is the last part, and is not drawn.
		Joint[] allJoints = jointArray;
		if (com.frostfleee.lib.world.Wearer.wearsElytra(entity)) {
			Joint wings = Wings.onBack(bodies[0], entity.yBodyRot, com.frostfleee.lib.world.Wearer.standingHeight(entity) / 1.8);
			bodies = java.util.Arrays.copyOf(bodies, bodies.length + 1);
			bodies[bodies.length - 1] = wings.b;
			allJoints = java.util.Arrays.copyOf(jointArray, jointArray.length + 1);
			allJoints[allJoints.length - 1] = wings;
			roles = java.util.Arrays.copyOf(roles, roles.length + 1);
			roles[roles.length - 1] = JointRole.WING;
		}
		ragdoll.roles = roles;
		ragdoll.blow = DeathBlow.apply(entity, bodies, allJoints, roles, ConfigStore.get());
		ragdoll.bodies = bodies;
		// A living body bleeds from what made it go limp; one that went limp unhurt (a player's own ragdoll key) does not.
		boolean unhurt = remote != null && remote.living && entity.hurtTime == 0;
		ragdoll.lastHurtTime = entity.hurtTime;
		if (!ragdoll.rebuilt && !unhurt && Blood.active(ragdoll, ConfigStore.get())) {
			Blood.blow(ragdoll, DeathBlow.lastStrength);
		}
		ragdoll.reflexes = reflexes(root, pieces, jointArray, entity);
		Island island = new Island(bodies, allJoints);
		// Parts that already overlap where the model puts them (a spider's eight legs meet at its body) must not be
		// pushed apart: that would fling them. Only the joints hold those pairs together.
		island.ignoreOverlaps();
		if (SelfTest.ANY && vanillaRoot != null) {
			logPackBuild(entity, root, pieces, riders);
			checkDrawnShape(entity, root, pieces, links, ragdoll);
		}
		ragdoll.finishBuild(island, bodies, links.toArray(PhysicsRagdoll.Link[]::new), 0);
		// A skeleton the server runs comes apart when the server says so (see PhysicsRagdoll.followPieces), not by the blow
		// as this client saw it.
		boolean served = remote != null && !remote.ended();
		ragdoll.special = SpecialBodies.create(ragdoll, entity, served ? 0.0 : DeathBlow.lastStrength, ConfigStore.get());
		// Dismemberment: the head, arms and legs come off. Not for the mobs that come apart their own way (a skeleton, a
		// snow golem, a blaze), and not for a body the server runs: that one loses whatever the server's body loses.
		if (ConfigStore.get().dismemberment && ragdoll.special == null && (remote == null || remote.ended())) {
			ragdoll.cuts = com.frostfleee.lib.world.Dismemberment.cut(island, bodies, roles, entity.getUUID().getMostSignificantBits());
			ragdoll.partsOff = ragdoll.cuts.length;
			if (!ragdoll.rebuilt && Blood.active(ragdoll, ConfigStore.get())) {
				Blood.cuts(ragdoll);
			}
		}
	}

	/** Gives every joint its reflexes: which part of the animation rig it is and how much weight hangs from it. */
	private static Reflexes reflexes(ModelPart root, List<Piece> pieces, Joint[] joints, LivingEntity entity) {
		List<JointRig.Joint> rig = JointRig.of(root).joints;
		Piece torso = pieces.getFirst();
		List<Reflexes.Fibre> fibres = new ArrayList<>();
		for (int i = 1; i < pieces.size(); i++) {
			Piece piece = pieces.get(i);
			Joint joint = joints[i - 1];
			// A lower half follows its limb's animation joint; the limb's own reflex carries both halves.
			ModelPart animated = piece.upper == null ? piece.part : piece.upper.part;
			JointRig.Joint named = null;
			for (JointRig.Joint candidate : rig) {
				if (candidate.part() == animated) {
					named = candidate;
				}
			}
			if (named == null) {
				continue;
			}
			Body hung = piece.body;
			Body from = piece.upper != null ? piece.upper.body : piece.parent != null ? piece.parent.body : torso.body;
			// The joint sits where the two bodies meet; the limb's weight acts at its middle.
			double torque = Reflexes.weightTorque(hung.mass, distance(hung, from) * 0.5);
			for (Piece other : pieces) {
				if (other.upper == piece) {
					torque += Reflexes.weightTorque(other.body.mass, distance(other.body, from) * 0.75);
				}
			}
			var rest = Rest.of(animated);
			fibres.add(new Reflexes.Fibre(joint, piece.role, named.side(), piece.upper != null, piece.parent != null,
					new float[] {rest.xRot(), rest.yRot(), rest.zRot()}, torque));
		}
		var torsoRest = Rest.of(torso.part);
		return new Reflexes(fibres, new float[] {torsoRest.xRot(), torsoRest.yRot(), torsoRest.zRot()},
				entity.getUUID().getMostSignificantBits() ^ entity.level().getGameTime());
	}

	private static double distance(Body a, Body b) {
		return Math.sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y) + (a.z - b.z) * (a.z - b.z));
	}

	/**
	 * A mob killed mid-stride keeps its limbs swinging: each part starts with the spin its walk animation had. The
	 * model is posed once more a moment further into its walk cycle, and how far each part turned in that moment is
	 * its spin. That works for any model, without knowing how it animates.
	 */
	@SuppressWarnings("unchecked")
	private static void carrySwing(Model model, Object state, List<Piece> pieces, Matrix4f rootMatrix, PhysicsRagdoll ragdoll) {
		if (!(state instanceof LivingEntityRenderState living) || living.walkAnimationSpeed < 0.05F) {
			return;
		}
		float[] before = new float[pieces.size() * 3];
		for (int i = 0; i < pieces.size(); i++) {
			ModelPart part = pieces.get(i).part;
			before[i * 3] = part.xRot;
			before[i * 3 + 1] = part.yRot;
			before[i * 3 + 2] = part.zRot;
		}
		float position = living.walkAnimationPos, age = living.ageInTicks;
		try {
			living.walkAnimationPos = position + living.walkAnimationSpeed * SWING_SAMPLE_TICKS;
			living.ageInTicks = age + SWING_SAMPLE_TICKS;
			Compat.setupAnim(model, state);
			// The matrix scales the model; a direction through it has to be brought back to unit length.
			float scale = rootMatrix.transformDirection(new Vector3f(1.0F, 0.0F, 0.0F)).length();
			for (int i = 0; i < pieces.size(); i++) {
				Piece piece = pieces.get(i);
				// Both halves of a limb turn with the limb itself.
				ModelPart part = piece.upper == null ? piece.part : piece.upper.part;
				int k = (piece.upper == null ? i : pieces.indexOf(piece.upper)) * 3;
				Vector3f spin = new Vector3f(part.xRot - before[k], part.yRot - before[k + 1], part.zRot - before[k + 2])
						.mul((float) (TICKS_PER_SECOND / SWING_SAMPLE_TICKS));
				if (spin.lengthSquared() < 1.0E-4F || spin.length() > 40.0F) {
					continue;
				}
				rootMatrix.transformDirection(spin).div(scale);
				Matrix4f limb = piece.upper == null ? piece.matrix : piece.upper.matrix;
				Vector3f pivot = limb.transformPosition(new Vector3f());
				Body body = piece.body;
				double rx = body.x - (ragdoll.camX + pivot.x), ry = body.y - (ragdoll.camY + pivot.y), rz = body.z - (ragdoll.camZ + pivot.z);
				body.wx += spin.x;
				body.wy += spin.y;
				body.wz += spin.z;
				body.vx += spin.y * rz - spin.z * ry;
				body.vy += spin.z * rx - spin.x * rz;
				body.vz += spin.x * ry - spin.y * rx;
			}
		} catch (RuntimeException e) {
			// The pose could not be sampled; the body simply starts without its swing.
		} finally {
			living.walkAnimationPos = position;
			living.ageInTicks = age;
			Compat.setupAnim(model, state);
		}
	}

	/**
	 * Walks the model: every part with a role that can hang from where it is becomes a piece. A piece inside another
	 * piece (a bat's wing inside its body) hangs from that one; anything else hangs from the torso. Parts without a
	 * role are carried by the piece they are in, or at the top level by the torso.
	 *
	 * @param parentSpace the matrix of {@code parent}, as posed
	 * @param container the piece the parts are inside, or null at the top level
	 * @param topLevel whether the parts are not inside any piece, so a part that is not a piece must ride the torso
	 */
	private static void collect(ModelPart root, ModelPart parent, String[] path, Matrix4f parentSpace, Piece container, boolean topLevel,
			List<Piece> pieces, List<String[]> riders) {
		for (Map.Entry<String, ModelPart> child : List.copyOf(((ModelPartAccessor) (Object) parent).frostfleeelib$children().entrySet())) {
			String name = child.getKey();
			ModelPart part = child.getValue();
			if (name.startsWith("frostfleeelib_")) {
				continue;
			}
			String[] childPath = java.util.Arrays.copyOf(path, path.length + 1);
			childPath[path.length] = name;
			JointRole role = roleOf(name);
			Matrix4f matrix = ModelMath.mul(new Matrix4f(parentSpace), part);
			Piece piece = null;
			// A resource pack's model (Entity Model Features): the limb is drawn from the pack's parts, but shaped and
			// shown as the vanilla part at the same place (the pack's own parts can be anywhere, or the vanilla part
			// hidden while they are drawn).
			ModelPart vanilla = vanillaRoot == null ? null : vanillaPart(vanillaRoot, childPath);
			boolean shown = vanilla != null ? vanilla.visible : part.visible;
			// Both arms as one folded piece across the chest (a villager's, a witch's): that is part of the torso. On a
			// joint of its own it swings into the body.
			boolean foldedArms = role == JointRole.ARM && JointNames.sideOf(JointNames.tokens(name)) == com.frostfleee.lib.core.JointPose.Side.CENTER
					&& Math.abs(Rest.of(part).x()) < 0.01F;
			if (role != null && simulated(role) && !foldedArms && shown && allowedIn(container, role)) {
				boolean bends = knees && container == null && (role == JointRole.ARM || role == JointRole.LEG) && vanillaRoot == null;
				float plane = bends ? LimbSplitter.planeOf(part) : Float.NaN;
				LimbSplitter.Split split = Float.isNaN(plane) ? null : LimbSplitter.split(root, part, plane, role == JointRole.LEG);
				// A pack's part is shaped from the cubes the pack draws under it, where the pack puts them (its animations
			// can move a limb's pivot and its cubes: GitHub issue 9); the vanilla part only when the pack draws nothing
			// there (its limb is drawn elsewhere, see drawStandIns).
			ModelPart shape = vanilla == null ? split == null ? part : split.upper() : packDraws(part, name) ? part : vanilla;
			piece = measure(childPath, part, shape, role, matrix, Rest.of(part));
				if (piece != null && vanillaRoot != null) {
					piece.posed = new Rest(part.x, part.y, part.z, part.xRot, part.yRot, part.zRot, part.xScale, part.yScale, part.zScale);
				}
				if (piece != null) {
					piece.parent = container;
					piece.parentSpace = new Matrix4f(parentSpace);
					pieces.add(piece);
					if (split != null) {
						Matrix4f lowerMatrix = ModelMath.mul(new Matrix4f(matrix), Rest.of(split.lower()));
						String[] lowerPath = java.util.Arrays.copyOf(childPath, childPath.length + 1);
						lowerPath[childPath.length] = LimbSplitter.LOWER;
						Piece lower = measure(lowerPath, split.lower(), split.lower(), role, lowerMatrix, Rest.of(split.lower()));
						if (lower != null) {
							piece.splitY = plane;
							lower.upper = piece;
							pieces.add(lower);
						}
					}
				}
			}
			if (piece == null && topLevel) {
				riders.add(childPath);
			}
			// Inside a piece the parts follow it; inside a part that rides the torso, they follow that part.
			collect(root, part, childPath, matrix, piece != null ? piece : container, false, pieces, riders);
		}
	}

	/** The pack's own part for a rod, with its number (EMF_rod12). */
	private static final java.util.regex.Pattern PACK_ROD = java.util.regex.Pattern.compile("EMF_rod_?(\\d+)", java.util.regex.Pattern.CASE_INSENSITIVE);

	/**
	 * A resource pack's blaze (Entity Model Features) can draw all its rods inside one vanilla part and leave the others
	 * empty: Fresh Animations hangs the head and twelve parts named {@code EMF_rod1} to {@code EMF_rod12} in the first
	 * rod, so the whole blaze was one lump, two blocks wide, that never came apart. Each such part is drawn by the rod
	 * with the same place in the count, which gets its shape. Only when some rod draws nothing where it is.
	 */
	private static void packRods(ModelPart root, Matrix4f rootMatrix, List<Piece> pieces) {
		List<Piece> rods = new ArrayList<>();
		boolean empty = false;
		for (Piece piece : pieces) {
			if (piece.role == JointRole.ROD && piece.path.length == 1) {
				rods.add(piece);
				empty |= !draws(piece.part, piece.path[0], java.util.Set.of());
			}
		}
		if (!empty) {
			return;
		}
		java.util.TreeMap<Integer, String[]> drawn = new java.util.TreeMap<>();
		packRods(root, new String[0], drawn);
		rods.sort(java.util.Comparator.comparingInt(rod -> Integer.parseInt("0" + rod.path[0].replaceAll("\\D", ""))));
		java.util.Iterator<String[]> next = drawn.values().iterator();
		for (Piece rod : rods) {
			if (!next.hasNext()) {
				break;
			}
			String[] path = next.next();
			Matrix4f matrix = new Matrix4f(rootMatrix);
			ModelPart part = root;
			for (String name : path) {
				part = ((ModelPartAccessor) (Object) part).frostfleeelib$children().get(name);
				ModelMath.mul(matrix, part);
			}
			float[] box = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
			drawnBounds(part, new Matrix4f(), "", java.util.Set.of(), true, box);
			rod.rod = path;
			rod.rodMatrix = matrix;
			rod.rodCentre = new Vector3f((box[0] + box[3]) / 2.0F, (box[1] + box[4]) / 2.0F, (box[2] + box[5]) / 2.0F);
			rod.rodHalf = new Vector3f(Math.max(box[3] - box[0], 1.0F / 16.0F) / 2.0F, Math.max(box[4] - box[1], 1.0F / 16.0F) / 2.0F, Math.max(box[5] - box[2], 1.0F / 16.0F) / 2.0F);
			shapeFromStandIns(rod, root, rootMatrix, List.<String[]>of(path));
			rod.weight = rod.rodHalf.x * rod.rodHalf.y * rod.rodHalf.z;
		}
	}

	private static void packRods(ModelPart part, String[] path, java.util.TreeMap<Integer, String[]> found) {
		for (var child : ((ModelPartAccessor) (Object) part).frostfleeelib$children().entrySet()) {
			String[] childPath = java.util.Arrays.copyOf(path, path.length + 1);
			childPath[path.length] = child.getKey();
			java.util.regex.Matcher name = PACK_ROD.matcher(child.getKey());
			if (name.matches() && draws(child.getValue(), String.join("/", childPath), java.util.Set.of())) {
				found.putIfAbsent(Integer.parseInt(name.group(1)), childPath);
				continue;
			}
			packRods(child.getValue(), childPath, found);
		}
	}

	/**
	 * A resource pack's model (Entity Model Features) can leave a vanilla part empty and draw that limb somewhere else:
	 * Fresh Animations draws a creeper's, a pig's or a cow's head as {@code EMF_head2} inside the body, so it would stay
	 * glued to the torso while the head's own body moved unseen (GitHub issue 9). For each piece whose part draws
	 * nothing, the pack's parts named after it ({@code EMF_<name>} with any number after it), outside it and drawing
	 * something, are driven by that piece's body instead.
	 */
	private static void drawStandIns(ModelPart root, Matrix4f rootMatrix, List<Piece> pieces, List<PhysicsRagdoll.Link> links, PhysicsRagdoll ragdoll) {
		java.util.Set<String> driven = new java.util.HashSet<>();
		for (PhysicsRagdoll.Link link : links) {
			driven.add(String.join("/", link.path()));
		}
		for (Piece piece : pieces) {
			if (piece.rod != null) {
				driven.add(String.join("/", piece.rod));
			}
		}
		for (int i = 0; i < pieces.size(); i++) {
			Piece piece = pieces.get(i);
			List<String[]> found = new ArrayList<>();
			if (piece.rod != null) {
				found.add(piece.rod);
			} else if (!canStandIn(pieces, i) || draws(find(root, piece.path), String.join("/", piece.path), driven)) {
				continue;
			} else {
				standIns(root, new String[0], piece.path[piece.path.length - 1], piece.path, driven, found);
				keepTorsoDrawn(root, pieces, i, driven, found);
			}
			for (String[] path : found) {
				Matrix4f matrix = new Matrix4f(rootMatrix);
				ModelPart part = root;
				for (String name : path) {
					part = ((ModelPartAccessor) (Object) part).frostfleeelib$children().get(name);
					ModelMath.mul(matrix, part);
				}
				links.add(new PhysicsRagdoll.Link(path, i, offset(piece.body, matrix, ragdoll), Rest.of(part), Float.NaN, false));
				driven.add(String.join("/", path));
				piece.standIns.add(path);
			}
		}
	}

	/**
	 * Leaves out of a limb's stand-ins those inside the torso that are all it draws: one of the two spider models of Fresh
	 * Animations draws its whole body under {@code EMF_head2}, so the head took it all and the torso was drawn nowhere.
	 * There the head stays part of the torso, as the pack draws it.
	 */
	private static void keepTorsoDrawn(ModelPart root, List<Piece> pieces, int index, java.util.Set<String> driven, List<String[]> found) {
		Piece torso = pieces.get(0);
		if (index == 0 || torso.path.length == 0 || found.isEmpty()) {
			return;
		}
		String torsoPath = String.join("/", torso.path);
		if (!draws(find(root, torso.path), torsoPath, driven)) {
			return;
		}
		java.util.Set<String> taken = new java.util.HashSet<>(driven);
		for (String[] path : found) {
			taken.add(String.join("/", path));
		}
		if (!draws(find(root, torso.path), torsoPath, taken)) {
			found.removeIf(path -> startsWithPath(path, torso.path));
		}
	}

	/** Whether the pack may draw this piece elsewhere: any limb, and a torso that is no body (a blaze's is its head). */
	private static boolean canStandIn(List<Piece> pieces, int index) {
		Piece piece = pieces.get(index);
		return piece.path.length > 0 && piece.upper == null && (index > 0 || piece.role != JointRole.BODY);
	}

	/**
	 * The pose of every part of a resource pack's model (named EMF_...) that no body drives, as the pack's animations left
	 * it while building: the game puts every part back to its raw pose before each frame, and EMF's animations are paused
	 * on a body, so PhysicsRagdoll.write puts these back.
	 */
	static List<PhysicsRagdoll.PackPart> packPose(ModelPart root, List<PhysicsRagdoll.Link> links) {
		java.util.Set<String> driven = new java.util.HashSet<>();
		for (PhysicsRagdoll.Link link : links) {
			driven.add(String.join("/", link.path()));
		}
		List<PhysicsRagdoll.PackPart> parts = new ArrayList<>();
		packPose(root, new String[0], driven, parts);
		return parts;
	}

	private static void packPose(ModelPart part, String[] path, java.util.Set<String> driven, List<PhysicsRagdoll.PackPart> parts) {
		for (var child : ((ModelPartAccessor) (Object) part).frostfleeelib$children().entrySet()) {
			String[] childPath = java.util.Arrays.copyOf(path, path.length + 1);
			childPath[path.length] = child.getKey();
			ModelPart sub = child.getValue();
			if (child.getKey().startsWith("EMF_") && !driven.contains(String.join("/", childPath))) {
				parts.add(new PhysicsRagdoll.PackPart(childPath, new float[] {sub.x, sub.y, sub.z, sub.xRot, sub.yRot, sub.zRot, sub.xScale, sub.yScale, sub.zScale},
						sub.visible));
			}
			packPose(sub, childPath, driven, parts);
		}
	}

	/**
	 * A resource pack's model can draw a limb nowhere near its vanilla part, under names that say nothing of it (Fresh
	 * Animations draws a spider's eight legs inside its body, as EMF_foot_rmf and so on, and leaves the vanilla legs
	 * empty). A piece that draws nothing and has no stand-in (see drawStandIns) gets no body: a body nobody sees would
	 * prop the drawn one up or swing about unseen. What the pack draws then rides on the piece it is in.
	 */
	private static void dropUndrawn(ModelPart root, Matrix4f rootMatrix, List<Piece> pieces, List<String[]> riders) {
		java.util.Set<String> paths = new java.util.HashSet<>();
		for (Piece piece : pieces) {
			paths.add(String.join("/", piece.path));
			if (piece.rod != null) {
				paths.add(String.join("/", piece.rod));
			}
		}
		java.util.Set<String> taken = new java.util.HashSet<>(paths);
		java.util.Set<Piece> shaped = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		for (int i = pieces.size() - 1; i >= 0; i--) {
			Piece piece = pieces.get(i);
			if (piece.rod != null || !canStandIn(pieces, i) || draws(find(root, piece.path), String.join("/", piece.path), paths)) {
				continue;
			}
			List<String[]> found = new ArrayList<>();
			standIns(root, new String[0], piece.path[piece.path.length - 1], piece.path, paths, found);
			keepTorsoDrawn(root, pieces, i, paths, found);
			if (!found.isEmpty()) {
				shapeFromStandIns(piece, root, rootMatrix, found);
				shaped.add(piece);
				for (String[] path : found) {
					taken.add(String.join("/", path));
				}
				continue;
			}
			if (i == 0) {
				// What carries the rest stays, drawn or not.
				continue;
			}
			pieces.remove(i);
			for (Piece other : pieces) {
				if (other.parent == piece) {
					other.parent = piece.parent;
				}
				if (other.upper == piece) {
					other.upper = null;
				}
			}
			if (piece.path.length == 1) {
				riders.add(piece.path);
			}
			taken.remove(String.join("/", piece.path));
		}
		for (Piece piece : pieces) {
			if (!shaped.contains(piece)) {
				shapeDrawn(root, piece, taken);
			}
		}
	}

	/**
	 * A pack's piece is shaped like all it draws itself, leaving out the parts other pieces move. Its part can hold more
	 * than its own cubes, or less: one of the crab models of AL's Spiders hangs the body, the head and the legs under
	 * {@code body1}, and measured with its legs the torso's box sat three quarters of a block above the body drawn in
	 * it; the same pack's scorpion hangs its stinger under the second piece of its tail, which was measured without it.
	 */
	private static void shapeDrawn(ModelPart root, Piece torso, java.util.Set<String> taken) {
		if (torso.path.length == 0 || torso.rod != null || torso.upper != null) {
			return;
		}
		String path = String.join("/", torso.path);
		java.util.Set<String> others = new java.util.HashSet<>(taken);
		others.remove(path);
		float[] box = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
		drawnBounds(find(root, torso.path), new Matrix4f(), path, others, true, box);
		if (box[0] > box[3]) {
			return;
		}
		torso.centre.set((box[0] + box[3]) / 2.0F, (box[1] + box[4]) / 2.0F, (box[2] + box[5]) / 2.0F);
		torso.half.set(Math.max(box[3] - box[0], 1.0F / 16.0F) / 2.0F, Math.max(box[4] - box[1], 1.0F / 16.0F) / 2.0F, Math.max(box[5] - box[2], 1.0F / 16.0F) / 2.0F);
		torso.weight = (torso.role == JointRole.BODY ? 1.4 : 1.0) * torso.half.x * torso.half.y * torso.half.z;
		if (torso.weight <= 0.0) {
			torso.weight = 1.0E-4;
		}
	}

	/**
	 * A piece drawn by stand-ins (see drawStandIns) is shaped like them, where they are, not like the vanilla part: a
	 * creeper's head in Fresh Animations sits 7 pixels forward of the vanilla head.
	 */
	private static void shapeFromStandIns(Piece piece, ModelPart root, Matrix4f rootMatrix, List<String[]> found) {
		Matrix4f toPiece = new Matrix4f(piece.matrix).invertAffine();
		float[] box = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
		for (String[] path : found) {
			Matrix4f matrix = new Matrix4f(rootMatrix);
			ModelPart part = root;
			for (String name : path) {
				part = ((ModelPartAccessor) (Object) part).frostfleeelib$children().get(name);
				ModelMath.mul(matrix, part);
			}
			// In the piece's own space, in sixteenths: drawnBounds measures in the space of the matrix it is given.
			drawnBounds(part, new Matrix4f(toPiece).mul(matrix), "", java.util.Set.of(), true, box);
		}
		if (box[0] > box[3]) {
			return;
		}
		piece.centre.set((box[0] + box[3]) / 2.0F, (box[1] + box[4]) / 2.0F, (box[2] + box[5]) / 2.0F);
		piece.half.set(Math.max(box[3] - box[0], 1.0F / 16.0F) / 2.0F, Math.max(box[4] - box[1], 1.0F / 16.0F) / 2.0F, Math.max(box[5] - box[2], 1.0F / 16.0F) / 2.0F);
		piece.weight = (piece.role == JointRole.BODY ? 1.4 : 1.0) * piece.half.x * piece.half.y * piece.half.z;
	}

	private static void standIns(ModelPart part, String[] path, String want, String[] piecePath, java.util.Set<String> driven, List<String[]> found) {
		for (var child : ((ModelPartAccessor) (Object) part).frostfleeelib$children().entrySet()) {
			String[] childPath = java.util.Arrays.copyOf(path, path.length + 1);
			childPath[path.length] = child.getKey();
			if (startsWithPath(childPath, piecePath)) {
				continue;
			}
			String joined = String.join("/", childPath);
			if (child.getKey().startsWith("EMF_") && child.getKey().substring(4).replaceAll("[_0-9]+$", "").equals(want)
					&& !driven.contains(joined) && draws(child.getValue(), joined, driven)) {
				found.add(childPath);
				continue;
			}
			standIns(child.getValue(), childPath, want, piecePath, driven, found);
		}
	}

	private static boolean startsWithPath(String[] path, String[] prefix) {
		if (path.length < prefix.length) {
			return false;
		}
		for (int i = 0; i < prefix.length; i++) {
			if (!path[i].equals(prefix[i])) {
				return false;
			}
		}
		return true;
	}

	/** Whether a part, or anything under it that no link drives, draws a cube. */
	private static boolean draws(ModelPart part, String path, java.util.Set<String> driven) {
		float[] bounds = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
		drawnBounds(part, new Matrix4f(), path, driven, true, bounds);
		return bounds[0] <= bounds[3];
	}

	/**
	 * Test games: pack-model bodies whose drawing does not match their physics, one line each (see checkDrawnShape). The
	 * self-test fails on any.
	 */
	static final List<String> SHAPE_PROBLEMS = new ArrayList<>();

	/**
	 * Test games only, for a resource pack's model: every part that has a physics body of its own must draw something,
	 * and draw it where that body is. Each link's cubes (with everything under it that no other link drives) are measured
	 * as the model is posed for the build; their middle must lie inside the part's physics box, give or take 2 pixels. A
	 * pack that draws a limb under another part (Fresh Animations draws a creeper's and a pig's head inside its body, and
	 * leaves the head part empty) fails it: the limb is glued to that part while its body moves unseen (GitHub issue 9).
	 */
	private static void checkDrawnShape(LivingEntity entity, ModelPart root, List<Piece> pieces, List<PhysicsRagdoll.Link> links, PhysicsRagdoll ragdoll) {
		String id = EntityFilter.idOf(entity.getType()).replace("minecraft:", "");
		java.util.Set<String> driven = new java.util.HashSet<>();
		for (PhysicsRagdoll.Link link : links) {
			driven.add(String.join("/", link.path()));
		}
		for (int index = 0; index < pieces.size(); index++) {
			Piece piece = pieces.get(index);
			if (piece.path.length == 0 || piece.upper != null) {
				continue;
			}
			Body body = piece.body;
			PhysicsRagdoll.Link link = null;
			float[] bounds = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
			// What this body draws: its own part, and for a limb any stand-in it drives too (see drawStandIns); the torso's
			// riders ride along with it and are not measured.
			for (PhysicsRagdoll.Link candidate : links) {
				boolean own = java.util.Arrays.equals(candidate.path(), piece.path);
				if (candidate.hidden() || candidate.body() != index || (index == 0 && !own && !piece.standIns.contains(candidate.path()))) {
					continue;
				}
				if (own) {
					link = candidate;
				}
				Matrix4f matrix = new Matrix4f().translation((float) (body.x - ragdoll.camX), (float) (body.y - ragdoll.camY), (float) (body.z - ragdoll.camZ))
						.rotate(new Quaternionf((float) body.qx, (float) body.qy, (float) body.qz, (float) body.qw)).mul(candidate.offset());
				drawnBounds(find(root, candidate.path()), matrix, String.join("/", candidate.path()), driven, true, bounds);
			}
			if (link == null) {
				continue;
			}
			String name = id + " " + String.join("/", link.path());
			if (bounds[0] > bounds[3]) {
				SHAPE_PROBLEMS.add(name + " draws nothing");
				continue;
			}
			// The middle of what is drawn, in the body's own frame.
			Vector3f middle = new Vector3f((bounds[0] + bounds[3]) / 2.0F + (float) (ragdoll.camX - body.x), (bounds[1] + bounds[4]) / 2.0F + (float) (ragdoll.camY - body.y),
					(bounds[2] + bounds[5]) / 2.0F + (float) (ragdoll.camZ - body.z));
			new Quaternionf((float) -body.qx, (float) -body.qy, (float) -body.qz, (float) body.qw).transform(middle);
			float slack = 2.0F / 16.0F;
			if (Math.abs(middle.x) > body.hx + slack || Math.abs(middle.y) > body.hy + slack || Math.abs(middle.z) > body.hz + slack) {
				SHAPE_PROBLEMS.add(String.format(java.util.Locale.ROOT, "%s drawn %.2f %.2f %.2f from its body (half %.2f %.2f %.2f)", name, middle.x, middle.y, middle.z,
						body.hx, body.hy, body.hz));
			}
		}
	}

	/** Grows the bounds (camera-relative world space) by a part's visible cubes and those under it that no other link drives. */
	private static void drawnBounds(ModelPart part, Matrix4f matrix, String path, java.util.Set<String> driven, boolean top, float[] bounds) {
		if (!part.visible || (!top && driven.contains(path))) {
			return;
		}
		if (!part.skipDraw) {
			Vector3f corner = new Vector3f();
			for (ModelPart.Cube cube : ((ModelPartAccessor) (Object) part).frostfleeelib$cubes()) {
				// Where its faces really are: a pack's cube (EMF) can be drawn mirrored from its min and max.
				float[] box = BodyOutline.drawnBox(cube);
				for (int i = 0; i < 8; i++) {
					matrix.transformPosition(corner.set(box[(i & 1) == 0 ? 0 : 3] / 16.0F, box[(i & 2) == 0 ? 1 : 4] / 16.0F, box[(i & 4) == 0 ? 2 : 5] / 16.0F));
					bounds[0] = Math.min(bounds[0], corner.x);
					bounds[1] = Math.min(bounds[1], corner.y);
					bounds[2] = Math.min(bounds[2], corner.z);
					bounds[3] = Math.max(bounds[3], corner.x);
					bounds[4] = Math.max(bounds[4], corner.y);
					bounds[5] = Math.max(bounds[5], corner.z);
				}
			}
		}
		for (var child : ((ModelPartAccessor) (Object) part).frostfleeelib$children().entrySet()) {
			drawnBounds(child.getValue(), ModelMath.mul(new Matrix4f(matrix), child.getValue()), path + "/" + child.getKey(), driven, false, bounds);
		}
	}

	/** Kinds whose pack model is logged once per test game (see logPackBuild). */
	private static final java.util.Set<String> PACK_LOGGED = new java.util.HashSet<>();

	/**
	 * Test games only: how a resource pack's model (Entity Model Features) was made into a body, once per kind: the pack's
	 * part tree, the vanilla tree behind it, and each piece (role, the piece it hangs from, its size and where it is).
	 */
	private static void logPackBuild(LivingEntity entity, ModelPart root, List<Piece> pieces, List<String[]> riders) {
		String id = EntityFilter.idOf(entity.getType()).replace("minecraft:", "");
		if (!PACK_LOGGED.add(id)) {
			return;
		}
		StringBuilder out = new StringBuilder("[pack model] ").append(id).append(" pack tree:");
		tree(root, "", out);
		out.append(" | vanilla tree:");
		tree(vanillaRoot, "", out);
		out.append(" | pieces:");
		for (Piece piece : pieces) {
			Body b = piece.body;
			out.append(String.format(java.util.Locale.ROOT, " [%s %s from %s, half %.2f %.2f %.2f, at %.2f %.2f %.2f]", String.join("/", piece.path), piece.role,
					piece.upper != null ? "upper" : piece.parent != null ? String.join("/", piece.parent.path) : "torso",
					b.hx, b.hy, b.hz, b.x - entity.getX(), b.y - entity.getY(), b.z - entity.getZ()));
		}
		out.append(" | riders:");
		for (String[] path : riders) {
			out.append(' ').append(String.join("/", path));
		}
		RagdollClient.LOGGER.info(out.toString());
	}

	private static void tree(ModelPart part, String name, StringBuilder out) {
		var children = ((ModelPartAccessor) (Object) part).frostfleeelib$children();
		out.append(String.format(java.util.Locale.ROOT, " %s(%s%d cubes, pivot %.1f %.1f %.1f, rot %.2f %.2f %.2f", name.isEmpty() ? "root" : name,
				part.visible ? "" : "hidden, ", ((ModelPartAccessor) (Object) part).frostfleeelib$cubes().size(), part.x, part.y, part.z, part.xRot, part.yRot, part.zRot));
		if (!children.isEmpty()) {
			out.append(";");
			for (var child : children.entrySet()) {
				tree(child.getValue(), child.getKey(), out);
			}
		}
		out.append(")");
	}

	/** Whether a pack's part draws any cube of its own (not counting the stand-ins for other parts in it). */
	private static boolean packDraws(ModelPart part, String own) {
		float[] box = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
		packParts(part, new Matrix4f(), box, own);
		return box[0] <= box[3];
	}

	/**
	 * Whether a pack part is the stand-in for another vanilla part (EMF_head2 in a creeper's body, see drawStandIns): it is
	 * drawn by that part's body, so it is no part of this one's shape.
	 */
	private static boolean standsInForAnother(String name, String own) {
		String base = name.substring(4).replaceAll("[_0-9]+$", "");
		return !base.equals(own) && vanillaRoot != null && ((ModelPartAccessor) (Object) vanillaRoot).frostfleeelib$children().containsKey(base);
	}

	/** The vanilla parts behind a resource pack's model being built (see EmfCompat), or null. Building runs on one thread. */
	private static ModelPart vanillaRoot;

	private static ModelPart vanillaPart(ModelPart root, String[] path) {
		ModelPart part = root;
		for (String name : path) {
			part = ((ModelPartAccessor) (Object) part).frostfleeelib$children().get(name);
			if (part == null) {
				return null;
			}
		}
		return part;
	}

	/** Whether the body being built gets knees and elbows. Building runs on one thread. */
	private static boolean knees;

	/** Whether the model being built is a shulker's. Building runs on one thread. */
	private static boolean shellModel;

	/**
	 * The part's role. Parts named after the body with a number ({@code body0}, a spider's) count as bodies too, and
	 * a shulker is a single box (see shellModel).
	 */
	private static JointRole roleOf(String name) {
		if (shellModel) {
			// A shulker is one rigid box around its whole shell, lid and head: the shell collides as the full cube it
			// is, on every side, and the head stays tucked inside it as it tumbles.
			return null;
		}
		JointRole role = JointNames.roleOf(JointNames.tokens(name));
		if (role == null && name.matches("(body|torso)\\d+")) {
			return JointRole.BODY;
		}
		if (role == JointRole.ROD && name.startsWith("EMF_") && !PACK_ROD.matcher(name).matches()) {
			// "part" and a number is a rod only in the game's own blaze: in a pack it is any part (the arrows in the quiver of
			// Fresh Animations' skeleton are EMF_arrow_part1 to 7, and each got a body and fell out on its own).
			return null;
		}
		return role;
	}

	private static boolean simulated(JointRole role) {
		return switch (role) {
			case BODY, HEAD, NECK, ARM, LEG, FRONT_LEG, HIND_LEG, MID_LEG, WING, TAIL, TAIL_SEGMENT, TENTACLE, FIN, ROD -> true;
			default -> false;
		};
	}

	/**
	 * Which pieces can hang inside which: anything inside a body, a head on a neck, and chains of the same kind
	 * (a bat's wing tip on its wing, a tail's segments). Anything else inside a piece just rides on it.
	 */
	private static boolean allowedIn(Piece container, JointRole role) {
		if (container == null) {
			return true;
		}
		return switch (container.role) {
			case BODY -> role != JointRole.BODY;
			case NECK -> role == JointRole.HEAD;
			case WING -> role == JointRole.WING;
			case TAIL, TAIL_SEGMENT -> role == JointRole.TAIL || role == JointRole.TAIL_SEGMENT || role == JointRole.FIN;
			case TENTACLE -> role == JointRole.TENTACLE;
			case FIN -> role == JointRole.FIN;
			default -> false;
		};
	}

	/**
	 * The body part a piece beside the torso hangs from: the torso, or another body part when the piece is attached
	 * nearer to that one (a snow golem's head sits on its upper body, not on the big lower one).
	 */
	private static Piece nearestBody(List<Piece> pieces, Piece piece) {
		Piece torso = pieces.getFirst();
		if (piece.role == JointRole.BODY) {
			return torso;
		}
		Vector3f pivot = piece.matrix.transformPosition(new Vector3f());
		Piece nearest = torso;
		float best = Float.MAX_VALUE;
		for (Piece other : pieces) {
			if (other.role != JointRole.BODY || other.upper != null || other.parent != null && other != torso) {
				continue;
			}
			float distance = other.matrix.transformPosition(other.centre, new Vector3f()).distance(pivot);
			if (distance < best) {
				best = distance;
				nearest = other;
			}
		}
		return nearest;
	}

	/** One piece around every cube in the model, for a model whose parts have no roles. */
	private static Piece lump(ModelPart root, Matrix4f rootMatrix) {
		float[] bounds = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
		for (ModelPart child : ((ModelPartAccessor) (Object) root).frostfleeelib$children().values()) {
			extend(child, ModelMath.mul(new Matrix4f(), child), bounds);
		}
		if (bounds[0] > bounds[3]) {
			return null;
		}
		Piece piece = new Piece();
		piece.path = new String[0];
		piece.part = root;
		piece.role = JointRole.BODY;
		piece.matrix = new Matrix4f(rootMatrix);
		piece.parentSpace = new Matrix4f(rootMatrix);
		piece.rest = Rest.ZERO;
		piece.centre.set((bounds[0] + bounds[3]) / 2.0F, (bounds[1] + bounds[4]) / 2.0F, (bounds[2] + bounds[5]) / 2.0F);
		piece.half.set((bounds[3] - bounds[0]) / 2.0F, (bounds[4] - bounds[1]) / 2.0F, (bounds[5] - bounds[2]) / 2.0F);
		piece.weight = piece.half.x * piece.half.y * piece.half.z;
		return piece.weight > 0.0 ? piece : null;
	}

	/** Grows the bounds (in the model root's space, in sixteenths) around a part's cubes and its children's. */
	private static void extend(ModelPart part, Matrix4f matrix, float[] bounds) {
		if (!part.visible) {
			return;
		}
		Vector3f corner = new Vector3f();
		for (ModelPart.Cube cube : ((ModelPartAccessor) (Object) part).frostfleeelib$cubes()) {
			for (int i = 0; i < 8; i++) {
				matrix.transformPosition(corner.set(((i & 1) == 0 ? cube.minX : cube.maxX) / 16.0F, ((i & 2) == 0 ? cube.minY : cube.maxY) / 16.0F,
						((i & 4) == 0 ? cube.minZ : cube.maxZ) / 16.0F));
				bounds[0] = Math.min(bounds[0], corner.x);
				bounds[1] = Math.min(bounds[1], corner.y);
				bounds[2] = Math.min(bounds[2], corner.z);
				bounds[3] = Math.max(bounds[3], corner.x);
				bounds[4] = Math.max(bounds[4], corner.y);
				bounds[5] = Math.max(bounds[5], corner.z);
			}
		}
		for (ModelPart child : ((ModelPartAccessor) (Object) part).frostfleeelib$children().values()) {
			extend(child, ModelMath.mul(new Matrix4f(matrix), child), bounds);
		}
	}

	private static ModelPart find(ModelPart root, String[] path) {
		ModelPart part = root;
		for (String name : path) {
			part = ((ModelPartAccessor) (Object) part).frostfleeelib$children().get(name);
		}
		return part;
	}

	/** Measures the cubes of {@code shape} (the part itself, or the half of it that stands in for it). */
	private static Piece measure(String[] path, ModelPart part, ModelPart shape, JointRole role, Matrix4f matrix, Rest rest) {
		float[] box = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
		for (ModelPart.Cube cube : ((ModelPartAccessor) (Object) shape).frostfleeelib$cubes()) {
			grow(box, cube.minX, cube.minY, cube.minZ);
			grow(box, cube.maxX, cube.maxY, cube.maxZ);
		}
		if (box[0] > box[3]) {
			// A resource pack's model (Entity Model Features) keeps the vanilla part empty and hangs its own parts,
			// named EMF_..., under it: the limb's shape is theirs, where they sit under it.
			packParts(shape, new Matrix4f(), box, path.length == 0 ? "" : path[path.length - 1]);
		}
		if (box[0] > box[3]) {
			return null;
		}
		float minX = box[0], minY = box[1], minZ = box[2], maxX = box[3], maxY = box[4], maxZ = box[5];
		Piece piece = new Piece();
		piece.path = path;
		piece.part = part;
		piece.role = role;
		piece.matrix = matrix;
		piece.rest = rest;
		// Parts smaller than this many pixels every way (a parrot's feet) just ride on what they are attached to.
		if (Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ)) < MIN_PIECE_PIXELS) {
			return null;
		}
		// Cube corners are in pixels; the matrix works in sixteenths. A flat part (a fin, a wing) is given a little
		// thickness, so it has a box to collide with and some weight.
		piece.centre.set((minX + maxX) / 32.0F, (minY + maxY) / 32.0F, (minZ + maxZ) / 32.0F);
		piece.half.set(Math.max(maxX - minX, 1.0F) / 32.0F, Math.max(maxY - minY, 1.0F) / 32.0F, Math.max(maxZ - minZ, 1.0F) / 32.0F);
		// Torsos are denser than limbs, so the body turns about its middle rather than about its feet.
		double density = role == JointRole.BODY ? 1.4 : 1.0;
		piece.weight = density * piece.half.x * piece.half.y * piece.half.z;
		return piece.weight > 0.0 ? piece : null;
	}

	private static void grow(float[] box, float x, float y, float z) {
		box[0] = Math.min(box[0], x);
		box[1] = Math.min(box[1], y);
		box[2] = Math.min(box[2], z);
		box[3] = Math.max(box[3], x);
		box[4] = Math.max(box[4], y);
		box[5] = Math.max(box[5], z);
	}

	/** Grows the box (in the part's pixels) by the visible cubes of the resource pack parts under the part. */
	private static void packParts(ModelPart part, Matrix4f toPart, float[] box, String own) {
		for (var child : ((ModelPartAccessor) (Object) part).frostfleeelib$children().entrySet()) {
			ModelPart sub = child.getValue();
			String name = child.getKey();
			boolean pack = name.startsWith("EMF_");
			// A vanilla sub-part counts too (an enderman's pack draws its head under the vanilla hat), unless it is a
			// piece of its own; the pack's stand-in for another part does not.
			JointRole role = pack ? null : roleOf(name);
			if (!sub.visible || (pack && standsInForAnother(name, own)) || (role != null && simulated(role))) {
				continue;
			}
			Matrix4f m = ModelMath.mul(new Matrix4f(toPart), sub);
			Vector3f corner = new Vector3f();
			for (ModelPart.Cube cube : sub.skipDraw ? List.<ModelPart.Cube>of() : ((ModelPartAccessor) (Object) sub).frostfleeelib$cubes()) {
				float[] drawn = BodyOutline.drawnBox(cube);
				for (int i = 0; i < 8; i++) {
					corner.set(drawn[(i & 1) == 0 ? 0 : 3], drawn[(i & 2) == 0 ? 1 : 4], drawn[(i & 4) == 0 ? 2 : 5]).div(16.0F);
					m.transformPosition(corner).mul(16.0F);
					grow(box, corner.x, corner.y, corner.z);
				}
			}
			packParts(sub, m, box, own);
		}
	}

	private static Body body(Piece piece, double mass, PhysicsRagdoll ragdoll, Vec3 velocity) {
		Matrix4f m = piece.rod != null ? piece.rodMatrix : piece.matrix;
		Vector3f pieceHalf = piece.rod != null ? piece.rodHalf : piece.half;
		Vector3f centre = m.transformPosition(piece.rod != null ? piece.rodCentre : piece.centre, new Vector3f());
		Quaternionf rotation = m.getNormalizedRotation(new Quaternionf());
		// The matrix scales the model (babies, giants); each axis of the box is scaled the same way.
		double sx = Math.sqrt(m.m00() * m.m00() + m.m01() * m.m01() + m.m02() * m.m02());
		double sy = Math.sqrt(m.m10() * m.m10() + m.m11() * m.m11() + m.m12() * m.m12());
		double sz = Math.sqrt(m.m20() * m.m20() + m.m21() * m.m21() + m.m22() * m.m22());
		Body body = new Body()
				.box(Math.max(0.01, pieceHalf.x * sx), Math.max(0.01, pieceHalf.y * sy), Math.max(0.01, pieceHalf.z * sz), Math.max(0.05, mass))
				.position(ragdoll.camX + centre.x, ragdoll.camY + centre.y, ragdoll.camZ + centre.z)
				.rotation(rotation.x, rotation.y, rotation.z, rotation.w)
				.velocity(velocity.x, velocity.y, velocity.z);
		// Stiff arms and legs must not grip the ground, or a body ends up propped on them like a table; with little
		// grip they slide out from under it and it settles flat.
		body.friction = piece.role == JointRole.ARM || piece.role.isLeg() || piece.role == JointRole.TENTACLE ? 0.25 : 0.7;
		// Limbs and heads bounce a little when they slap the ground; the heavy torso just thuds.
		body.restitution = piece.role == JointRole.BODY ? 0.03 : 0.12;
		// The game slows everything in the air by 2% a tick; the same here keeps falls looking like the game's.
		body.linearDrag = 0.4;
		body.angularDrag = 0.4;
		if (piece.role == JointRole.WING || piece.role == JointRole.FIN) {
			// Wings and fins are light and flat: the air holds them back, so they trail and flutter as the body falls.
			body.linearDrag = 4.0;
			body.angularDrag = 3.0;
		}
		return body;
	}

	/** The part's space as seen from its body, so that body pose × offset reproduces the part's matrix. */
	private static Matrix4f offset(Body body, Matrix4f partMatrix, PhysicsRagdoll ragdoll) {
		return new Matrix4f()
				.rotation(new Quaternionf((float) -body.qx, (float) -body.qy, (float) -body.qz, (float) body.qw))
				.translate((float) (ragdoll.camX - body.x), (float) (ragdoll.camY - body.y), (float) (ragdoll.camZ - body.z))
				.mul(partMatrix);
	}

	/**
	 * The ball joint that hangs a piece from the piece it is attached to, at its own pivot: a head, an arm or a leg
	 * from the torso, a wing from a bat's body, a tentacle from a squid's.
	 */
	private static Joint socket(Piece from, Piece piece, PhysicsRagdoll ragdoll) {
		Matrix4f now = piece.matrix;
		// Where this part would be if it hung at rest from the piece it hangs from, as that piece is now. A resource
		// pack's model rests as its animations put it together, not in the game's own pose: Fresh Animations' cow has no
		// quarter turn in its body and its legs' pivots 12 pixels lower, and from the game's pose every joint of it was
		// set a quarter turn off, its legs already at their stops.
		Rest fromRest = from.posed != null ? from.posed : from.rest, pieceRest = piece.posed != null ? piece.posed : piece.rest;
		Matrix4f rest;
		if (piece.parent == from) {
			rest = new Matrix4f(piece.parentSpace);
		} else {
			rest = new Matrix4f(from.matrix).mul(ModelMath.mul(new Matrix4f(), fromRest).invertAffine())
					.mul(new Matrix4f(from.parentSpace).invertAffine()).mul(piece.parentSpace);
		}
		ModelMath.mul(rest, pieceRest);

		// The joint is at the part's pivot, and the limb's own direction runs from there to the middle of its cubes.
		Vector3f pivot = new Vector3f();
		if (piece.posed != null) {
			pivot = nearEnd(from, piece, ragdoll);
		}
		Vector3f anchor = now.transformPosition(new Vector3f(pivot));
		Vector3f along = new Vector3f(piece.centre).sub(pivot);
		if (along.lengthSquared() < 1.0E-4F) {
			along.set(0.0F, 1.0F, 0.0F);
		}
		Vector3f restTwist = rest.transformDirection(along, new Vector3f()).normalize();
		Vector3f restRef = rest.transformDirection(new Vector3f(1.0F, 0.0F, 0.0F)).normalize();
		Vector3f twist = now.transformDirection(along, new Vector3f()).normalize();
		Vector3f ref = now.transformDirection(new Vector3f(1.0F, 0.0F, 0.0F)).normalize();
		Joint joint = Joint.ball(from.body, piece.body, ragdoll.camX + anchor.x, ragdoll.camY + anchor.y, ragdoll.camZ + anchor.z,
				restTwist.x, restTwist.y, restTwist.z, restRef.x, restRef.y, restRef.z, twist.x, twist.y, twist.z, ref.x, ref.y, ref.z);
		limit(joint, piece, along);
		return joint;
	}

	/**
	 * Where a resource pack's limb joins the body, in its own space: its pivot, unless that is at the far end of the limb.
	 * Fresh Animations pivots a cow's legs at the hoof, so the hip was three quarters of a block under the body and
	 * pinned it up off the ground when it lay down (a cow lay propped on its legs, which pushed at their stops and shook
	 * for ever). There the joint is at the end of the limb nearer the body, the middle of that face.
	 */
	private static Vector3f nearEnd(Piece from, Piece piece, PhysicsRagdoll ragdoll) {
		Vector3f pivot = new Vector3f();
		boolean limb = switch (piece.role) {
			case ARM, LEG, FRONT_LEG, HIND_LEG, MID_LEG -> true;
			default -> false;
		};
		if (!limb) {
			return pivot;
		}
		// The limb's length runs along its longest side.
		Vector3f axis = piece.half.y >= piece.half.x && piece.half.y >= piece.half.z ? new Vector3f(0.0F, piece.half.y, 0.0F)
				: piece.half.x >= piece.half.z ? new Vector3f(piece.half.x, 0.0F, 0.0F) : new Vector3f(0.0F, 0.0F, piece.half.z);
		Vector3f endA = new Vector3f(piece.centre).add(axis), endB = new Vector3f(piece.centre).sub(axis);
		Vector3f body = new Vector3f((float) (from.body.x - ragdoll.camX), (float) (from.body.y - ragdoll.camY), (float) (from.body.z - ragdoll.camZ));
		Vector3f near = piece.matrix.transformPosition(new Vector3f(endA)).distanceSquared(body) <= piece.matrix.transformPosition(new Vector3f(endB)).distanceSquared(body) ? endA : endB;
		Vector3f far = near == endA ? endB : endA;
		// A pivot already nearer the body's end than the far one is where the pack means the joint to be.
		return pivot.distanceSquared(near) <= pivot.distanceSquared(far) ? pivot : near;
	}

	/**
	 * How far each kind of part can turn. Swing 1 is about the part's own X axis, where negative is forward for a
	 * hanging limb; swing 2 is sideways, positive towards the model's +X (inward for parts on the -X side). Limbs
	 * that stick out sideways (a spider's legs, a bee's) get the same reach every way, since for them those axes mean
	 * something else.
	 */
	private static void limit(Joint joint, Piece piece, Vector3f along) {
		boolean hanging = Math.abs(along.y) > 0.7F * along.length();
		float side = piece.rest.x();
		boolean minusSide = side < -0.01F, plusSide = side > 0.01F;
		switch (piece.role) {
			case HEAD -> joint.swing(rad(-50), rad(50), rad(-30), rad(30)).twist(rad(-70), rad(70)).damping(5.0);
			case NECK -> joint.swing(rad(-40), rad(40), rad(-30), rad(30)).twist(rad(-40), rad(40)).damping(5.0);
			case ARM -> {
				if (!hanging) {
					joint.swing(rad(-90), rad(90), rad(-90), rad(90)).twist(rad(-60), rad(60)).damping(3.0);
				} else if (!minusSide && !plusSide) {
					// One part for both arms (a villager's, folded): it can only swing as a whole.
					joint.swing(rad(-90), rad(40), rad(-20), rad(20)).twist(rad(-20), rad(20)).damping(4.0);
				} else {
					joint.swing(rad(-150), rad(60), minusSide ? rad(-150) : rad(-25), minusSide ? rad(25) : rad(150)).twist(rad(-80), rad(80)).damping(3.0);
				}
			}
			case LEG, FRONT_LEG, HIND_LEG, MID_LEG -> {
				if (!hanging) {
					joint.swing(rad(-55), rad(55), rad(-55), rad(55)).twist(rad(-25), rad(25)).damping(2.5);
				} else if (piece.role == JointRole.LEG) {
					joint.swing(rad(-120), rad(20), minusSide ? rad(-45) : rad(-15), minusSide ? rad(15) : rad(45)).twist(rad(-30), rad(30)).damping(3.0);
				} else {
					// Four-legged: the legs swing far forward and back, little to the side.
					joint.swing(rad(-80), rad(80), minusSide ? rad(-30) : rad(-10), minusSide ? rad(10) : rad(30)).twist(rad(-20), rad(20)).damping(3.0);
				}
			}
			case WING -> joint.swing(rad(-150), rad(150), rad(-150), rad(150)).twist(rad(-70), rad(70)).damping(1.0);
			case TAIL, TAIL_SEGMENT, TENTACLE -> joint.swing(rad(-70), rad(70), rad(-70), rad(70)).twist(rad(-30), rad(30)).damping(2.0);
			case FIN -> joint.swing(rad(-50), rad(50), rad(-50), rad(50)).twist(rad(-20), rad(20)).damping(1.5);
			default -> joint.swing(rad(-30), rad(30), rad(-30), rad(30)).twist(rad(-20), rad(20)).damping(5.0);
		}
	}

	/**
	 * On 1.21 and 1.21.1 the second skin of a humanoid (a hat, sleeves, a jacket, trouser legs) is not inside the part it
	 * covers but beside it, and the game copies that part's pose onto it. On a body it follows the same simulated parts,
	 * halves of a bent limb included.
	 *
	 * @return false when the name is no such part, or the part it covers is not on this body
	 */
	private static boolean followsItsOwner(List<PhysicsRagdoll.Link> links, String name) {
		String owner = SECOND_SKIN.get(name);
		if (owner == null) {
			return false;
		}
		boolean found = false;
		for (PhysicsRagdoll.Link link : List.copyOf(links)) {
			String[] path = link.path();
			boolean whole = path.length == 1, lowerHalf = path.length == 2 && path[1].equals(LimbSplitter.LOWER);
			if (path[0].equals(owner) && (whole || lowerHalf)) {
				String[] own = path.clone();
				own[0] = name;
				links.add(new PhysicsRagdoll.Link(own, link.body(), link.offset(), link.rest(), link.splitY(), false));
				found = true;
			}
		}
		return found;
	}

	private static final Map<String, String> SECOND_SKIN = Map.of("hat", "head", "jacket", "body", "left_sleeve", "left_arm", "right_sleeve", "right_arm",
			"left_pants", "left_leg", "right_pants", "right_leg");

	/** The knee or elbow between the two halves of a limb: it turns about the limb's own X axis, one way only. */
	private static Joint hinge(Piece upper, Piece lower, PhysicsRagdoll ragdoll) {
		Vector3f anchor = lower.matrix.transformPosition(new Vector3f());
		Vector3f axis = upper.matrix.transformDirection(new Vector3f(1.0F, 0.0F, 0.0F)).normalize();
		Joint joint = Joint.hinge(upper.body, lower.body, ragdoll.camX + anchor.x, ragdoll.camY + anchor.y, ragdoll.camZ + anchor.z, axis.x, axis.y, axis.z);
		// About the model's X axis a positive turn carries a hanging part backward: a knee folds the shin back, an
		// elbow lifts the forearm forward.
		if (lower.role == JointRole.LEG) {
			joint.limits(0.0, com.frostfleee.lib.core.LimbBend.MAX_RADIANS);
		} else {
			joint.limits(-com.frostfleee.lib.core.LimbBend.MAX_RADIANS, 0.0);
		}
		return joint.damping(3.0);
	}

	/**
	 * The speed the mob was really moving at, in blocks per second: how far it went in the last tick. The knockback
	 * of the killing blow is not in here; {@link DeathBlow} adds that, on the part that was hit.
	 */
	private static Vec3 velocityOf(LivingEntity entity) {
		Vec3 moved = entity.position().subtract(entity.xo, entity.yo, entity.zo).scale(TICKS_PER_SECOND);
		// Your own player is moved by your client the moment it is hit, not later by the server as mobs are, so its
		// last tick already holds the killing blow's knockback, which DeathBlow adds as well. Only a fall is kept.
		if (entity == net.minecraft.client.Minecraft.getInstance().player && entity.getLastDamageSource() != null
				&& entity.getLastDamageSource().getSourcePosition() != null) {
			moved = new Vec3(0.0, Math.min(0.0, moved.y), 0.0);
		}
		double speed = moved.length();
		return speed > MAX_CARRIED_SPEED ? moved.scale(MAX_CARRIED_SPEED / speed) : moved;
	}

	private static double rad(double degrees) {
		return Math.toRadians(degrees);
	}
}
