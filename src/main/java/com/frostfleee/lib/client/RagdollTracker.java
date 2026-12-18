package com.frostfleee.lib.client;

import net.minecraft.world.phys.Vec3;

import net.minecraft.core.BlockPos;

import com.frostfleee.lib.core.BodyKind;
import com.frostfleee.lib.core.RagdollAnimator;
import com.frostfleee.lib.core.RagdollConfig;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.phys.AABB;

public final class RagdollTracker {
	public static final RagdollTracker INSTANCE = new RagdollTracker();
	/** While a screen draws an entity as a preview (the inventory's player): drawn as it stands, never as a body. */
	public static boolean drawingInGui;
	/** For the self-tests: how many times a screen's preview was drawn standing instead of as its body. */
	public static int previewsStanding;
	/** Whether the preview being drawn had its render state made through createRenderState (see previewDrawn). */
	public static boolean guiStateMade;

	/**
	 * A preview (InventoryScreen) was drawn. Fabric API for 1.21.6 to 1.21.8 makes the preview's render state its own
	 * way, past createRenderState: then nothing puts a body on it, so a dead or limp one's preview stands all the same.
	 */
	public static void previewDrawn(LivingEntity entity) {
		if (!guiStateMade && (dead(entity) || RemoteRagdolls.isLimp(entity.getId()))) {
			previewsStanding++;
		}
	}

	/** For the self-tests: how many times a body has bled from a blow (a death, or a hit while limp). */
	public static int bloodBlows() {
		return Blood.blows();
	}

	private final Int2ObjectMap<ActiveRagdoll> active = new Int2ObjectOpenHashMap<>();
	private final Map<LivingEntity, ActiveRagdoll> ghosts = new IdentityHashMap<>();
	/** For the self-test: the dying mobs given a body since the level was last cleared, to catch one given two. */
	private final Map<LivingEntity, Boolean> givenBodies = new java.util.WeakHashMap<>();
	/** For the self-test: how many times a dying mob that already had a body was given a new one. */
	static int bodiesBuiltTwice;
	/** For the self-test: per mob kind, how many times a dead mob was drawn and the tracker made it no body. */
	static final Map<String, Integer> refused = new java.util.TreeMap<>();
	private final Set<EntityType<?>> failedTypes = new HashSet<>();
	private ClientLevel level;
	private long tick;

	private RagdollTracker() {
	}

	public void onStateCreated(EntityRenderer renderer, Entity entity, EntityRenderState state, float partialTicks) {
		if (drawingInGui) {
			guiStateMade = true;
		}
		RagdollRenderData.clear(state);
		if (!(entity instanceof LivingEntity living)) {
			return;
		}
		StuckArrows.note(state, living);
		Wounds.note(state, living);
		if (RemoteRagdolls.drawnElsewhere(living)) {
			// A dead player whose corpse a stand-in draws (see RemoteRagdolls.standIn): no second body.
			return;
		}
		RemoteRagdolls.Remote remote = RemoteRagdolls.of(living.getId());
		// A living mob or player the server holds limp is drawn as a body too. A dead mob gets its body on the first frame
		// it is drawn dead, even before this client has ticked its deathTime: a client that is slow to tick it (seen on a
		// 1.21.1 self-test, where the dying mobs stood still at deathTime 0 until the server removed them) still makes one.
		if (!dead(living) && (remote == null || remote.ended() || !remote.living && !RemoteRagdolls.isBodyEntity(living.getId()))) {
			return;
		}
		if (drawingInGui) {
			// The inventory screen draws this player as they stand (a limp player's preview stays there).
			previewsStanding++;
			return;
		}
		if (!(state instanceof LivingEntityRenderState livingState) || !(renderer instanceof LivingEntityRenderer)) {
			return;
		}

		try {
			ActiveRagdoll ragdoll = find(living);
			if (ragdoll == null) {
				ragdoll = capture(renderer, living);
				if (ragdoll == null) {
					if (SelfTest.ENABLED) {
						refused.merge(EntityFilter.idOf(living.getType()), 1, Integer::sum);
					}
					return;
				}
			}
			ragdoll.apply(livingState, ConfigStore.get(), tick, partialTicks);
		} catch (RuntimeException e) {
			fail(living, state, e);
		}
	}

