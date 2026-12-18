package com.frostfleee.lib.client;

import com.frostfleee.lib.net.RagdollMessages;
import com.frostfleee.lib.physics.Body;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Holding and pushing bodies with the mouse (Body Interactions). Looking at a body within the player's reach for mobs
 * (their entity interaction range, with whatever attributes, weapons or mods change it) outlines it; holding the left
 * mouse button holds it by the part looked at (it hangs in front of the player as they walk, and drops when the button
 * is let go), the scroll wheel moves a held body closer (down to one block) or further (up to that reach) instead of
 * changing the hotbar slot, and the right mouse button shoves it the way the player looks, dropping it if it is held.
 * The held body stays outlined wherever the camera looks. A push swings the player's arm, which the game shows every
 * player. With the guide on, the controls are listed by the crosshair.
 *
 * <p>Two kinds of body can be handled. A body this client runs (a death body of Ragdoll Deaths) is held and pushed here,
 * and only this player sees it move; it needs the death ragdolls on and their Body Interactions setting. A body the
 * server runs (Ragdoll Stuff) is held and pushed by the server, which every player sees: the mod that talks to the
 * server sets {@link #server}, and the server decides whether it allows it. One player holds such a body at a time;
 * of one that came apart, each piece.
 */
public final class BodyHandling {
	/** Sends a message to the server, for the bodies it runs; set by the mod whose server runs bodies, else null. */
	public static Consumer<byte[]> server;
	/** Whether the guide is shown for the bodies the server runs; set by the mod whose server runs bodies (its own setting). */
	public static java.util.function.BooleanSupplier serverGuide = () -> true;
	/**
	 * A control listed first in the guide while looking at a body the server runs, not holding one: given the body's id,
	 * {key, action}, or null for none. Set by the mod whose server runs bodies (Ragdoll Stuff's Loot on a player's corpse).
	 */
	public static java.util.function.IntFunction<Component[]> serverExtra = id -> null;

	/** How far the body held stays in front of the eyes, at least, in blocks; at most it is the player's reach. */
	static final double HOLD_MIN = 1.0;
	/** How far one notch of the scroll wheel moves a held body, in blocks. */
	static final double SCROLL_STEP = 0.5;
	/** A held part this much further than the player's reach (they walked away from where it is caught) is dropped. */
	private static final double DROP_SLACK = 2.0;
	private static final int WHITE = 0xFFFFFFFF, RED = 0xFFFF4040;

	/** The body looked at: its entity id, or -1; the part (the server's index for a server body); how far along the look. */
	private static int targetId = -1, targetPart = -1;
	private static boolean targetRemote, targetTaken;
	private static PhysicsRagdoll targetLocal;
	private static double targetDistance;
	/** The body held: its entity id, or -1. A body this client runs is held here, by this part, at this distance. */
	private static int heldId = -1;
	private static boolean heldRemote;
	/**
	 * Whether this player may hold the body the server runs with this id: the mod that runs it may forbid some (Ragdoll
	 * Stuff: other players' corpses, with Carry Others' Corpses off). A body that may not be held shows no Hold control,
	 * and pressing the attack button on it does nothing.
	 */
	public static java.util.function.IntPredicate serverHoldable = id -> true;
	private static PhysicsRagdoll heldLocal;
	private static int heldPart;
	private static double holdDistance;
	/** For the self-test: how many times a body this client runs was held, pushed, pushed while held, and scrolled. */
	static int localHolds, localPushes, pushDrops, scrolls;
	/** For the self-test: how many pushes swung the arm. */
	static int swings;

	private BodyHandling() {
	}

	/** The player's reach for mobs, which a body can be held and pushed from. */
	static double reach(LocalPlayer player) {
		double reach = player.entityInteractionRange();
		return Double.isFinite(reach) && reach > HOLD_MIN ? reach : HOLD_MIN;
	}

	/** Whether the bodies this client runs may be held and pushed. */
	private static boolean localAllowed() {
		return ConfigStore.enabled() && ConfigStore.get().bodyInteractions;
	}

	/** Once a tick, before the physics: what is looked at, and whether the body held is let go. */
	static void tick() {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;
		if (player == null) {
			reset();
			return;
		}
		if (heldId >= 0 && !stillHeld(minecraft, player)) {
			drop();
		}
		targetId = targetPart = -1;
		targetRemote = targetTaken = false;
		targetLocal = null;
		boolean limp = RemoteRagdolls.isLimp(player.getId());
		if (heldId >= 0) {
			targetId = heldId;
			// The reach can shrink while holding (another weapon in hand): the body comes in to it.
			double most = reach(player);
			if (holdDistance > most) {
				setHoldDistance(most);
			}
		} else if (!limp && !player.isSpectator() && player.isAlive() && Compat.screen() == null) {
			aim(minecraft, player);
		}
		// Only the part aimed at (or held) and what is still joined to it: a part that came off is a thing of its own.
		if (heldId >= 0) {
			BodyOutline.set(heldId, heldPart, heldRemote, WHITE);
		} else {
			BodyOutline.set(targetId, targetPart, targetRemote, targetTaken ? RED : WHITE);
		}
	}

	private static boolean stillHeld(Minecraft minecraft, LocalPlayer player) {
		if (!minecraft.options.keyAttack.isDown() || !player.isAlive() || Compat.screen() != null) {
			return false;
		}
		if (heldRemote) {
			RemoteRagdolls.Remote held = RemoteRagdolls.of(heldId);
			return held != null && !held.ended() && (held.holderOf(heldPart) < 0 || held.holderOf(heldPart) == player.getId())
					&& !held.partGone(heldPart);
		}
		PhysicsRagdoll ragdoll = heldLocal;
		if (ragdoll == null || !localAllowed() || ragdoll.failed || ragdoll.island.failed || ragdoll.remote != null
				|| !PhysicsHost.INSTANCE.ragdolls().contains(ragdoll)) {
			return false;
		}
		Body part = ragdoll.bodies[heldPart];
		if (part.gone) {
			return false;
		}
		double drop = Math.max(8.0, reach(player) + DROP_SLACK);
		return player.getEyePosition().distanceToSqr(part.x, part.y, part.z) < drop * drop;
	}

	/**
	 * The nearest part of a body the look passes through, within the player's reach for mobs, not behind a block or a
	 * living thing, and never the player's own body.
	 */
	private static void aim(Minecraft minecraft, LocalPlayer player) {
		double reach = reach(player);
		Vec3 eye = player.getEyePosition();
		Vec3 look = player.getLookAngle();
		double limit = reach;
		// A block in the way hides the body behind it; a living mob in front of it is hit, not the body.
		HitResult block = player.pick(reach, 1.0F, false);
		if (block.getType() == HitResult.Type.BLOCK) {
			limit = Math.min(limit, eye.distanceTo(block.getLocation()));
		}
		HitResult crosshair = minecraft.hitResult;
		if (crosshair != null && crosshair.getType() == HitResult.Type.ENTITY
				&& crosshair instanceof net.minecraft.world.phys.EntityHitResult entityHit
				&& entityHit.getEntity() instanceof net.minecraft.world.entity.LivingEntity living && living.isAlive()
				&& !RemoteRagdolls.isLimp(living.getId()) && !RemoteRagdolls.isBodyEntity(living.getId())) {
			limit = Math.min(limit, eye.distanceTo(crosshair.getLocation()));
		}
		if (limit <= 0.0) {
			return;
		}
		Vec3 end = eye.add(look.scale(limit));
		double nearest = limit;
		if (server != null) {
			double[] distance = new double[1];
			int[] picked = RemoteRagdolls.pick(eye, end, distance, player.getId());
			if (picked != null && distance[0] < nearest) {
				nearest = distance[0];
				targetId = picked[0];
				targetPart = picked[1];
				targetRemote = true;
				RemoteRagdolls.Remote remote = RemoteRagdolls.of(targetId);
				targetTaken = remote != null && remote.holderOf(targetPart) >= 0 && remote.holderOf(targetPart) != player.getId();
			}
		}
		if (localAllowed()) {
			for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
				if (ragdoll.remote != null || !ragdoll.built() || ragdoll.failed || ragdoll.island.failed || ragdoll.entity == player) {
					continue;
				}
				for (int i = 0; i < ragdoll.bodies.length; i++) {
					if (ragdoll.bodies[i].gone) {
						continue;
					}
					double t = RemoteRagdolls.hit(ragdoll.bodies[i], eye.x, eye.y, eye.z, look.x, look.y, look.z);
					if (t >= 0.0 && t < nearest) {
						nearest = t;
						targetId = ragdoll.entity.getId();
						targetPart = i;
						targetRemote = false;
						targetTaken = false;
						targetLocal = ragdoll;
					}
				}
			}
		}
		targetDistance = nearest;
	}

	/**
	 * The left mouse button was pressed: on a body, it is held (unless someone else holds it) instead of hitting or
	 * breaking whatever is behind it.
	 *
	 * @return whether the press was used up here
	 */
	public static boolean onAttack() {
		if (targetId < 0) {
			return false;
		}
		LocalPlayer player = Minecraft.getInstance().player;
		if (targetRemote && !holdable(targetId)) {
			// Not this player's to hold: the press does nothing (it neither holds the body nor hits what it stands for).
			return true;
		}
		if (!targetTaken && heldId < 0 && targetPart >= 0 && player != null) {
			// Held where it was caught, as far as the player's reach allows.
			double distance = Math.max(HOLD_MIN, Math.min(targetDistance, reach(player)));
			if (targetRemote) {
				send(RagdollMessages.grab(targetId, targetPart, (float) distance));
				heldId = targetId;
				heldRemote = true;
				heldPart = targetPart;
				holdDistance = distance;
			} else if (targetLocal != null) {
				heldId = targetId;
				heldRemote = false;
				heldLocal = targetLocal;
				heldPart = targetPart;
				holdDistance = distance;
				heldLocal.island.wake(heldPart);
				localHolds++;
			}
		}
		return true;
	}

	/** Holding the left mouse button down: no block is broken while a body is held or looked at. */
	public static boolean blocksMining() {
		return heldId >= 0 || targetId >= 0;
	}

	/**
	 * The right mouse button was pressed: on a body nobody else holds, it is pushed the way the player looks. A body
	 * held is let go and pushed by the part held. The player's arm swings, as for a hit.
	 */
	public static boolean onUse() {
		if (targetId < 0) {
			return false;
		}
		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null) {
			return true;
		}
		Vec3 look = player.getLookAngle();
		if (heldId >= 0) {
			int id = heldId, part = heldPart;
			boolean remote = heldRemote;
			PhysicsRagdoll local = heldLocal;
			// Let go first: the server pushes only a body nobody holds, and a held part would pull back against the push.
			drop();
			if (remote) {
				send(RagdollMessages.push(id, part, (float) look.x, (float) look.y, (float) look.z));
			} else if (local != null) {
				push(local, part, look);
			}
			pushDrops++;
			swing(player);
		} else if (!targetTaken && targetPart >= 0) {
			if (targetRemote) {
				send(RagdollMessages.push(targetId, targetPart, (float) look.x, (float) look.y, (float) look.z));
			} else if (targetLocal != null) {
				push(targetLocal, targetPart, look);
			}
			swing(player);
		}
		return true;
	}

	/**
	 * The scroll wheel turned while a body is held: it comes closer (wheel up) or goes further (wheel down), from one
	 * block to the player's reach, and the hotbar slot stays as it is.
	 *
	 * @param notches how far the wheel turned (up is more than zero)
	 * @return whether the turn was used up here
	 */
	public static boolean onScroll(double notches) {
		LocalPlayer player = Minecraft.getInstance().player;
		if (heldId < 0 || player == null || Compat.screen() != null) {
			return false;
		}
		if (notches != 0.0 && Double.isFinite(notches)) {
			setHoldDistance(holdDistance - notches * SCROLL_STEP);
			scrolls++;
		}
		return true;
	}

	/** How far in front of the eyes the body held stays, from one block to the player's reach; the server is told for its own bodies. */
	private static void setHoldDistance(double distance) {
		LocalPlayer player = Minecraft.getInstance().player;
		double most = player == null ? HOLD_MIN : reach(player);
		double now = Math.max(HOLD_MIN, Math.min(distance, most));
		if (now == holdDistance) {
			return;
		}
		holdDistance = now;
		if (heldRemote && heldId >= 0) {
			// Holding again by the same part, at the new distance.
			send(RagdollMessages.grab(heldId, heldPart, (float) now));
		}
	}

	/** How far in front of the eyes the body held stays, for the self-test; -1 when none is held. */
	public static double holdDistance() {
		return heldId < 0 ? -1.0 : holdDistance;
	}

	/** The arm swing of a push: this player sees it, and the game tells the server, which shows it to everyone else. */
	private static void swing(LocalPlayer player) {
		Compat.swingArm(player);
		swings++;
	}

	/**
	 * A shove (see Shove), as the server gives one: the whole body is lifted a little off the ground and sent the way the
	 * player looks, and the part pushed takes a hit on top, so the body turns and tumbles as it goes.
	 */
	static void push(PhysicsRagdoll ragdoll, int part, Vec3 look) {
		com.frostfleee.lib.physics.Shove.give(ragdoll.bodies, part, look.x, look.y, look.z);
		ragdoll.island.wake(part);
		localPushes++;
	}

	/**
	 * Before each physics step: the part of the body this client runs that the player holds is pulled towards a point in
	 * front of their eyes, like a spring, as the server pulls one.
	 */
	static void carry() {
		if (heldId < 0 || heldRemote || heldLocal == null) {
			return;
		}
		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null) {
			return;
		}
		Vec3 target = player.getEyePosition().add(player.getLookAngle().scale(holdDistance));
		com.frostfleee.lib.physics.Hold.pull(heldLocal.bodies, heldPart, target.x, target.y, target.z, -Math.toRadians(player.getYRot()));
		heldLocal.island.wake(heldPart);
	}

	/** Whether the player holds the body of this entity, for the self-test. */
	public static boolean holds(int entityId) {
		return heldId == entityId;
	}

	/** Which part of the body this client runs is held, and how far from the eyes, for the self-test's log. */
	static String heldDescription() {
		if (heldId < 0 || heldRemote || heldLocal == null) {
			return "none";
		}
		Object role = heldLocal.roles != null && heldPart < heldLocal.roles.length ? heldLocal.roles[heldPart] : "?";
		return String.format(java.util.Locale.ROOT, "part %d (%s) at %.2f blocks", heldPart, role, holdDistance);
	}

	private static void drop() {
		if (heldRemote) {
			send(RagdollMessages.drop());
		} else if (heldLocal != null) {
			com.frostfleee.lib.physics.Hold.release(heldLocal.bodies, heldPart);
		}
		heldId = -1;
		heldRemote = false;
		heldLocal = null;
		heldPart = 0;
	}

	/** The player left the world or changed level: nothing is held or looked at. */
	public static void reset() {
		if (heldLocal != null) {
			com.frostfleee.lib.physics.Hold.release(heldLocal.bodies, heldPart);
		}
		heldId = targetId = targetPart = -1;
		heldRemote = targetRemote = targetTaken = false;
		heldLocal = targetLocal = null;
		BodyOutline.set(-1, 0);
	}

	/** One control of the guide: the key (or button) and what it does; {@code active} for the one in use now (holding). */
	record Hint(Component key, Component action, boolean active) {
	}

	/**
	 * The guide by the crosshair (Body Interactions Guide): looking at a body, the left and right mouse buttons; holding
	 * one, also the scroll wheel. None when looking at no body, or when the guide is off for that kind of body (the
	 * setting of the mod that makes it).
	 */
	static List<Hint> hints() {
		if (targetId < 0 || targetTaken || !guideOn(heldId >= 0 ? heldRemote : targetRemote, targetId)) {
			return List.of();
		}
		boolean holding = heldId >= 0;
		List<Hint> hints = new java.util.ArrayList<>(5);
		if (!holding && targetRemote) {
			Component[] extra = null;
			try {
				extra = serverExtra.apply(targetId);
			} catch (RuntimeException e) {
				// The mod's hook failed: no extra row.
			}
			if (extra != null && extra.length == 2) {
				hints.add(new Hint(extra[0], extra[1], false));
			}
		}
		if (holding || !targetRemote || holdable(targetId)) {
			hints.add(new Hint(Component.translatable("frostfleeelib.hud.key.attack"), Component.translatable("frostfleeelib.hud.hold"), holding));
		}
		hints.add(new Hint(Component.translatable("frostfleeelib.hud.key.use"), Component.translatable("frostfleeelib.hud.push"), false));
		if (holding) {
			hints.add(new Hint(Component.translatable("frostfleeelib.hud.key.scroll_up"), Component.translatable("frostfleeelib.hud.closer"), false));
			hints.add(new Hint(Component.translatable("frostfleeelib.hud.key.scroll_down"), Component.translatable("frostfleeelib.hud.further"), false));
		}
		return hints;
	}

	private static boolean holdable(int id) {
		try {
			return serverHoldable.test(id);
		} catch (RuntimeException e) {
			// The mod's hook failed: as if no rule held the player back.
			return true;
		}
	}

	/** The body the server runs that the player looks at now (its id), or -1: none, or one this client runs. */
	public static int lookedAtServerBody() {
		return targetRemote ? targetId : -1;
	}

	/** For the self-tests: how many controls the guide lists now (0 when it is hidden). */
	public static int guideRows() {
		return hints().size();
	}

	/**
	 * Whether the guide is shown: for a living body the server runs, by that mod's setting; for a dead body, by Ragdoll
	 * Deaths' setting when it is here (corpses follow only its settings), wherever the body runs.
	 */
	private static boolean guideOn(boolean remote, int entityId) {
		RemoteRagdolls.Remote body = remote ? RemoteRagdolls.of(entityId) : null;
		if (remote && (body == null || body.living || !ConfigStore.enabled())) {
			try {
				return serverGuide.getAsBoolean();
			} catch (RuntimeException e) {
				return true;
			}
		}
		return ConfigStore.enabled() && ConfigStore.get().bodyInteractionsGuide;
	}

	/** The line under the crosshair when someone else holds the body looked at, drawn red, or null. */
	static Component takenLine() {
		return targetId >= 0 && targetTaken && heldId < 0 ? Component.translatable("frostfleeelib.hud.held") : null;
	}

	static final int TAKEN_COLOR = RED;

	/** For the self-tests: the body looked at, its entity id or -1. */
	public static int target() {
		return targetId;
	}

	/** For the self-tests: forgets what was outlined so far. */
	public static void clearOutlinedForTest() {
		BodyOutline.outlinedPieces.clear();
	}

	/** For the self-tests: the server's index of the first part of each piece outlined since, or null when none was. */
	public static int[] outlinedForTest(int entityId) {
		for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
			if (ragdoll.entity.getId() == entityId && ragdoll.built() && !BodyOutline.outlinedPieces.isEmpty()) {
				return BodyOutline.outlinedPieces.stream().mapToInt(ragdoll::serverIndexOf).toArray();
			}
		}
		return null;
	}

	/** For the self-tests: how many puffs the pieces of this entity's body have left. */
	public static int puffsForTest(int entityId) {
		return PiecesTest.PUFFS.getOrDefault(entityId, 0);
	}

	/** For the self-tests: the part looked at or held (the server's index for a body it runs), or -1. */
	public static int targetPart() {
		return heldId >= 0 ? heldPart : targetPart;
	}

	private static void send(byte[] message) {
		if (server != null) {
			try {
				server.accept(message);
			} catch (RuntimeException e) {
				// Not connected to a server that knows the mod: nothing to tell it.
			}
		}
	}
}