	/**
	 * Called from the death poof hook. Animated bodies never show the poof; when the body should outlive the entity
	 * it is also marked to continue as a ghost once the server removes the entity.
	 */
	public boolean suppressPoof(LivingEntity entity) {
		if (!entity.level().isClientSide()) {
			return false;
		}
		ActiveRagdoll ragdoll = active.get(entity.getId());
		if (ragdoll == null || ragdoll.entity != entity) {
			// The server removes a dead mob this client never drew dead and never ticked dying: the client was frozen for a
			// second or more (a lag spike) and hears of the death and the removal together. It gets its body now, where it
			// stands. In the library gate's Fabric 1.21.8 game of 2026-12-02 fourteen mobs killed together vanished so.
			ragdoll = entity.deathTime == 0 && dead(entity) ? captureAtRemoval(entity) : null;
			if (ragdoll == null) {
				return false;
			}
		}
		RagdollConfig config = ConfigStore.get();
		// A physics body always outlives the entity; an animated one only when its animation is not over yet.
		if (ragdoll.isPhysical() || ghosts.size() < config.maxActiveRagdolls && RagdollAnimator.needsGhost(ragdoll.profile, config, ragdoll.age(tick, 0.0F))) {
			ragdoll.keepAsGhost();
		}
		return true;
	}

	/** How many bodies were made as the server removed a mob this client never drew dead (for the self-test). */
	static int bodiesAtRemoval;

	@SuppressWarnings({"rawtypes", "unchecked"})
	private ActiveRagdoll captureAtRemoval(LivingEntity entity) {
		EntityRenderer renderer = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity);
		if (!(renderer instanceof LivingEntityRenderer)) {
			return null;
		}
		try {
			ActiveRagdoll ragdoll = capture(renderer, entity);
			if (ragdoll != null) {
				bodiesAtRemoval++;
			}
			return ragdoll;
		} catch (RuntimeException e) {
			RagdollClient.LOGGER.warn("[physics] no body for a {} removed before it was drawn dead", EntityFilter.idOf(entity.getType()), e);
			return null;
		}
	}

	public void onUnload(Entity entity) {
		ActiveRagdoll ragdoll = active.get(entity.getId());
		if (ragdoll == null || ragdoll.entity != entity) {
			return;
		}
		active.remove(entity.getId());
		if (keepsDeadPlayer(ragdoll)) {
			ragdoll.keepAsGhost();
		}
		if (ragdoll.keptAsGhost()) {
			ragdoll.becomeGhost(tick);
			ghosts.put(ragdoll.entity, ragdoll);
		} else if (entity.isRemoved() && (ragdoll.entity.isDeadOrDying() || ragdoll.remote() != null && ragdoll.remote().ended() && !ragdoll.remote().living)) {
			// (The second: the stand-in for a player's corpse, alive as it is, taken away as the server ended the corpse.)
			ragdoll.vanish();
		} else {
			ragdoll.discard();
		}
	}

	public void tick(ClientLevel tickedLevel) {
		if (tickedLevel != level) {
			clear();
			level = tickedLevel;
		}
		tick++;
		RagdollConfig config = ConfigStore.get();
		deathCamera(config);
		// The game puts a player's fire out as they die, and this client hears of both at once: whether each player was
		// burning is noted while they live, for their corpse (see diedBurning).
		for (net.minecraft.world.entity.player.Player player : tickedLevel.players()) {
			if (!player.isDeadOrDying()) {
				burningAlive.put(player, player.isOnFire());
			}
		}

		active.values().removeIf(ragdoll -> {
			// A dying mob whose removal is late (a busy server) keeps its body: it becomes a ghost when the mob is removed,
			// or ends at its lifetime (isFinished). Letting it go sooner would only have the next frame build the dying mob
			// a new body where it died. A dead player is not removed until they respawn, and their body lasts the same way.
			boolean gone = ragdoll.entity.isRemoved() || !ragdoll.entity.isDeadOrDying();
			RemoteRagdolls.Remote remote = ragdoll.remote();
			if (remote != null && remote.living) {
				// A living body lasts while the server holds it limp; then the mob simply stands up, drawn as usual again.
				if (remote.ended() || ragdoll.entity.isRemoved()) {
					ragdoll.discard();
					return true;
				}
				return false;
			}
			if (remote != null && !remote.ended() && !ragdoll.entity.isRemoved()) {
				// A dead body the server runs stays until the server ends it, however long its entity lingers.
				gone = false;
			}
			if (gone && ragdoll.entity.isRemoved() && (ragdoll.keptAsGhost() || keepsDeadPlayer(ragdoll))) {
				// removed with no unload event yet (or none at all, for the dead local player on 1.21.x): kept, as onUnload would
				ragdoll.keepAsGhost();
				ragdoll.becomeGhost(tick);
				ghosts.put(ragdoll.entity, ragdoll);
			} else if (gone) {
				ragdoll.discard();
			}
			return gone;
		});
		for (ActiveRagdoll ragdoll : active.values()) {
			ragdoll.driveReflexes(tick, config);
		}
		for (ActiveRagdoll ghost : ghosts.values()) {
			ghost.driveReflexes(tick, config);
		}
		BodyHandling.tick();
		PhysicsHost.INSTANCE.tick();
		for (ActiveRagdoll ragdoll : active.values()) {
			ragdoll.checkKnockedOff(tick, config);
			ragdoll.step(tick, config);
			if (ragdoll.isFinished(config, tick)) {
				ragdoll.vanish();
			}
		}
		ghosts.values().removeIf(ghost -> {
			ghost.step(tick, config);
			if (!ghost.isFinished(config, tick)) {
				return false;
			}
			ghost.vanish();
			return true;
		});
	}

	private net.minecraft.client.CameraType viewBeforeDeath;

	/**
	 * The death camera: while you are dead the view is third person, so your own body is drawn and you watch it
	 * fall; it goes back to how you had it when you respawn.
	 */
	private void deathCamera(RagdollConfig config) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.player == null) {
			return;
		}
		boolean dead = minecraft.player.isDeadOrDying();
		if (dead && viewBeforeDeath == null && config.deathCamera && config.enabled && config.playerRagdolls) {
			viewBeforeDeath = minecraft.options.getCameraType();
			minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
		} else if (!dead && viewBeforeDeath != null) {
			minecraft.options.setCameraType(viewBeforeDeath);
			viewBeforeDeath = null;
		}
	}

	/**
	 * For self-tests: how far the furthest part of this entity's physics body is from its torso, in blocks, or -1 if it
	 * has no built body. A body drawn with its parts pulled apart shows up here.
	 */
	public double bodySpan(LivingEntity entity) {
		ActiveRagdoll ragdoll = find(entity);
		PhysicsRagdoll physics = ragdoll == null ? null : ragdoll.physics();
		if (physics == null || !physics.built()) {
			return -1.0;
		}
		var torso = physics.bodies[physics.torso];
		double span = 0.0;
		for (var b : physics.bodies) {
			span = Math.max(span, Math.sqrt((b.x - torso.x) * (b.x - torso.x) + (b.y - torso.y) * (b.y - torso.y) + (b.z - torso.z) * (b.z - torso.z)));
		}
		return span;
	}

	/**
	 * For self-tests: the widest gap at any joint of this entity's physics body, in blocks, and where, as "0.040 at
	 * body-body/right_leg"; null if it has no built body. On a body the server runs, this client's parts are placed where
	 * the server says, and a joint pulled apart here is a part drawn away from the part it hangs from (a gap at the waist).
	 */
	public String worstJointGap(LivingEntity entity) {
		ActiveRagdoll ragdoll = find(entity);
		PhysicsRagdoll physics = ragdoll == null ? null : ragdoll.physics();
		if (physics == null || !physics.built() || physics.island == null) {
			return null;
		}
		double worst = 0.0;
		String where = "none";
		java.util.List<com.frostfleee.lib.physics.Body> parts = java.util.Arrays.asList(physics.bodies);
		for (var joint : physics.island.joints) {
			if (joint.broken) {
				// Let go on purpose (a skeleton's bones): its parts are meant to be apart.
				continue;
			}
			double gap = joint.separation();
			if (gap > worst) {
				worst = gap;
				where = RigDump.keyOf(physics, parts.indexOf(joint.a)) + "-" + RigDump.keyOf(physics, parts.indexOf(joint.b));
			}
		}
		return String.format(java.util.Locale.ROOT, "%.3f at %s%s", worst, where, physics.remote != null ? " (following the server)" : "");
	}

	/** Where a dead entity's physics body has its head on the frame being drawn, or null if it has none. */
	public net.minecraft.world.phys.Vec3 bodyHead(LivingEntity entity, float partialTicks) {
		int standIn = RemoteRagdolls.drawnAs(entity.getId());
		if (standIn >= 0 && entity.level().getEntity(standIn) instanceof LivingEntity corpse) {
			// A dead player whose corpse a stand-in draws: the death camera follows that body.
			entity = corpse;
		}
		ActiveRagdoll ragdoll = find(entity);
		return ragdoll == null ? null : ragdoll.physicsHead(partialTicks);
	}

	/** Whether each player was burning on their last living tick (see tick). */
	private final Map<LivingEntity, Boolean> burningAlive = new java.util.WeakHashMap<>();

	/** A living player seen burning, between ticks too: when the client hears of their fire (see LivingEntityMixin). */
	public void noteBurning(LivingEntity player) {
		if (!player.isDeadOrDying() && player.isOnFire()) {
			burningAlive.put(player, true);
		}
	}

	/** Whether this dead player was burning as they died (the game has put the fire out since). */
	boolean diedBurning(LivingEntity entity) {
		return entity instanceof net.minecraft.world.entity.player.Player && Boolean.TRUE.equals(burningAlive.get(entity));
	}

	/** For the self-test: whether the corpse of the entity with this id is burning, or null when it has no body. */
	Boolean burning(int entityId) {
		ActiveRagdoll ragdoll = active.get(entityId);
		if (ragdoll == null) {
			for (ActiveRagdoll ghost : ghosts.values()) {
				if (ghost.entity.getId() == entityId) {
					ragdoll = ghost;
				}
			}
		}
		return ragdoll == null ? null : ragdoll.burning();
	}

	/** The ghost bodies to draw in this level, for versions that draw entities from a list instead of extracting them. */
	public java.util.List<LivingEntity> ghostEntities(ClientLevel drawnLevel) {
		java.util.List<LivingEntity> out = new java.util.ArrayList<>();
		RagdollConfig config = ConfigStore.get();
		for (ActiveRagdoll ghost : ghosts.values()) {
			if (ghost.entity.level() == drawnLevel && EntityFilter.withinRenderDistance(ghost.drawnPosition(), config)) {
				out.add(ghost.entity);
			}
		}
		return out;
	}

	/**
	 * A dead player is removed without the death poof on some versions (1.21.x), so it is never marked to be kept; a
	 * physics body of theirs is kept all the same, as a mob's would be, and so is any body of theirs that is to stay until
	 * they respawn.
	 */
	private static boolean keepsDeadPlayer(ActiveRagdoll ragdoll) {
		return !ragdoll.keptAsGhost() && ragdoll.entity instanceof net.minecraft.world.entity.player.Player && ragdoll.entity.isDeadOrDying()
				&& (ragdoll.isPhysical() || ragdoll.keptUntilRespawn(ConfigStore.get()));
	}

	/** Whether the entity is being drawn as a ragdoll right now (an animated or physics body, alive or as a ghost). */
	public boolean hasBody(LivingEntity entity) {
		return dead(entity) && find(entity) != null;
	}

	/** Dying as this client knows it: its death timer has started, or the server has told it the mob died. */
	public static boolean dead(LivingEntity entity) {
		return entity.deathTime > 0 || entity.isDeadOrDying();
	}

	/** Whether the entity is being drawn as a body right now, alive (held limp by the server) or dead. */
	public boolean drawsBody(LivingEntity entity) {
		return find(entity) != null;
	}

	/** Whether the entity's body is drawn where the server says, not simulated by this client. */
	public boolean followsServer(LivingEntity entity) {
		ActiveRagdoll ragdoll = find(entity);
		return ragdoll != null && ragdoll.remote() != null && ragdoll.isPhysical();
	}

	/** Whether the entity with this UUID is being drawn as a ragdoll right now. */
	public boolean hasBody(java.util.UUID uuid) {
		for (ActiveRagdoll ragdoll : active.values()) {
			if (ragdoll.entity.getUUID().equals(uuid)) {
				return true;
			}
		}
		for (ActiveRagdoll ghost : ghosts.values()) {
			if (ghost.entity.getUUID().equals(uuid)) {
				return true;
			}
		}
		return false;
	}

	/** For the self-test: what the tracker holds for an entity. */
	String describe(LivingEntity entity) {
		ActiveRagdoll ragdoll = find(entity);
		return (ragdoll == null ? "no body" : ragdoll.isPhysical() ? "physics body" : "animated body") + ", eligible " + EntityFilter.isEligible(entity, ConfigStore.get())
				+ ", deathTime " + entity.deathTime + ", removed " + entity.isRemoved() + ", failed type " + failedTypes.contains(entity.getType());
	}

	/** Ticks counted by the tracker, for anything that moves smoothly over time. */
	public long ticks() {
		return tick;
	}

	/** Adds the ghost bodies to the frame being extracted; each loader calls this at the end of level extraction. */
	public void extractGhosts(ClientLevel extractedLevel, java.util.List<EntityRenderState> output, float partialTicks) {
		if (ghosts.isEmpty()) {
			return;
		}
		RagdollConfig config = ConfigStore.get();
		Iterator<ActiveRagdoll> iterator = ghosts.values().iterator();
		while (iterator.hasNext()) {
			ActiveRagdoll ghost = iterator.next();
			if (ghost.entity.level() != extractedLevel || !EntityFilter.withinRenderDistance(ghost.drawnPosition(), config)) {
				continue;
			}
			try {
				EntityRenderState state = Compat.extractState(ghost.entity, partialTicks);
				if (RagdollRenderData.pose(state) != null) {
					output.add(state);
				}
			} catch (RuntimeException e) {
				iterator.remove();
				markFailed(ghost.entity.getType(), e);
			}
		}
	}

	/** The box a living entity's ragdoll is culled by while it is being animated, or null to use its hitbox. */
	public AABB renderBounds(LivingEntity entity) {
		// A ghost (a removed mob whose body lingers) counts too: on 1.21.x it is culled like any entity.
		ActiveRagdoll ragdoll = entity.isRemoved() ? ghosts.get(entity) : active.get(entity.getId());
		return ragdoll == null || ragdoll.entity != entity ? null : ragdoll.renderBounds();
	}

	/** Where this entity's body is, for the game's own distance rule: its nearest piece, if it came apart; null without one. */
	public Vec3 drawnPosition(LivingEntity entity) {
		ActiveRagdoll ragdoll = entity.isRemoved() ? ghosts.get(entity) : active.get(entity.getId());
		return ragdoll == null || ragdoll.entity != entity || ragdoll.renderBounds() == null ? null : ragdoll.drawnPosition();
	}

	/** Once a frame per mob, as the game asks whether to draw it: the body's flicker check (see PhysicsRagdoll.frameCheck). */
	public void frameCheck(LivingEntity entity, double camX, double camY, double camZ) {
		ActiveRagdoll ragdoll = entity.isRemoved() ? ghosts.get(entity) : active.get(entity.getId());
		if (ragdoll != null && ragdoll.entity == entity && ragdoll.physics() != null) {
			net.minecraft.world.entity.Entity eye = net.minecraft.client.Minecraft.getInstance().getCameraEntity();
			ragdoll.physics().frameCheck(camX, camY, camZ, eye == null ? null : eye.getViewVector(1.0F));
		}
	}

	public void clear() {
		RemoteRagdolls.clear();
		active.clear();
		ghosts.clear();
		givenBodies.clear();
		PhysicsHost.INSTANCE.clear();
		RecentExplosions.clear();
		Wounds.clear();
	}

	/**
	 * For the visual test: one line per physics body saying whether it has come to rest and whether any part's
	 * centre is inside a block.
	 */
	public java.util.List<String> physicsReport() {
		java.util.List<String> lines = new java.util.ArrayList<>();
		for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
			var torso = ragdoll.bodies[ragdoll.torso];
			lines.add(String.format(java.util.Locale.ROOT, "%s parts=%d asleep=%b speed=%.3f inside=%d failed=%b thrown=%.1f blocks torso y %+.2f v=(%.1f %.1f %.1f) at (%.1f %.1f %.1f) (%s)",
					EntityFilter.idOf(ragdoll.entity.getType()), ragdoll.bodies.length, ragdoll.island.asleep, ragdoll.maxSpeed(), ragdoll.partsInsideBlocks(),
					ragdoll.failed, Math.hypot(torso.x - ragdoll.startX, torso.z - ragdoll.startZ), torso.y - ragdoll.startY, torso.vx, torso.vy, torso.vz, torso.x, torso.y, torso.z, ragdoll.blow) + ragdoll.insideReport() + (ragdoll.special != null ? ragdoll.shapeReport() : ""));
		}
		return lines;
	}

	/** Makes room for one more physics body by letting the oldest one go. */
	private void makeRoomForBody(RagdollConfig config) {
		while (PhysicsHost.INSTANCE.count() >= config.maxActiveRagdolls) {
			ActiveRagdoll oldest = null;
			for (ActiveRagdoll ghost : ghosts.values()) {
				// a player's body kept until they respawn is not let go to make room
				if (ghost.isPhysical() && !ghost.keptUntilRespawn(config) && (oldest == null || ghost.startTick() < oldest.startTick())) {
					oldest = ghost;
				}
			}
			if (oldest == null) {
				return;
			}
			oldest.vanish();
			ghosts.remove(oldest.entity);
		}
	}

	private ActiveRagdoll find(LivingEntity entity) {
		if (entity.isRemoved()) {
			return ghosts.get(entity);
		}
		ActiveRagdoll ragdoll = active.get(entity.getId());
		if (ragdoll != null && ragdoll.entity != entity) {
			active.remove(entity.getId());
			return null;
		}
		return ragdoll;
	}

	private ActiveRagdoll capture(EntityRenderer renderer, LivingEntity entity) {
		RagdollConfig config = ConfigStore.get();
		RemoteRagdolls.Remote remote = RemoteRagdolls.of(entity.getId());
		if (remote != null && !remote.ended()) {
			// The server runs this body: it is drawn whatever this client's own settings are.
			if (entity.isRemoved() || failedTypes.contains(entity.getType()) || EntityFilter.keepsVanillaDeath(entity)) {
				return null;
			}
		} else {
			remote = null;
			if (entity.isRemoved() || !entity.isDeadOrDying() || active.size() >= config.maxActiveRagdolls) {
				return null;
			}
			if (failedTypes.contains(entity.getType()) || !EntityFilter.isEligible(entity, config)) {
				return null;
			}
		}
		ActiveRagdoll ragdoll = new ActiveRagdoll(entity, ProfileFactory.create((LivingEntityRenderer) renderer, entity, config), tick, config, remote != null);
		active.put(entity.getId(), ragdoll);
		if (SelfTest.ENABLED && remote == null && givenBodies.put(entity, Boolean.TRUE) != null) {
			bodiesBuiltTwice++;
			RagdollClient.LOGGER.warn("[physics] a dying {} was given a second body, {} ticks after death", EntityFilter.idOf(entity.getType()), entity.deathTime);
		}
		if (ragdoll.isPhysical()) {
			makeRoomForBody(config);
		}
		if (ragdoll.profile.kind() == BodyKind.SHULKER && entity instanceof Shulker shulker && !ragdoll.isPhysical()) {
			// The classic death: the shulker breaks at once. A physics shulker tumbles first and breaks when it goes.
			breakShell(shulker, shulker.position());
		}
		return ragdoll;
	}

	/**
	 * The shulker breaks apart like a shulker box of its color: the box's own break particles, in the same spots and
	 * number, and the sound of the box breaking, heard only by you.
	 */
	static void breakShell(Shulker shulker, Vec3 where) {
		DyeColor color = shulker.getColor();
		net.minecraft.world.level.block.state.BlockState box = Compat.shulkerBox(color).defaultBlockState();
		shulker.level().addDestroyBlockEffect(BlockPos.containing(where), box);
		if (ConfigStore.get().impactSounds) {
			BlockSounds sound = Compat.blockSounds(shulker.level(), box);
			if (sound.breaks() != null) {
				shulker.level().playLocalSound(where.x, where.y, where.z, sound.breaks(), net.minecraft.sounds.SoundSource.BLOCKS,
						(sound.volume() + 1.0F) / 2.0F, sound.pitch() * 0.8F, false);
			}
		}
	}

	private void fail(LivingEntity entity, EntityRenderState state, RuntimeException error) {
		ActiveRagdoll dropped = active.remove(entity.getId());
		if (dropped != null) {
			dropped.discard();
		}
		dropped = ghosts.remove(entity);
		if (dropped != null) {
			dropped.discard();
		}
		RagdollRenderData.set(state, null, null);
		RagdollRenderData.setPhysics(state, null);
		markFailed(entity.getType(), error);
	}

	private void markFailed(EntityType<?> type, RuntimeException error) {
		if (failedTypes.add(type)) {
			RagdollClient.LOGGER.error("Disabling ragdolls for {} after an error; it will use the vanilla death instead", EntityFilter.idOf(type), error);
		}
	}
}
