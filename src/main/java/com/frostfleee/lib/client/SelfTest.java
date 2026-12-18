package com.frostfleee.lib.client;

import com.frostfleee.lib.mixin.CreateWorldScreenAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.server.MinecraftServer;

/**
 * A check that the mod works in a real world, for loaders and game versions without an automated test. It runs only
 * when the game is started with -Dfrostfleeelib.selftest=true: it creates a world, kills a few mobs and then the player,
 * writes what happened to the log (lines starting with "SELFTEST"), and closes the game.
 *
 * <p>Besides the row of mobs it checks a skeleton killed on its skeleton horse (a rider becomes a physics body), a
 * mannequin where the game has them (a body like a player's), and a zombie killed in lava wearing a netherite helmet
 * and an iron chestplate and holding an iron sword: the chestplate and the sword burn, the netherite does not.
 *
 * <p>New in 1.2.1: a zombie villager seated in a boat and a drowned in a minecart become bodies; a husk wearing an
 * elytra has its wings carried with its body; a sulfur cube's swallowed block moves with its body (26.2 and later);
 * skeletons always come apart, on landing after a gentle death and on their own when they never land; with Blood on,
 * drops, stains on the ground and blood on bodies and on hurt living mobs are all drawn; and the settings screen opens.
 */
public final class SelfTest {
	public static final boolean ENABLED = Boolean.getBoolean("frostfleeelib.selftest");
	/** This self-test or a mod's own (Ragdoll Stuff's): what the library logs for a test run. */
	public static final boolean ANY = ENABLED || Boolean.getBoolean("ragdollstuff.selftest");

	/**
	 * A test game (this self-test, a mod's own, or the rig dump) runs in a hidden window while someone uses the computer:
	 * it must not be heard, nor take the mouse (see MouseGrabMixin). Its sound is turned all the way down.
	 */
	public static boolean testGame() {
		return ANY || RigDump.ENABLED;
	}

	public static void keepQuiet(Minecraft minecraft) {
		var master = minecraft.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER);
		if (master.get() > 0.0) {
			master.set(0.0);
		}
	}

	private static final String[] MOBS = {"zombie", "skeleton", "creeper", "spider", "cow", "shulker", "slime{Size:1}", "villager", "enderman", "piglin", "horse", "wolf", "cat", "pillager", "vindicator", "pig"};

	private static int ticks;
	/**
	 * The settings this run changes (for this run only, not saved), in order. Joining a world reloads the settings from
	 * the file, and when that lands after a change it would undo it: they are put back whenever the settings are new.
	 */
	private static final java.util.List<java.util.function.Consumer<com.frostfleee.lib.core.RagdollConfig>> TUNING = new java.util.ArrayList<>();
	private static com.frostfleee.lib.core.RagdollConfig tuned;
	/** The client tick the settings screen was opened on, or -1. */
	private static int screenOpenedAt = -1;
	private static net.minecraft.client.gui.screens.Screen settingsShown;
	private static volatile int inWorld;
	private static int fireWaits;
	/** Ragdoll Deaths' selftest.sh sets this for a run on the second monitor (VULKAN or SECOND_MONITOR, see FLICKER_WATCH_STEP). */
	private static final boolean FLICKER_WATCH = Boolean.getBoolean("frostfleeelib.flickerwatch");
	private static final int FLICKER_WATCH_STEP = 860;
	private static long flickerWatchUntil = -1;
	private static boolean flickerWatched;
	private static int startServerTick = -1;
	/** Client ticks the steps waited for the client to hear of a change the server made (see tick). */
	private static int clientWaits;
	/** Client ticks the steps have waited for the server's queued work (see tick). */
	private static int serverWaits;
	private static int createScreenTicks;
	private static boolean opened;
	private static boolean created;
	private static final java.util.Set<String> missing = new java.util.TreeSet<>(java.util.List.of(MOBS));
	/** Per mob kind, what this client saw of the stage's dying mobs while they had no body: when, and their deathTime. */
	private static final java.util.Map<String, String> DEAD_WITHOUT_BODY = new java.util.TreeMap<>();
	private static final java.util.List<String> problems = new java.util.ArrayList<>();
	private static long drawsAfterMobs;
	private static net.minecraft.world.entity.player.Player deadPlayer;
	private static boolean playerBody;
	private static boolean keptPastLifetime;
	private static long farDrawsBefore;
	/** The step its body's draws are counted from (its zombie removed), or -1. */
	private static int farStart = -1;
	private static PhysicsRagdoll farBody;
	private static boolean farMoved, farGoneLogged;
	/** The zombie whose body is carried 90 blocks away. */
	private static final java.util.UUID FAR_UUID = new java.util.UUID(0x52616764_6F6C6C44L, 0x65617468_73466172L);
	private static net.minecraft.world.entity.LivingEntity farZombie;
	private static boolean farBodyDrawn;
	private static boolean riderBody, mannequinBody, chestBurnt, netheriteKept, swordBurnt;
	/**
	 * 1.2.3, corpses' own fire (CorpseFire): a pig killed burning, whose flames outlast the game's own until water puts
	 * them out; a cow lit by fire and a sheep by lava after they died. Their entity ids, then the result.
	 */
	private static int firePig = -1, fireCow = -1, fireSheep = -1;
	/** The player died burning, and their body burns. */
	private static boolean playerBurning;
	private static boolean corpseFire;
	private static String corpseFireReport = "never checked";
	/** Where fire, lava and water were put on the bodies (block coordinates), to clear them again. */
	private static final java.util.List<int[]> FIRE_SPOTS = new java.util.ArrayList<>();
	// Push Dead Bodies: the player walks through the cow's body once it rests, and it must have moved.
	private static PhysicsRagdoll pushed;
	private static double pushFromX, pushFromZ, pushY, homeX, homeY, homeZ, restX, restZ;
	private static boolean pushMoved;
	private static final StringBuilder WALK_TRACE = new StringBuilder();
	/** A zombie killed above the build limit: its body must fall, not be let go at once. */
	private static boolean highBodyFell;
	// Stuck arrows: drawn on dead mobs, not on living ones until that setting is on.
	private static boolean arrowsOnBodies, noArrowsOnLiving, arrowsOnLiving;
	private static long livingDrawsBefore;
	/** A horse with white markings killed in lava: the markings burn as well as its coat. */
	private static boolean markingsBurnt;
	/** The zombie killed with knees and elbows on: it has all four, and the physics keeps them near their limits. */
	private static boolean kneesFine;
	/** That zombie's body, until it is measured at rest. */
	private static PhysicsRagdoll kneeBody;
	/**
	 * 1.2.3: the knee zombie's worst knee or elbow past its stop at any tick from its death until it rests, the landing
	 * included (it was only checked at rest before: a landing folded a knee up to 28 degrees past for a moment).
	 */
	private static PhysicsRagdoll kneeWatched;
	private static double kneeLandingWorst;
	/** The dead player has knees and elbows and arrows in it: some arrows sit on the lower halves of its limbs. */
	private static boolean playerArrowsBend, playerSleeveBends;
	private static long playerHalfBefore;
	// 1.2.1
	// 1.2.2: the elytra's wings have a part of their own; bodies already lying are thrown by a blast, a wind charge and a piston.
	private static boolean wingsOnGround, blastThrew, windThrew, pistonPushed, backAfterRespawn, goneAfterRespawn;
	/** 1.2.2, holding and pushing a body: the body looked at, its outline drawn, held and carried, let go, shoved. */
	private static PhysicsRagdoll handled;
	/** Where its torso was when it was aimed at. */
	private static double handSeenX, handSeenY, handSeenZ;
	private static boolean handAimed, handOutlined, handHeld, handCarried, handDropped, handShoved, handHolding;
	private static int outlinesBefore;
	private static double handRestX, handRestZ, handCarry = Double.NaN, handShove;
	/**
	 * 1.2.2 Body Interactions: a body held from beyond the old 8 blocks with a longer reach, outlined in third person,
	 * moved by the scroll wheel (1 block to the reach, hotbar slot kept), pushed while held (let go, arm swung, the
	 * server saw the swing), and the guide shown and hidden by its setting.
	 */
	private static boolean reachTest, reachAimed, reachHeld, thirdOutlined, scrolled, pushLetGo, armSwung, pushedOnward, guideToggles;
	private static volatile boolean serverSwung;
	private static double reachX, reachY, reachZ, reachDistance, reachHoldDistance, reachUsed;
	private static int outlinesThird, guideAimRows = -1, guideHeldRows = -1, guideOnRows = -1, guideOffRows = -1;
	private static String scrollReport = "not run";
	private static final java.util.Map<String, double[]> SCENE = new java.util.HashMap<>();
	private static final java.util.Map<Integer, double[]> PARTS = new java.util.HashMap<>();
	private static final java.util.Map<String, Double> FURTHEST = new java.util.HashMap<>();
	private static final java.util.Map<Integer, double[]> PARTS_X = new java.util.HashMap<>();
	/** 1.2.3, Dismemberment: a zombie's and a cow's bodies each lost their head and four limbs, and the cuts bled. */
	private static boolean dismembered;
	/** A point behind the camera is not put on the screen for the outline (it was mirrored into view: bones in the sky). */
	private static boolean outlineBehind;
	private static String dismemberReport = "no body checked";
	/** 1.2.3: the cut cow's four legs each have their own skin, so blood on one leg is not on the others (see SkinBands). */
	private static boolean ownSkins;
	private static String ownSkinsReport = "no cow body with blood seen";
	private static long bandsDrawnBefore;
	private static long cutSpraysBefore;
	private static boolean vehiclesGone, boatBody, cartBody, elytraFollows, skeletonLanded, skeletonLoosened, bloodParticles, bloodStains, bloodOnBodies, bloodOnLiving,
			sulfurBlockFollows, screenOpens, translated;
	/** Whether this game version has sulfur cubes (26.2 and later), and its boats' id (one per wood from 1.21.2). */
	private static final boolean HAS_SULFUR_CUBES = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.keySet().stream()
			.anyMatch(id -> id.getPath().equals("sulfur_cube"));
	private static final String BOAT = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.keySet().stream()
			.anyMatch(id -> id.getPath().equals("oak_boat")) ? "minecraft:oak_boat" : "minecraft:boat";
	/** Whether this game version has mannequins (1.21.9 and later). */
	private static final boolean HAS_MANNEQUINS = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.keySet().stream()
			.anyMatch(id -> id.getPath().equals("mannequin"));

	private SelfTest() {
	}

	public static void clientTick(Minecraft minecraft) {
		if (!ENABLED) {
			return;
		}
		ticks++;
		// The steps follow the server's ticks, which stop while the game is paused: a test window in the background
		// must not pause (for this run only, not saved).
		minecraft.options.pauseOnLostFocus = false;
		if (minecraft.level == null || minecraft.player == null) {
			if (ticks % 200 == 0) {
				log("waiting on " + (Compat.screen() == null ? "no screen" : Compat.screen().getClass().getName()));
			}
			// From the title screen, or after 30 seconds on whatever screen a loader put up first (a warning, say)
			if (!opened && (Compat.screen() instanceof TitleScreen || ticks > 600 && !(Compat.screen() instanceof CreateWorldScreen))) {
				opened = true;
				log("title screen reached; creating a world");
				Compat.openCreateWorld(minecraft);
			} else if (!created && Compat.screen() instanceof CreateWorldScreen screen && ++createScreenTicks > 20) {
				created = true;
				((CreateWorldScreenAccessor) screen).frostfleeelib$create();
			}
			if (ticks > 20 * 600) {
				log("FAILED: no world after 10 minutes");
				minecraft.stop();
			}
			return;
		}
		// The steps follow the game's own (server) ticks: on a busy machine the server can fall behind the client, and its
		// commands land late.
		MinecraftServer server = minecraft.getSingleplayerServer();
		if (startServerTick < 0) {
			startServerTick = server.getTickCount();
		}
		int now = server.getTickCount() - startServerTick + 1;
		if (screenOpenedAt >= 0 && ticks - screenOpenedAt >= 5) {
			screenOpens = Compat.screen() != null && Compat.screen() == settingsShown;
			log("settings screen open: " + screenOpens);
			Compat.setScreen(null);
			screenOpenedAt = -1;
		}
		// A pause (the test window losing focus at a bad moment) would stop the server's ticks for good.
		if (Compat.screen() instanceof net.minecraft.client.gui.screens.PauseScreen) {
			Compat.setScreen(null);
		}
		// Held up in the air on the ticks no step runs too: the steps can wait a second for a busy server, and the player fell
		// five blocks meanwhile, so the far hold took the body from there (Forge 1.21.5 gate of 2026-12-14).
		if (reachTest && handled != null) {
			minecraft.player.setPos(reachX, reachY, reachZ);
			minecraft.player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
		}
		PiecesTest.keepInPlace(minecraft);
		// A step's commands to the server must be done before the next step runs: the steps wait for them, at most five
		// seconds each time, and the steps after keep their spacing.
		if (now > inWorld && SERVER_PENDING.get() > 0 && serverWaits < 100) {
			serverWaits++;
			startServerTick = server.getTickCount() + 1 - inWorld;
			now = inWorld;
			if (serverWaits == 1 || serverWaits % 20 == 0) {
				log("step " + inWorld + ": waiting for the server to run " + SERVER_PENDING.get() + " task(s)");
			}
		} else if (SERVER_PENDING.get() == 0) {
			serverWaits = 0;
		}
		// The far hold (step 702 on) needs the reach of 12 that the server gave at 698 to have reached the client. A busy
		// client can hear of it later than four ticks (once in 192 games, 2026-12-07): the steps wait for it, at most five
		// seconds, and the steps after it keep their spacing.
		if (inWorld == 701 && now > inWorld && clientWaits < 100 && BodyHandling.reach(minecraft.player) < 11.9) {
			clientWaits++;
			startServerTick = server.getTickCount() + 1 - inWorld;
			now = inWorld;
			if (clientWaits == 1) {
				log("waiting for the client to hear of the reach of 12");
			}
		}
		// The flicker watch (GitHub issue 7: bodies flickered with VulkanMod): after the result, with its own bodies lying in
		// front of the camera (steps 795 on), the world is frozen and the camera held still for three seconds, while
		// test-screen-capture.ps1 takes the screen to find a body drawn on some frames and not others. It comes after every
		// check, so it cannot change one (at step 136 it once did: the bodies falling into lava then were thrown off).
		if (FLICKER_WATCH && inWorld == FLICKER_WATCH_STEP && now > inWorld && !flickerWatched) {
			if (flickerWatchUntil < 0) {
				flickerWatchUntil = System.currentTimeMillis() + 3000;
				run(server, "tick freeze");
				log("flicker watch");
			}
			if (System.currentTimeMillis() >= flickerWatchUntil) {
				run(server, "tick unfreeze");
				flickerWatched = true;
			}
			startServerTick = server.getTickCount() + 1 - inWorld;
			now = inWorld;
		}
		// The player dies burning just after step 318 (see case 316): the client must have seen the fire before the death,
		// or the body has none to keep. A client behind the server heard of both at once (2026-12-12, NeoForge 26.2: the
		// game mode change of step 314 arrived only at 318). The steps wait for it, at most five seconds, and keep their
		// spacing after; a fire that never shows still fails the check.
		if (inWorld == 317 && now > inWorld && fireWaits < 100 && !minecraft.player.isOnFire()) {
			fireWaits++;
			startServerTick = server.getTickCount() + 1 - inWorld;
			now = inWorld;
			if (fireWaits == 1) {
				log("waiting for the client to see the player burning");
			}
		}
		if (PIECES && inWorld >= 60) {
			if (now > inWorld && PiecesTest.tick(minecraft, server)) {
				log("PIECES RESULT " + (PiecesTest.passed() ? "PASS" : "FAIL"));
				minecraft.stop();
			}
			startServerTick = server.getTickCount() + 1 - inWorld;
			return;
		}
		// Bodies that came apart, handled piece by piece (PiecesTest): it takes as many ticks as it has pieces to hold, so the
		// steps wait for it, between the last of the others and the result.
		if (inWorld == 789 && now > inWorld && !PiecesTest.tick(minecraft, server)) {
			startServerTick = server.getTickCount() + 1 - inWorld;
			now = inWorld;
		}
		// One step a client tick at most: when the client falls behind, steps run together would kill the mobs before it
		// has seen them.
		if (inWorld < now) {
			inWorld++;
			step(minecraft, server, inWorld);
		}
	}

	/** Changes a setting for this run, and keeps it changed if the settings are reloaded. */
	static void tune(java.util.function.Consumer<com.frostfleee.lib.core.RagdollConfig> change) {
		TUNING.add(change);
		change.accept(ConfigStore.get());
		tuned = ConfigStore.get();
	}

	/** RAGDOLL_CRUSH=1: instead of the self-test, many dead horses next to dead wolves, to see bodies pressed into others. */
	private static final boolean CRUSH = System.getenv("RAGDOLL_CRUSH") != null;

	/** RAGDOLL_PIECES=1: instead of the self-test, only its check of bodies that came apart (PiecesTest). */
	private static final boolean PIECES = System.getenv("RAGDOLL_PIECES") != null;

	private static void crushStep(Minecraft minecraft, MinecraftServer server, int inWorld) {
		switch (inWorld) {
			case 1 -> log("in world (crush run)");
			case 60 -> {
				run(server, "gamerule doMobLoot false", "gamerule mob_drops false", "time set noon", "weather clear", "difficulty easy", "gamemode creative @a");
				run(server, "execute at @p positioned ~ 200 ~ rotated ~ 0 run fill ^-16 ^ ^-2 ^16 ^ ^30 minecraft:stone",
						"execute at @p positioned ~ 201 ~ rotated ~ 0 run fill ^-16 ^ ^-2 ^16 ^10 ^30 minecraft:air",
						"execute as @p at @p run tp @s ~ 201 ~ ~ 25");
				// Rows of a horse and a wolf side by side, 2.5 blocks apart as in the self-test's rows of mobs.
				for (int row = 0; row < 6; row++) {
					for (int pair = 0; pair < 5; pair++) {
						double x = -14.0 + pair * 6.0, z = 2.0 + row * 4.5;
						run(server, String.format(java.util.Locale.ROOT, "execute at @p positioned ~ 201 ~ rotated ~ 0 run summon minecraft:horse ^%.1f ^ ^%.1f {NoAI:1b}", x, z),
								String.format(java.util.Locale.ROOT, "execute at @p positioned ~ 201 ~ rotated ~ 0 run summon minecraft:wolf ^%.1f ^ ^%.1f {NoAI:1b}", x + 2.5, z));
					}
				}
			}
			case 100 -> run(server, "execute at @p run kill @e[type=!minecraft:player,distance=..40]");
			// The self-test moves the player like this (to walk through a body, then home again), and bodies were
			// flung around those moments.
			case 150, 210, 270, 330 -> {
				homeX = minecraft.player.getX();
				homeY = minecraft.player.getY();
				homeZ = minecraft.player.getZ();
				jump(minecraft, server, homeX + 6.0, homeY, homeZ + 12.0);
			}
			case 180, 240, 300, 360 -> jump(minecraft, server, homeX, homeY, homeZ);
			case 500 -> {
				log("CRUSH RESULT: " + PoseWatch.jumps + " jumps, " + PoseWatch.shakes + " shakes, " + PoseWatch.mismatches + " misplaced, fastest turn "
						+ Math.round(PoseWatch.fastest) + " degrees a tick");
				minecraft.stop();
			}
			default -> {
			}
		}
	}

	/**
	 * The commands that place the scene's piston just behind its body, facing south (at the block before the body's
	 * northernmost part, so no part of the body is inside the piston), with a redstone block under it.
	 */
	private static String[] pistonAt() {
		double[] at = SCENE.get("piston");
		double[] along = at == null ? null : PARTS.get((int) at[3]);
		if (at == null || along == null) {
			return new String[0];
		}
		int first = 0;
		for (int k = 1; k < along.length; k++) {
			if (along[k] < along[first]) {
				first = k;
			}
		}
		int x = (int) Math.floor(PARTS_X.get((int) at[3])[first]), z = (int) Math.floor(along[first] - 0.4) - 1;
		pistonPlaced = new int[] {x, 231, z};
		PISTON_TRACE.setLength(0);
		com.frostfleee.lib.world.Pistons.driven = 0;
		com.frostfleee.lib.world.Pistons.TRACE.setLength(0);
		PISTON_TRACE.append(String.format(java.util.Locale.ROOT, "piston at %d 231 %d for part %d at x %.2f z %.2f", x, z, first, PARTS_X.get((int) at[3])[first], along[first]));
		return new String[] {"setblock " + x + " 231 " + z + " minecraft:piston[facing=south]", "setblock " + x + " 230 " + z + " minecraft:redstone_block"};
	}

	/** Where the scene's piston was placed (x, y, z), and what the piston did each tick, for the log when it pushes short. */
	private static int[] pistonPlaced;
	private static boolean hitchPushed;
	/**
	 * A zombie killed while this client is frozen for 1.5 seconds: the server kills it and, 20 ticks later, removes it
	 * before this client draws it dead. In the library gate's Fabric 1.21.8 game of 2026-12-02 19:19 a busy client met
	 * fourteen mobs that way, and none got a body.
	 */
	private static int stallId = -1;
	private static boolean stallBody;
	private static final StringBuilder PISTON_TRACE = new StringBuilder();

	/** Each tick after the piston is powered: its block and the block in front (moving, and how far), and the body's nearest part. */
	private static void pistonWatch(Minecraft minecraft, int inWorld) {
		if (pistonPlaced == null || inWorld > 612 && inWorld < 772 || PISTON_TRACE.length() > 4000) {
			return;
		}
		PISTON_TRACE.append(" | t").append(inWorld).append(' ');
		for (int dz = 0; dz <= 1; dz++) {
			var pos = new net.minecraft.core.BlockPos(pistonPlaced[0], pistonPlaced[1], pistonPlaced[2] + dz);
			var entity = minecraft.level.getBlockEntity(pos);
			PISTON_TRACE.append(dz == 0 ? "piston " : "front ").append(minecraft.level.getBlockState(pos).getBlock().getDescriptionId().replace("block.minecraft.", ""));
			if (entity instanceof net.minecraft.world.level.block.piston.PistonMovingBlockEntity moving) {
				PISTON_TRACE.append(String.format(java.util.Locale.ROOT, " moving %.2f", moving.getProgress(1.0F)));
			}
			PISTON_TRACE.append("; ");
		}
		PISTON_TRACE.append("driven ").append(com.frostfleee.lib.world.Pistons.driven);
		if (!com.frostfleee.lib.world.Pistons.TRACE.isEmpty()) {
			PISTON_TRACE.append("; pushes: ").append(com.frostfleee.lib.world.Pistons.TRACE);
			com.frostfleee.lib.world.Pistons.TRACE.setLength(0);
		}
		double[] at = SCENE.get("piston");
		for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
			if (at != null && ragdoll.entity.getId() == (int) at[3] && ragdoll.built()) {
				int near = 0;
				for (int k = 1; k < ragdoll.bodies.length; k++) {
					if (ragdoll.bodies[k].z < ragdoll.bodies[near].z) {
						near = k;
					}
				}
				var b = ragdoll.bodies[near];
				PISTON_TRACE.append(String.format(java.util.Locale.ROOT, "; part %d at %.2f %.2f %.2f half %.2f %.2f %.2f v %.2f asleep %s",
						near, b.x, b.y, b.z, b.hx, b.hy, b.hz, b.vz, ragdoll.island.asleep));
			}
		}
	}

	/** For the scene's bodies, the furthest each got from where it lay while the blast, the wind and the piston acted. */
	private static void trackScene() {
		for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
			if (!ragdoll.built()) {
				continue;
			}
			for (var entry : SCENE.entrySet()) {
				double[] was = entry.getValue();
				if ((int) was[3] != ragdoll.entity.getId()) {
					continue;
				}
				var t = ragdoll.bodies[ragdoll.torso];
				double dx = t.x - was[0], dy = t.y - was[1], dz = t.z - was[2];
				FURTHEST.merge(entry.getKey(), Math.sqrt(dx * dx + dy * dy + dz * dz), Math::max);
				double[] along = PARTS.get(ragdoll.entity.getId());
				for (int k = 0; along != null && k < along.length && k < ragdoll.bodies.length; k++) {
					FURTHEST.merge(entry.getKey() + " part", ragdoll.bodies[k].z - along[k], Math::max);
				}
			}
		}
	}

	private static void step(Minecraft minecraft, MinecraftServer server, int inWorld) {
		if (inWorld > 600 && inWorld <= 640 || inWorld > 772 && inWorld < 790) {
			trackScene();
			pistonWatch(minecraft, inWorld);
		}
		if (CRUSH) {
			crushStep(minecraft, server, inWorld);
			return;
		}
		if (TerrainTest.ENABLED) {
			TerrainTest.step(minecraft, server, inWorld);
			return;
		}
		if (FallTest.ENABLED) {
			FallTest.step(minecraft, server, inWorld);
			return;
		}
		if (tuned != null && ConfigStore.get() != tuned) {
			log("settings reloaded from the file; this run's " + TUNING.size() + " changes put back");
			for (java.util.function.Consumer<com.frostfleee.lib.core.RagdollConfig> change : TUNING) {
				change.accept(ConfigStore.get());
			}
			tuned = ConfigStore.get();
		}
		// The zombie's body is built on the first frame this client draws it dying, which can be several ticks after the
		// server killed it: it is looked for every tick until it is there. Only that zombie (known by its UUID): picking
		// "the newest zombie body" once took another one, and the player was sent off to the wrong place.
		if (inWorld > 215 && inWorld <= 250 && farZombie == null) {
			for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
				if (ragdoll.built() && FAR_UUID.equals(ragdoll.entity.getUUID())) {
					farBody = ragdoll;
					farZombie = ragdoll.entity;
					run(server, "execute as @p at @p run tp @s ~ ~ ~90");
					log("the zombie's body found at step " + inWorld + "; the player sent 90 blocks on");
					break;
				}
			}
		}
		// The body is carried there once this client has the chunk it goes to: a body in a chunk that is not loaded is
		// let go at once, as it should be, and on a slow run the chunk came in a few ticks after the player.
		if (farBody != null && !farMoved && inWorld <= 255) {
			var torso = farBody.bodies[farBody.torso];
			if (minecraft.level.getChunkSource().hasChunk(net.minecraft.util.Mth.floor(torso.x) >> 4, net.minecraft.util.Mth.floor(torso.z + 90.0) >> 4)) {
				farBody.moveForTest(0.0, 0.0, 90.0);
				farMoved = true;
				log("the zombie's body carried 90 blocks at step " + inWorld);
			}
		}
		// If the carried body is gone before step 280, why.
		if (farMoved && !farGoneLogged && inWorld < 280 && !PhysicsHost.INSTANCE.ragdolls().contains(farBody)) {
			farGoneLogged = true;
			var torso = farBody.bodies[farBody.torso];
			log("the carried body is gone at step " + inWorld + ": failed " + farBody.failed + ", let go " + farBody.retired + ", zombie removed "
					+ farZombie.isRemoved() + " (" + farZombie.getRemovalReason() + "), its chunk loaded "
					+ minecraft.level.getChunkSource().hasChunk(net.minecraft.util.Mth.floor(torso.x) >> 4, net.minecraft.util.Mth.floor(torso.z) >> 4));
		}
		// Its body's draws are counted from when the zombie itself is gone (deathTime 20), to step 280.
		if (inWorld >= 240 && inWorld < 270 && farMoved && farStart < 0 && farZombie.isRemoved()) {
			farStart = inWorld;
			farDrawsBefore = PhysicsPoseApplier.writes;
		}
		// Noted as they appear: when the physics runs over its time it lets the oldest bodies go, as it is meant to, and a
		// body that has gone by the later checks was still made.
		if (inWorld > 96 && inWorld < 140) {
			// The stage's dying mobs that have no body yet, for the report when one never gets one.
			for (net.minecraft.world.entity.Entity entity : minecraft.level.entitiesForRendering()) {
				if (entity instanceof net.minecraft.world.entity.LivingEntity living && !(entity instanceof net.minecraft.world.entity.player.Player)
						&& living.isDeadOrDying() && entity.distanceTo(minecraft.player) < 20 && !RagdollTracker.INSTANCE.drawsBody(living)) {
					String id = EntityFilter.idOf(living.getType()).replace("minecraft:", "");
					String first = DEAD_WITHOUT_BODY.get(id);
					String now = "step " + inWorld + " deathTime " + living.deathTime;
					DEAD_WITHOUT_BODY.put(id, (first == null ? now : first.split(" to ")[0]) + " to " + now);
				}
			}
			for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
				riderBody |= ragdoll.seatThrow != null && ragdoll.built();
				notice(ragdoll);
				if (ragdoll.built()) {
					String id = EntityFilter.idOf(ragdoll.entity.getType()).replace("minecraft:", "");
					missing.remove(id.equals("slime") ? "slime{Size:1}" : id);
				}
			}
		}
		// The skeletons killed at step 100 are watched until their bodies go (100 ticks after death): this client sees a
		// death a few ticks after the server, and builds the body when the dying mob is first drawn.
		if (inWorld > 140 && inWorld < 200) {
			for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
				if (ragdoll.special != null && "minecraft:skeleton".equals(EntityFilter.idOf(ragdoll.entity.getType()))) {
					notice(ragdoll);
				}
			}
		}
		if (inWorld == 199) {
			skeletonLanded |= SpecialBodies.landedSkeletons > 0;
			skeletonLoosened |= SpecialBodies.loosenedSkeletons > 0;
			log("skeletons: broke on landing " + skeletonLanded + ", let go in the air 1.5 seconds after death " + skeletonLoosened);
		}
		if (inWorld > 288 && inWorld < 400 && (kneeBody != null || inWorld <= 312)) {
			if (kneeWatched == null) {
				for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
					// Not a zombie killed with Dismemberment on, on the same floor: its knees and elbows are on limbs that came
					// off, and which zombie was taken depended on the order of the list (2026-12-07).
					if (ragdoll.built() && !ragdoll.failed && ragdoll.partsOff == 0 && "minecraft:zombie".equals(EntityFilter.idOf(ragdoll.entity.getType()))
							&& ragdoll.entity.getY() > 318.0) {
						kneeWatched = ragdoll;
					}
				}
			}
			if (kneeWatched != null && !kneeWatched.failed) {
				double[] outside = {0.0};
				kneeWatched.hinges(outside);
				if (outside[0] > 9.0 && outside[0] > kneeLandingWorst) {
					// Rarely far past (13.7 once in about 200 games, 2026-12-07): what every part was doing then.
					log(String.format(java.util.Locale.ROOT, "a knee or elbow %.1f degrees past its limit at step %d, %d physics ticks with the lightest solve so far",
							outside[0], inWorld, PhysicsHost.strainedTicks));
					kneeWatched.dumpOnce("knee or elbow far past its limit at step " + inWorld);
				}
				kneeLandingWorst = Math.max(kneeLandingWorst, outside[0]);
			}
		}
		// The zombie with knees and elbows, once its body rests, or at step 400 (5.6 s after death, long past the landing;
		// in about 1 game in 12 it still creeps then): all four, each near its limits. A zombie drawn from a resource pack's
		// model (EMF) keeps its limbs straight, so it must have none: a limb split only partly would show here.
		if (kneeBody != null && (kneeBody.island.asleep || inWorld >= 400)) {
			double[] outside = {0.0};
			int hinges = kneeBody.failed ? 0 : kneeBody.hinges(outside);
			// While landing, a busy game (two substeps) may go a little further than at rest (KneeLandingTest).
			kneesFine = kneeBody.packModel ? !kneeBody.failed && hinges == 0 : hinges == 4 && outside[0] < 8.0 && kneeLandingWorst < 12.0;
			log(String.format(java.util.Locale.ROOT, "its knees and elbows from its death to now: at most %.1f degrees past a limit in the physics", kneeLandingWorst));
			if (kneeBody.packModel) {
				log("its body is a resource pack's model: its limbs stay straight, " + hinges + " knees and elbows");
			}
			log(String.format(java.util.Locale.ROOT, "its knees and elbows at rest (step %d, asleep %s): %d, at most %.1f degrees past a limit in the physics",
					inWorld, kneeBody.island.asleep, hinges, outside[0]));
			kneeBody = null;
		}
		if (inWorld > 313 && inWorld <= 319 && !(dismembered && ownSkins)) {
			// The two bodies killed with Dismemberment on, on the floor above the build limit: each loses its head, arms
			// and legs (a zombie's two arms and two legs, a cow's four legs), five parts, every one let go of its body.
			int zombie = -1, cow = -1, hinges = 0;
			boolean loose = true;
			for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
				if (!ragdoll.built() || ragdoll.failed || ragdoll.partsOff == 0 || ragdoll.entity.getY() < 318.0) {
					continue;
				}
				String id = EntityFilter.idOf(ragdoll.entity.getType());
				if (id.equals("minecraft:zombie")) {
					zombie = ragdoll.partsOff;
				} else if (id.equals("minecraft:cow")) {
					cow = ragdoll.partsOff;
				}
				// Knees and Elbows is on here: with Dismemberment it has no effect (a limb comes off as one piece).
				for (com.frostfleee.lib.physics.Joint joint : ragdoll.island.joints) {
					if (joint.type == com.frostfleee.lib.physics.Joint.Type.HINGE) {
						hinges++;
					}
				}
				for (com.frostfleee.lib.physics.Joint cut : ragdoll.cuts) {
					loose &= cut.broken && ragdoll.roles != null && com.frostfleee.lib.world.Dismemberment.comesOff(ragdoll.roles[java.util.Arrays.asList(ragdoll.bodies).indexOf(cut.b)]);
				}
			}
			for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
				if (!ownSkins && ragdoll.built() && !ragdoll.failed && ragdoll.bloodPainted() && ragdoll.entity.getY() >= 318.0
						&& EntityFilter.idOf(ragdoll.entity.getType()).equals("minecraft:cow")) {
					// A cow's legs share one patch of its texture: its skin is stacked once per leg, and the three
					// stacked copies bleed differently from the first, and are drawn.
					int[] bands = ragdoll.skinBandReport();
					long drawnNow = SkinBands.drawn - bandsDrawnBefore;
					ownSkins = bands[0] >= 4 && bands[1] == bands[0] - 1 && drawnNow > 0;
					ownSkinsReport = "cow skin bands " + bands[0] + ", bands with their own blood " + bands[1] + ", drawn from bands " + drawnNow + " times";
				}
			}
			long sprays = Blood.cutSprays - cutSpraysBefore;
			dismembered = zombie == 5 && cow == 5 && loose && sprays >= 10 && hinges == 0 && ConfigStore.get().kneesAndElbows && outlineBehind;
			dismemberReport = "zombie " + zombie + " parts off, cow " + cow + " parts off, all let go " + loose + ", cuts that bled " + sprays
					+ ", knees and elbows with Knees and Elbows on " + hinges + "; outline leaves out what is behind the camera " + outlineBehind;
		}
		if (pushed != null && inWorld > 150 && inWorld <= 177) {
			// 0.15 blocks a tick, a walk, from two blocks before the body's middle to two past it
			minecraft.player.setPos(pushFromX + (inWorld - 150) * 0.15, pushY, pushFromZ);
			// What the body saw of the walk, tick by tick (logged when it was not pushed).
			var torso = pushed.bodies[pushed.torso];
			double nearest = Double.MAX_VALUE;
			for (var b : pushed.bodies) {
				nearest = Math.min(nearest, Math.hypot(b.x - minecraft.player.getX(), b.z - minecraft.player.getZ()));
			}
			if (WALK_TRACE.length() < 6000) {
				WALK_TRACE.append(String.format(java.util.Locale.ROOT, " | s%d c%d player %.2f %.2f %.2f step %.2f, walkers %d, nearest part %.2f, torso %.2f %.2f %.2f, asleep %b, remote %b, failed %b",
						inWorld, ticks, minecraft.player.getX(), minecraft.player.getY(), minecraft.player.getZ(), minecraft.player.getX() - minecraft.player.xo,
						pushed.walkers == null ? -1 : pushed.walkers.size(), nearest, torso.x, torso.y, torso.z, pushed.island.asleep, pushed.remote != null, pushed.failed));
			}
		}
		// The boat, the minecart and the living mount go once their riders' bodies were seen. A client that lags hears of a
		// vehicle's end together with its rider's death, and a rider whose vehicle is gone is no rider any more.
		if (!vehiclesGone && inWorld >= 101 && inWorld <= 130 && (boatBody && cartBody && riderBody || inWorld == 130)) {
			vehiclesGone = true;
			run(server, "kill @e[tag=vehicle]");
		}
		if (reachTest && handled != null) {
			// Hovering above the body, out of the old reach, looking down at it.
			minecraft.player.setPos(reachX, reachY, reachZ);
			minecraft.player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
			var t = handled.bodies[handled.torso];
			if (inWorld <= 706) {
				// Until it is taken hold of: at its torso, where no limb is in the way (torsoAim).
				double[] aim = torsoAim(minecraft, handled);
				face(minecraft, aim[0], aim[1], aim[2]);
			} else {
				face(minecraft, t.x, t.y, t.z);
			}
		}
		if (reachTest && inWorld >= 750 && inWorld < 770 && guideOffRows < 0 && handled != null && BodyHandling.target() == handled.entity.getId()) {
			// The pushed body is looked at: the guide with its
			// setting on and off, read in the same tick so the body cannot leave the look in between.
			guideOnRows = BodyHandling.hints().size();
			ConfigStore.get().bodyInteractionsGuide = false;
			guideOffRows = BodyHandling.hints().size();
			ConfigStore.get().bodyInteractionsGuide = true;
		}
		if (handHolding) {
			// The left mouse button stays down while the body is carried.
			minecraft.options.keyAttack.setDown(true);
			if (inWorld >= 652 && inWorld < 664) {
				// Turning to the right, three degrees a tick: the body held swings round in front of the player.
				minecraft.player.setYRot(minecraft.player.getYRot() + 3.0F);
			}
		}
		if ((inWorld == 700 || inWorld == 703 || inWorld == 706 || inWorld == 711) && !FIRE_SPOTS.isEmpty()) {
			// Where each body lies and what the client sees in the block put on it (a check that fails says why).
			StringBuilder seen = new StringBuilder("corpse fire, step " + inWorld + ":");
			for (int[] spot : FIRE_SPOTS) {
				String where = "no body";
				for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
					if (ragdoll.entity.getId() == spot[3] && ragdoll.built()) {
						var torso = ragdoll.bodies[ragdoll.torso];
						where = String.format(java.util.Locale.ROOT, "torso (%.2f %.2f %.2f)", torso.x, torso.y, torso.z);
					}
				}
				seen.append(' ').append(spot[3] == firePig ? "pig" : spot[3] == fireCow ? "cow" : "sheep")
						.append(" burning ").append(RagdollTracker.INSTANCE.burning(spot[3])).append(", ").append(where).append(", block ")
						.append(minecraft.level.getBlockState(new net.minecraft.core.BlockPos(spot[0], spot[1], spot[2]))).append(';');
			}
			log(seen.toString());
		}
		switch (inWorld) {
			case 1 -> {
				log("in world");
				// RAGDOLL_KNEES=1: every body in this run has knees and elbows (for this run only, not saved).
				tune(c -> c.kneesAndElbows = System.getenv("RAGDOLL_KNEES") != null);
				// Blood is off by default; this run checks it (for this run only, not saved).
				tune(c -> c.blood = true);
			}
			case 60 -> {
				log("player at " + minecraft.player.blockPosition());
				run(server, "gamerule doMobLoot false", "gamerule mob_drops false", "gamerule doTileDrops false", "gamerule block_drops false", "time set noon", "weather clear", "difficulty easy",
						"gamemode creative @a");
				// A stone stage up in the sky, the player standing on it looking at it, so every world gives the same scene
				// (a world can put the player in a forest, on an iceberg or by water, with its land still loading). The air above
				// it is cleared: a world that put the player on a mountain at y 184 (the Ragdoll Deaths gate's NeoForge 1.21.11
				// game of 2026-12-03) had rock through the stage, and the enderman, stuck in it, teleported away before the kill.
				run(server, "execute at @p positioned ~ 200 ~ rotated ~ 0 run fill ^-10 ^ ^-2 ^10 ^ ^14 minecraft:stone",
						"execute at @p positioned ~ 201 ~ rotated ~ 0 run fill ^-12 ^ ^-3 ^12 ^12 ^20 minecraft:air",
						"execute as @p at @p run tp @s ~ 201 ~ ~ 25");
				for (int i = 0; i < MOBS.length; i++) {
					String[] mob = MOBS[i].split("[{]", 2);
					String nbt = mob.length > 1 ? "{NoAI:1b," + mob[1] : "{NoAI:1b}";
					// The cow is walked through at step 150: it dies 2 ticks after the rest (step 102), so its body is the
					// newest. Bodies were let go for time, oldest first, until 1.2.3, and in one game of 2026-11-30 the cow, built first of the
					// kill, was let go before the walk.
					if (mob[0].equals("cow")) {
						nbt = "{NoAI:1b,Tags:[\"walk\"]}";
					}
					// The skeleton that must come apart where it lands dies with the cow, for the same reason: in the Ragdoll
					// Deaths gate's NeoForge 26.3 game of 2026-12-02, killed second of the batch, it was let go for time before
					// it landed.
					if (mob[0].equals("skeleton")) {
						nbt = "{NoAI:1b,Tags:[\"land\"]}";
					}
					// two rows of eight, 2.5 blocks apart, all on the stage; the last one of the second row would stand by the lava
					// pit, so the pig (GitHub issue 9) stands between the rows, at their left end, in the camera's view
					boolean corner = i == 15;
					run(server, String.format(java.util.Locale.ROOT, "execute at @p positioned ~ 201 ~ rotated ~ 0 run summon minecraft:%s ^%.2f ^ ^%.1f %s", mob[0],
							corner ? -7.5 : (i % 8) * 2.5 - 8.75, corner ? 9.0 : i < 8 ? 7.0 : 11.0, nbt));
				}
				// A skeleton on a skeleton horse, a mannequin, and a lava pit in the stage's corner (stone under it) with an
				// armored zombie in it that the lava cannot kill before the others die.
				run(server, "execute at @p positioned ~ 201 ~ rotated ~ 0 run summon minecraft:skeleton_horse ^-6 ^ ^14 {NoAI:1b,Tags:[\"vehicle\"],Passengers:[{id:\"minecraft:skeleton\",NoAI:1b,Tags:[\"rider\"]}]}",
						"execute at @p positioned ~ 201 ~ rotated ~ 0 run summon minecraft:mannequin ^-9 ^ ^14",
						"execute at @p positioned ~ 199 ~ rotated ~ 0 run fill ^7 ^ ^12 ^9 ^ ^14 minecraft:stone",
						"execute at @p positioned ~ 200 ~ rotated ~ 0 run fill ^7 ^ ^12 ^9 ^ ^14 minecraft:lava",
						"execute at @p positioned ~ 201 ~ rotated ~ 0 run summon minecraft:zombie ^8 ^ ^13 {NoAI:1b,Tags:[\"lava\"],active_effects:[{id:\"minecraft:fire_resistance\",duration:2000}]}",
						"item replace entity @e[tag=lava] armor.head with minecraft:netherite_helmet",
						"item replace entity @e[tag=lava] armor.chest with minecraft:iron_chestplate",
						"item replace entity @e[tag=lava] weapon.mainhand with minecraft:iron_sword",
						// A second lava pit, with a horse that has white markings (the second skin must burn too).
						"execute at @p positioned ~ 199 ~ rotated ~ 0 run fill ^1 ^ ^13 ^5 ^ ^14 minecraft:stone",
						"execute at @p positioned ~ 200 ~ rotated ~ 0 run fill ^1 ^ ^13 ^5 ^ ^14 minecraft:lava",
							"execute at @p positioned ~ 201 ~ rotated ~ 0 run summon minecraft:horse ^3 ^ ^13.5 {NoAI:1b,Variant:259,active_effects:[{id:\"minecraft:fire_resistance\",duration:2000}]}");
					// 1.2.1: a zombie villager in a boat and a drowned in a minecart (both die seated, killed before the rest), a husk
					// wearing an elytra, and a skeleton in the air past the stage's far edge, with 100 blocks of nothing under it: 4 blocks
					// out and 3 up, as a body that dies with no blow tips over as it falls and, 3 out and 1 up, once caught the stage's edge
					// on its way down (further out, it can be past what the test's client draws, and never get a body). All of
					// them well inside the camera's view: a dying mob gets its body when it is first drawn.
					run(server, "execute at @p positioned ~ 201 ~ rotated ~ 0 run summon " + BOAT + " ^-2 ^ ^4 {Tags:[\"vehicle\"],Passengers:[{id:\"minecraft:zombie_villager\",NoAI:1b,Tags:[\"seated\"]}]}",
							"execute at @p positioned ~ 201 ~ rotated ~ 0 run summon minecraft:minecart ^2 ^ ^4 {Tags:[\"vehicle\"],Passengers:[{id:\"minecraft:drowned\",NoAI:1b,Tags:[\"seated\"]}]}",
							"execute at @p positioned ~ 201 ~ rotated ~ 0 run summon minecraft:husk ^-5 ^ ^5.5 {NoAI:1b,Tags:[\"winged\"]}",
							"item replace entity @e[tag=winged] armor.chest with minecraft:elytra",
							// The fall below it is cleared too: a world that put the player on a mountain at y 226 (the Ragdoll
							// Deaths gate's Quilt 1.21.9 game of 2026-12-08) had rock up to the stage's height there, and the
							// skeleton landed on it 11 ticks after death instead of falling on (31 blocks: a fall of 1.5 s is 15).
							"execute at @p positioned ~ 170 ~ rotated ~ 0 run fill ^-4 ^ ^15 ^4 ^30 ^23 minecraft:air",
							"execute at @p positioned ~ 204 ~ rotated ~ 0 run summon minecraft:skeleton ^ ^ ^18 {NoAI:1b}");
					if (HAS_SULFUR_CUBES) {
						run(server, "execute at @p positioned ~ 201 ~ rotated ~ 0 run summon minecraft:sulfur_cube ^5 ^ ^5.5 {NoAI:1b,Tags:[\"holding\"]}",
								"item replace entity @e[tag=holding] armor.body with minecraft:gold_block");
					}
			}
			// Every mob gets three arrows stuck in it, as if it had been shot.
			case 90 -> stickArrows(server, 3);
			// A summon that did not land (it happened once, with no error) is logged and tried again before the kill.
			case 80 -> {
				boolean there = false;
				for (net.minecraft.world.entity.Entity entity : minecraft.level.entitiesForRendering()) {
					there |= EntityFilter.idOf(entity.getType()).equals("minecraft:mannequin");
				}
				if (HAS_MANNEQUINS && !there) {
					log("no mannequin after the summon; summoning it again");
					run(server, "execute at @p positioned ~ 201 ~ rotated ~ 0 run summon minecraft:mannequin ^-9 ^ ^14");
				}
			}
			// The rider first, so that it dies still seated on its living mount.
			case 96 -> run(server, "kill @e[tag=rider]", "kill @e[tag=seated]");
			case 97, 98 -> {
				// The seated mobs as the client sees them while they die: still in their seats, and what the tracker made.
				for (net.minecraft.world.entity.Entity entity : minecraft.level.entitiesForRendering()) {
					String id = EntityFilter.idOf(entity.getType());
					if (entity instanceof net.minecraft.world.entity.LivingEntity living && (id.equals("minecraft:zombie_villager") || id.equals("minecraft:drowned"))) {
						log("seated " + EntityFilter.idOf(living.getType()) + ": vehicle " + (living.getVehicle() == null ? "none" : EntityFilter.idOf(living.getVehicle().getType()))
								+ ", dying " + living.isDeadOrDying() + ", " + RagdollTracker.INSTANCE.describe(living));
					}
				}
			}
			case 99 -> {
				StringBuilder seen = new StringBuilder();
				for (net.minecraft.world.entity.Entity entity : minecraft.level.entitiesForRendering()) {
					if (entity.distanceTo(minecraft.player) < 20 && entity instanceof net.minecraft.world.entity.LivingEntity)
					seen.append(' ').append(EntityFilter.idOf(entity.getType()));
				}
				log("entities before the kill:" + seen);
				noArrowsOnLiving = StuckArrows.livingDraws == 0;
				log("arrows drawn on living mobs with the setting off: " + StuckArrows.livingDraws);
			}
			case 100 -> run(server, "execute at @p run kill @e[type=!minecraft:player,tag=!vehicle,tag=!walk,tag=!land,distance=..20]");
			case 102 -> run(server, "kill @e[tag=walk]", "kill @e[tag=land]");
			// The living mobs by the camera are hurt, to show their wounds (with Blood on).
			case 105 -> run(server, "execute at @p run damage @e[type=minecraft:cow,distance=..20,limit=1,sort=nearest] 8");
			// Living mobs of kinds that have a body lying on the stage, close to the camera for the screenshots: a kind's
			// model is shared, and a body's pose must not show on the living (on 1.21 it did).
			case 104 -> {
				String[] living = {"cow", "horse", "wolf", "villager"};
				for (int i = 0; i < living.length; i++) {
					run(server, String.format(java.util.Locale.ROOT, "execute at @p positioned ~ 201 ~ rotated ~ 0 run summon minecraft:%s ^%.1f ^ ^4 {NoAI:1b}",
							living[i], i * 2.0 - 3.0));
				}
			}
			// The dead player's knees and elbows are held bent for its screenshot, sleeves, trouser legs and arrows included.
			case 365 -> com.frostfleee.lib.core.LimbBend.testDegrees = 100.0;
			case 375 -> com.frostfleee.lib.core.LimbBend.testDegrees = Double.NaN;
			case 106, 115, 135, 370 -> {
				Compat.screenshot();
				log("screenshot taken");
			}
			case 140 -> {
				report(minecraft);
				// Before 1.21.2 each layer asks for the red tint itself (LivingEntityRenderer's static (LivingEntity, float)
				// overlay method): the villager's body, its clothes a layer, must have had it taken off more than once a
				// draw (Ragdoll Deaths GitHub issue 10: it lay red in its clothes).
				boolean layersAskForTint = java.util.Arrays.stream(net.minecraft.client.renderer.entity.LivingEntityRenderer.class.getDeclaredMethods())
						.anyMatch(m -> java.lang.reflect.Modifier.isStatic(m.getModifiers()) && m.getReturnType() == int.class
								&& java.util.Arrays.equals(m.getParameterTypes(), new Class<?>[] {net.minecraft.world.entity.LivingEntity.class, float.class}));
				// Entity Texture Features (with AL's Zombies, which gives zombies OptiFine variants): a body is painted from
				// the variant its mob showed, not from the game's texture (Ragdoll Deaths GitHub issue 11: a variant zombie's
				// body turned back into the plain zombie). At least one body must show a variant, or this checks nothing.
				if (EtfCompat.available()) {
					java.util.List<String> variants = new java.util.ArrayList<>(), lost = new java.util.ArrayList<>();
					for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
						Object shown = EtfCompat.variant(ragdoll.entity, ragdoll.gameTexture);
						if (ragdoll.gameTexture != null && !ragdoll.gameTexture.equals(shown)) {
							String id = EntityFilter.idOf(ragdoll.entity.getType()).replace("minecraft:", "");
							(shown.equals(ragdoll.baseTexture) ? variants : lost).add(id + " " + shown);
						}
					}
					log("texture variants (Entity Texture Features): bodies painted from their variant " + variants + ", drawn with the game's texture instead " + lost
							+ ", variants given " + EtfCompat.swapped);
					if (variants.isEmpty() || !lost.isEmpty()) {
						problems.add("texture variants: " + variants.size() + " bodies kept theirs, " + lost.size() + " lost them " + lost);
					}
				}
				log("flicker: bodies in plain view for " + PhysicsRagdoll.framesInView + " frames, not drawn in " + PhysicsRagdoll.framesMissed + " of them");
				// A body in plain view must be drawn on its frames (GitHub issue 7: bodies flickered with VulkanMod). Measured on
				// 2026-12-11: never one frame missed, in any run; more than one in a hundred is a problem.
				if (PhysicsRagdoll.framesMissed * 100 > PhysicsRagdoll.framesInView) {
					problems.add("bodies in plain view not drawn in " + PhysicsRagdoll.framesMissed + " of " + PhysicsRagdoll.framesInView + " frames");
				}
				// The game's own crash on a cleared attribute value (see EnvironmentAttributeSafeReadMixin): where the game has the
				// class, its guard must have run (it crashed this test once on Fabric 26.1.2, 2026-12-11).
				boolean attributeClass;
				try {
					Class.forName("net.minecraft.world.attribute.EnvironmentAttributeSystem$ValueSampler");
					attributeClass = true;
				} catch (ClassNotFoundException e) {
					attributeClass = false;
				}
				log("environment attribute reads guarded: " + com.frostfleee.lib.core.GameFixes.safeAttributeReads + " (the game has the class: " + attributeClass + ")");
				if (attributeClass && com.frostfleee.lib.core.GameFixes.safeAttributeReads == 0) {
					problems.add("the guard on environment attribute reads did not run");
				}
				log("red tint taken off, most draws of one body by kind: " + RagdollRenderData.TINT_CLEARED + " (layers ask for it themselves: " + layersAskForTint + ")");
				if (layersAskForTint && RagdollRenderData.TINT_CLEARED.getOrDefault("minecraft:villager", 0) < 2) {
					problems.add("villager body's clothes keep the red tint (tint taken off " + RagdollRenderData.TINT_CLEARED.getOrDefault("minecraft:villager", 0) + " times a draw)");
				}
				for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
					String id = EntityFilter.idOf(ragdoll.entity.getType()).replace("minecraft:", "");
					missing.remove(id.equals("slime") ? "slime{Size:1}" : id);
					if (ragdoll.failed || ragdoll.partsInsideBlocks() > 0 && !ragdoll.charred) {
						problems.add(id + (ragdoll.failed ? " failed" : " inside a block"));
					}
					riderBody |= ragdoll.seatThrow != null && ragdoll.built();
					mannequinBody |= id.equals("mannequin") && ragdoll.built();
					if (ragdoll.charred && id.equals("zombie")) {
						java.util.List<String> layers = ragdoll.layerReport();
						log("zombie in lava: layers " + layers + ", sword " + (ragdoll.heldItemBurnt(net.minecraft.world.entity.HumanoidArm.RIGHT) ? "burnt" : "kept"));
						chestBurnt = layers.stream().anyMatch(l -> l.contains("iron") && l.endsWith("burnt"));
						netheriteKept = layers.stream().noneMatch(l -> l.contains("netherite"));
						swordBurnt = ragdoll.heldItemBurnt(net.minecraft.world.entity.HumanoidArm.RIGHT);
					}
					if (ragdoll.charred && id.equals("horse")) {
						log("horse in lava: layers " + ragdoll.layerReport());
						markingsBurnt |= ragdoll.layerBurnt("horse_markings_white");
					}
				}
				drawsAfterMobs = PhysicsPoseApplier.writes;
				for (String id : missing) {
					String kind = id.replaceAll("[{].*", "");
					log("no body for " + id + ": seen dead without one " + DEAD_WITHOUT_BODY.getOrDefault(kind, "never") + "; drawn dead and refused a body "
							+ RagdollTracker.refused.getOrDefault("minecraft:" + kind, 0) + " times");
				}
				for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
					notice(ragdoll);
					if (ragdoll.special != null && "minecraft:skeleton".equals(EntityFilter.idOf(ragdoll.entity.getType()))) {
						int broken = 0;
						for (com.frostfleee.lib.physics.Joint joint : ragdoll.island.joints) {
							broken += joint.broken ? 1 : 0;
						}
						log(String.format(java.util.Locale.ROOT, "skeleton at y %.1f: broke by %s, %d of %d joints let go, asleep %s, %d ticks since death, first seen built at step %s",
								ragdoll.bodies[ragdoll.torso].y, ragdoll.special.brokeBy, broken, ragdoll.island.joints.length, ragdoll.island.asleep, ragdoll.special.ticks(),
								BUILT_AT.get(ragdoll)) + (ragdoll.special.brokeAt >= 0 ? ", came apart " + ragdoll.special.brokeAt + " ticks after death" : ""));
					}
				}
				sulfurBlockFollows = !HAS_SULFUR_CUBES || PhysicsRagdoll.carriedBlocks > 0;
				bloodParticles = Blood.particles > 0;
				bloodStains = Blood.stains > 0;
				bloodOnLiving = Wounds.drawn > 0;
				log("1.2.1: body in a boat " + boatBody + ", in a minecart " + cartBody + ", elytra carried " + elytraFollows + ", skeleton broke on landing "
						+ skeletonLanded + ", in the air " + skeletonLoosened + ", sulfur cube block carried " + PhysicsRagdoll.carriedBlocks + " times"
						+ (HAS_SULFUR_CUBES ? "" : " (no sulfur cubes here)") + ", blood particles " + Blood.particles + ", stains " + Blood.stains
						+ ", bloody bodies " + bloodOnBodies + ", hurt living mobs drawn with blood " + Wounds.drawn + " times");
				arrowsOnBodies = StuckArrows.deadDraws > 0;
				log("arrows drawn on dead mobs: " + StuckArrows.deadDraws);
			}
			// The living mobs by the camera get arrows too, now with the setting on (for this run only, not saved).
			case 141 -> {
				// The husk's elytra: its wings are a part of the body (the last), resting on the stage, not sunk into it.
				for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
					if (ragdoll.built() && "minecraft:husk".equals(EntityFilter.idOf(ragdoll.entity.getType())) && ragdoll.roles != null
							&& ragdoll.roles.length == ragdoll.bodies.length && ragdoll.roles[ragdoll.roles.length - 1] == com.frostfleee.lib.core.JointRole.WING) {
						com.frostfleee.lib.physics.Body wings = ragdoll.bodies[ragdoll.bodies.length - 1];
						double bottom = wings.y - wings.halfHeight();
						wingsOnGround = bottom > 200.85 && bottom < 202.5;
						log(String.format(java.util.Locale.ROOT, "elytra wings: a part of the body, its bottom at %.2f (the stage's top is 201)", bottom));
					}
				}
				if (!wingsOnGround) {
					log("elytra wings: no part for them on the husk's body, or not on the stage");
				}
				livingDrawsBefore = StuckArrows.livingDraws;
				tune(c -> c.stuckArrowsOnLiving = true);
				stickArrows(server, 3);
			}
			case 147 -> {
				Compat.screenshot();
				log("screenshot taken");
			}
			case 143, 145 -> logLivingArrows(minecraft);
			case 149 -> {
				logLivingArrows(minecraft);
				arrowsOnLiving = StuckArrows.livingDraws > livingDrawsBefore;
				log("arrows drawn on living mobs with the setting on: " + (StuckArrows.livingDraws - livingDrawsBefore));
				tune(c -> c.stuckArrowsOnLiving = false);
			}
			// A body far from where its mob died, the camera following it: a zombie is killed on the stage, then its body
			// (not the entity, which stays where it died) is carried 90 blocks to a second stage, with the player. That is
			// past the game's ~67-block draw distance for a zombie, measured from the entity.
			case 150 -> {
				for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
					if (ragdoll.built() && !ragdoll.failed && "minecraft:cow".equals(EntityFilter.idOf(ragdoll.entity.getType()))) {
						pushed = ragdoll;
					}
				}
				if (pushed != null) {
					var torso = pushed.bodies[pushed.torso];
					homeX = minecraft.player.getX();
					homeY = minecraft.player.getY();
					homeZ = minecraft.player.getZ();
					restX = torso.x;
					restZ = torso.z;
					pushFromX = torso.x - 2.0;
					pushFromZ = torso.z;
					pushY = homeY;
					log("walking through the cow's body, asleep " + pushed.island.asleep);
				} else {
					log("no cow's body to walk through at step 150");
				}
			}
			case 180 -> {
				if (pushed != null) {
					var torso = pushed.bodies[pushed.torso];
					double moved = Math.hypot(torso.x - restX, torso.z - restZ);
					// A resting body that nobody pushes moves 0.00; how far a pushed one goes depends on whether it is shoved ahead or
					// nudged aside (0.28 to 0.72 across loaders), so the check is that it clearly moved.
					pushMoved = moved > 0.15;
					log(String.format(java.util.Locale.ROOT, "the cow's body moved %.2f blocks when walked through", moved));
					if (!pushMoved) {
						log("the walk, tick by tick:" + WALK_TRACE);
					}
					jump(minecraft, server, homeX, homeY, homeZ);
				}
			}
			// The settings screen opens (and is put away without saving, so this run's settings stay off the disk).
			// The settings screen pauses the game, and on some versions the server's ticks with it, so it is checked and
			// closed by the client's ticks (below), not by a later step.
			case 190 -> {
				// The library alone has no settings screen; Ragdoll Deaths' own run checks its screen.
				if (RagdollClient.settingsScreen != null) {
					settingsShown = RagdollClient.settingsScreen.apply(null);
					Compat.setScreen(settingsShown);
					screenOpenedAt = ticks;
				} else {
					screenOpens = true;
					log("settings screen: none in this run (the library alone)");
				}
			}
			case 210 -> run(server, "execute at @p positioned ~ 201 ~ rotated ~ 0 run summon minecraft:zombie ^ ^ ^5 {NoAI:1b,UUID:[I;"
					+ (int) (FAR_UUID.getMostSignificantBits() >> 32) + "," + (int) FAR_UUID.getMostSignificantBits() + "," + (int) (FAR_UUID.getLeastSignificantBits() >> 32)
					+ "," + (int) FAR_UUID.getLeastSignificantBits() + "]}", "execute at @p run fill ~-12 200 ~78 ~12 200 ~102 minecraft:stone");
			case 215 -> run(server, "execute at @p run kill @e[type=minecraft:zombie,distance=..20]");
			case 280 -> {
				long draws = PhysicsPoseApplier.writes - farDrawsBefore;
				// At least ten ticks of it with the zombie gone.
				farBodyDrawn = farMoved && farStart >= 0 && draws > 0;
				log("body 90 blocks from where its zombie died: " + (farZombie == null ? "no body" : !farMoved ? "never carried (its chunk never loaded)"
						: farStart < 0 ? "its zombie was never removed"
						: draws + " posed draws in " + (280 - farStart) + " ticks, entity " + String.format(java.util.Locale.ROOT, "%.0f", farZombie.distanceTo(minecraft.player))
								+ " blocks from the player"));
			}
			// Above the build limit (y 320 and up): a stone floor at y 318, the player on it looking at a zombie four blocks
			// higher. Its body used to be let go on its first tick there (the game counts those heights as never loaded).
			case 282 -> run(server, "execute at @p run fill ~-4 318 ~-2 ~4 318 ~10 minecraft:stone",
					"execute as @p at @p run tp @s ~ 319 ~ 0 -15",
					"execute at @p run summon minecraft:zombie ~ 323 ~5 {NoAI:1b}",
					"execute at @p run summon minecraft:mannequin ~2 319 ~4");
			case 284 -> stickArrows(server, 16);
			// This zombie's body has knees and elbows (for this run only, not saved).
			case 286 -> tune(c -> c.kneesAndElbows = true);
			case 288 -> run(server, "execute at @p run kill @e[type=minecraft:zombie,distance=..10]", "execute at @p run kill @e[type=minecraft:mannequin,distance=..10]");
			case 300 -> report(minecraft);
			// Held bent for the picture: the mannequin shows sleeves, trouser legs and stuck arrows on bent limbs.
			case 303 -> com.frostfleee.lib.core.LimbBend.testDegrees = 100.0;
			case 306 -> {
				Compat.screenshot();
				log("screenshot taken");
			}
			case 309 -> com.frostfleee.lib.core.LimbBend.testDegrees = Double.NaN;
			case 312 -> {
				for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
					// Not a zombie killed with Dismemberment on, on the same floor: its knees and elbows are on limbs that came
					// off, and which zombie was taken depended on the order of the list (2026-12-07).
					if (ragdoll.built() && !ragdoll.failed && ragdoll.partsOff == 0 && "minecraft:zombie".equals(EntityFilter.idOf(ragdoll.entity.getType()))
							&& ragdoll.entity.getY() > 318.0) {
						double y = ragdoll.bodies[ragdoll.torso].y;
						highBodyFell = y < 321.0;
						log(String.format(java.util.Locale.ROOT, "zombie killed at y %.1f: body torso at y %.1f 24 ticks later", ragdoll.entity.getY(), y));
						double[] outside = {0.0};
						int hinges = ragdoll.hinges(outside);
						// The landing is checked too, every tick until the body rests (kneeLandingWorst).
						log(String.format(java.util.Locale.ROOT, "its knees and elbows while landing: %d, at most %.1f degrees past a limit in the physics, last one drawn at %.1f degrees",
								hinges, outside[0], Math.toDegrees(ragdoll.lastBend)));
						kneeBody = ragdoll;
					}
				}
				if (!highBodyFell) {
					log("zombie killed above the build limit: no body that fell");
				}
			}
			// 1.2.3, Dismemberment (for this run only, not saved): a zombie and a cow on the floor above the build limit.
			case 310 -> {
				tune(c -> c.dismemberment = true);
				cutSpraysBefore = Blood.cutSprays;
				bandsDrawnBefore = SkinBands.drawn;
				run(server, "execute at @p run summon minecraft:zombie ~-2.5 319 ~7 {NoAI:1b,Tags:[\"cut\"]}",
						"execute at @p run summon minecraft:cow ~2.5 319 ~7 {NoAI:1b,Tags:[\"cut\"]}");
			}
			case 313 -> {
				run(server, "kill @e[tag=cut]");
				net.minecraft.world.phys.Vec3 eye = Compat.cameraPosition(), look = minecraft.player.getViewVector(1.0F);
				outlineBehind = !Compat.cameraDetached() && Compat.projectToScreen(eye.subtract(look.scale(4.0))) == null
						&& Compat.projectToScreen(eye.subtract(look.scale(4.0)).add(0.0, -1.5, 0.0)) == null && Compat.projectToScreen(eye.add(look.scale(4.0))) != null;
			}
			case 319 -> {
				tune(c -> c.dismemberment = false);
				log("dismemberment: " + dismemberReport);
				log("repeated limbs' own skins: " + ownSkinsReport);
			}
			// 1.2.3: the player dies burning (the game puts a dead player's fire out at once): their body keeps the flames.
			case 314 -> run(server, "gamemode survival @a");
			case 316 -> onServer(server, () -> server.getPlayerList().getPlayers().forEach(player -> player.setRemainingFireTicks(200)));
			case 318 -> log("the player before dying: burning " + minecraft.player.isOnFire());
			case 320 -> {
				// For this run only (not saved): the player's own body is drawn, followed, and kept until the respawn.
				// Set late, as the settings are read again when a world is joined.
				tune(c -> c.deathCamera = true);
				tune(c -> c.playerRagdolls = true);
				tune(c -> c.playerBodyUntilRespawn = true);
				tune(c -> c.bodyLifetimeTicks = 100);
				// Arrows in the player, whose body has knees and elbows: those in a shin or forearm must follow the bend.
				playerHalfBefore = StuckArrows.lowerHalfPlacements;
				onServer(server, () -> server.getPlayerList().getPlayers().forEach(player -> player.setArrowCount(24)));
				run(server, "gamemode survival @a", "kill @a");
			}
			case 380 -> {
				report(minecraft);
				deadPlayer = minecraft.player;
				log("player: " + RagdollTracker.INSTANCE.describe(minecraft.player) + ", camera " + minecraft.options.getCameraType());
				playerBody = RagdollTracker.INSTANCE.bodyHead(minecraft.player, 0.0F) != null;
				playerBurning = Boolean.TRUE.equals(RagdollTracker.INSTANCE.burning(minecraft.player.getId()));
				log("the dead player's body burning: " + playerBurning + " (the player " + (minecraft.player.isOnFire() ? "burning" : "not burning") + ")");
				playerArrowsBend = StuckArrows.lowerHalfPlacements > playerHalfBefore;
				for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
					playerSleeveBends |= ragdoll.entity == minecraft.player && ragdoll.built() && ragdoll.sleeveBends();
				}
				log("the dead player's sleeve bends with its arm: " + playerSleeveBends);
				log("pose watch so far: " + PoseWatch.mismatches + " parts drawn away from their bodies, " + PoseWatch.jumps + " jumps, " + PoseWatch.shakes + " shakes, fastest turn "
						+ String.format(java.util.Locale.ROOT, "%.0f", PoseWatch.fastest) + " degrees a tick (" + PoseWatch.fastestPart + "); "
						+ PhysicsHost.strainedTicks + " physics ticks with the lightest solve");
				log("arrows placed on the lower half of the dead player's limbs: " + (StuckArrows.lowerHalfPlacements - playerHalfBefore));
				tune(c -> c.kneesAndElbows = false);
			}
			case 480 -> {
				// 160 ticks after death, well past the 100-tick body lifetime
				keptPastLifetime = RagdollTracker.INSTANCE.bodyHead(deadPlayer, 0.0F) != null;
				log("player body 160 ticks after death: " + (keptPastLifetime ? "still there" : "gone") + "; respawning");
				minecraft.player.respawn();
			}
			case 540 -> {
				backAfterRespawn = minecraft.player != deadPlayer && !minecraft.player.isDeadOrDying();
				goneAfterRespawn = RagdollTracker.INSTANCE.bodyHead(deadPlayer, 0.0F) == null;
				log("after respawn: player " + (backAfterRespawn ? "back" : "not back") + ", old body " + (goneAfterRespawn ? "gone" : "still there"));
				// The bodies of the scene below must last to its end (the player's test above cut the lifetime to 100 ticks).
				tune(c -> c.bodyLifetimeTicks = 600);
				// 1.2.2: bodies already lying react to what happens around them. A stage high above where the player is now.
				run(server, "gamerule mobGriefing false", "gamerule mob_griefing false",
						"execute at @p positioned ~ 230 ~ rotated 0 0 run fill ^-14 ^ ^-3 ^14 ^ ^40 minecraft:stone",
						"execute at @p positioned ~ 231 ~ rotated 0 0 run fill ^-14 ^ ^-3 ^14 ^8 ^40 minecraft:air",
						// To the middle of its block: the mobs, the piston and the channel then all sit on the same block grid.
						"execute as @p at @p align xz run tp @s ~0.5 231 ~0.5 0 25");
			}
			case 550 -> run(server,
					// Three zombies in view, far enough apart that a blast at one does not reach another.
					"execute at @p positioned ~ 231 ~ rotated 0 0 run summon minecraft:zombie ^-8 ^ ^14 {NoAI:1b,Tags:[\"blast\"]}",
					"execute at @p positioned ~ 231 ~ rotated 0 0 run summon minecraft:zombie ^ ^ ^14 {NoAI:1b,Tags:[\"wind\"]}",
					"execute at @p positioned ~ 231 ~ rotated 0 0 run summon minecraft:zombie ^8 ^ ^13 {NoAI:1b,Tags:[\"piston\"]}",
					"execute at @p positioned ~ 231 ~ rotated 0 0 run summon minecraft:zombie ^-3 ^ ^6 {NoAI:1b,Tags:[\"stall\"]}");
			case 554 -> {
				// The zombie nearest the player is the one killed in the freeze; the other three stand 13 blocks away or more.
				double nearest = 9.0;
				for (net.minecraft.world.entity.Entity entity : minecraft.level.entitiesForRendering()) {
					if ("minecraft:zombie".equals(EntityFilter.idOf(entity.getType())) && entity.distanceTo(minecraft.player) < nearest) {
						nearest = entity.distanceTo(minecraft.player);
						stallId = entity.getId();
					}
				}
				run(server, "kill @e[tag=stall]");
				try {
					Thread.sleep(1500);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			}
			// 1.2.3: three more mobs on this stage, clear of the zombies (a blast or a push must not reach them).
			case 551 -> run(server, "execute at @p positioned ~ 231 ~ rotated 0 0 run summon minecraft:pig ^5 ^ ^7 {NoAI:1b,Tags:[\"corpsefire\",\"diesburning\"]}",
					"execute at @p positioned ~ 231 ~ rotated 0 0 run summon minecraft:cow ^-11 ^ ^7 {NoAI:1b,Tags:[\"corpsefire\"]}",
					"execute at @p positioned ~ 231 ~ rotated 0 0 run summon minecraft:sheep ^3 ^ ^4 {NoAI:1b,Tags:[\"corpsefire\"]}");
			// The pig is set burning for 60 ticks: the game's own flames would be out by step 621.
			case 556 -> run(server, "data merge entity @e[tag=diesburning,limit=1] {Fire:60s}");
			case 558 -> {
				for (net.minecraft.world.entity.Entity entity : minecraft.level.entitiesForRendering()) {
					String id = EntityFilter.idOf(entity.getType());
					if (entity.getY() > 229.0) {
						firePig = id.equals("minecraft:pig") ? entity.getId() : firePig;
						fireCow = id.equals("minecraft:cow") ? entity.getId() : fireCow;
						fireSheep = id.equals("minecraft:sheep") ? entity.getId() : fireSheep;
					}
				}
			}
			case 560 -> run(server, "execute at @p run kill @e[type=minecraft:zombie,tag=!stall,distance=..20]");
			case 561 -> run(server, "kill @e[tag=corpsefire]");
			// Long after the pig's own fire time: its body still burns, the other two not yet. Then water on the pig's body,
			// fire on the cow's and lava on the sheep's, each in the block its torso lies in, for 6 ticks.
			case 699 -> {
				corpseFireReport = "pig burning 78 ticks after its fire time " + RagdollTracker.INSTANCE.burning(firePig) + ", cow before the fire "
						+ RagdollTracker.INSTANCE.burning(fireCow) + ", sheep before the lava " + RagdollTracker.INSTANCE.burning(fireSheep);
				corpseFire = Boolean.TRUE.equals(RagdollTracker.INSTANCE.burning(firePig)) && Boolean.FALSE.equals(RagdollTracker.INSTANCE.burning(fireCow))
						&& Boolean.FALSE.equals(RagdollTracker.INSTANCE.burning(fireSheep));
				FIRE_SPOTS.clear();
				String[] blocks = {"water", "fire", "lava"};
				int[] ids = {firePig, fireCow, fireSheep};
				for (int i = 0; i < ids.length; i++) {
					for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
						if (ragdoll.entity.getId() == ids[i] && ragdoll.built() && !ragdoll.failed) {
							// In the block the torso's underside is in: where a fire lies on the floor under a body.
							var torso = ragdoll.bodies[ragdoll.torso];
							int[] spot = {(int) Math.floor(torso.x), (int) Math.floor(torso.y - torso.halfHeight() + 0.05), (int) Math.floor(torso.z), ids[i]};
							FIRE_SPOTS.add(spot);
							run(server, "setblock " + spot[0] + " " + spot[1] + " " + spot[2] + " minecraft:" + blocks[i]);
						}
					}
				}
				corpseFireReport += ", " + FIRE_SPOTS.size() + " of 3 bodies found";
				corpseFire &= FIRE_SPOTS.size() == 3;
			}
			case 705 -> {
				for (int[] spot : FIRE_SPOTS) {
					run(server, "setblock " + spot[0] + " " + spot[1] + " " + spot[2] + " minecraft:air");
				}
			}
			case 711 -> {
				Boolean pig = RagdollTracker.INSTANCE.burning(firePig), cow = RagdollTracker.INSTANCE.burning(fireCow), sheep = RagdollTracker.INSTANCE.burning(fireSheep);
				corpseFire &= Boolean.FALSE.equals(pig) && Boolean.TRUE.equals(cow) && Boolean.TRUE.equals(sheep) && playerBurning;
				corpseFireReport += "; the player who died burning: body burning " + playerBurning + "; after: pig put out by water " + Boolean.FALSE.equals(pig) + ", cow lit by fire " + cow + ", sheep lit by lava " + sheep
						+ "; corpses lit " + CorpseFire.caught + ", put out " + CorpseFire.putOut + ", lit a tick or more after death " + CorpseFire.litLate + " (at most " + CorpseFire.litLateTicks + " ticks)";
				log("corpse fire: " + corpseFireReport);
			}
			case 590 -> {
				String seen = "no such zombie";
				for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
					if (ragdoll.entity.getId() == stallId) {
						stallBody |= ragdoll.built() && !ragdoll.failed;
						seen = "a physics body, built " + ragdoll.built() + ", failed " + ragdoll.failed;
					}
				}
				if (stallId >= 0 && seen.equals("no such zombie")) {
					seen = "no body";
				}
				log("a zombie killed while the game froze for 1.5 s: " + seen + "; bodies made as the server removed a mob never drawn dead: "
						+ RagdollTracker.bodiesAtRemoval);
			}
			case 600 -> {
				// Lying still by now: where each body is, then a creeper going off by the first, a wind charge falling on the
				// second, and the piston pushed into the third.
				SCENE.clear();
				PARTS.clear();
				PARTS_X.clear();
				FURTHEST.clear();
				for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
					if (ragdoll.built() && !ragdoll.failed && "minecraft:zombie".equals(EntityFilter.idOf(ragdoll.entity.getType()))) {
						var t = ragdoll.bodies[ragdoll.torso];
						// Facing south (+Z), a command's "^" left is +X: the blast's body is at -X, the piston's at +X.
						double side = t.x - minecraft.player.getX();
						String which = Math.abs(t.y - 231.0) > 3.0 || Math.abs(t.z - minecraft.player.getZ() - 13.5) > 3.5 ? null : side < -5.0 ? "blast" : side > 5.0 ? "piston" : Math.abs(side) < 3.0 ? "wind" : null;
						if (which != null) {
							SCENE.put(which, new double[] {t.x, t.y, t.z, ragdoll.entity.getId()});
							// Every part's place along the push: the piston moves the parts it reaches, wherever the torso fell.
							double[] along = new double[ragdoll.bodies.length], across = new double[ragdoll.bodies.length];
							for (int k = 0; k < along.length; k++) {
								along[k] = ragdoll.bodies[k].z;
								across[k] = ragdoll.bodies[k].x;
							}
							PARTS.put(ragdoll.entity.getId(), along);
							PARTS_X.put(ragdoll.entity.getId(), across);
						}
					}
				}
				log("bodies lying for the blast, the wind charge and the piston: " + SCENE.keySet() + ", the wind charge's at "
						+ java.util.Arrays.toString(SCENE.getOrDefault("wind", new double[0])));
				// Aimed at where each body lies (it tipped over a block or two from where its zombie stood): a wind charge's
				// burst reaches only about two blocks.
				double[] blast = SCENE.getOrDefault("blast", new double[] {minecraft.player.getX() - 8.0, 231.0, minecraft.player.getZ() + 14.0});
				double[] wind = SCENE.getOrDefault("wind", new double[] {minecraft.player.getX(), 231.0, minecraft.player.getZ() + 14.0});
				run(server, String.format(java.util.Locale.ROOT, "summon minecraft:creeper %.2f 231 %.2f {Fuse:0,ignited:1b}", blast[0], blast[2] + 1.5),
						String.format(java.util.Locale.ROOT, "summon minecraft:wind_charge %.2f 234 %.2f {Motion:[0.0d,-1.5d,0.0d]}", wind[0], wind[2]));
				// The piston one block behind where the third body's torso lies, facing it, powered from the block under it.
				run(server, pistonAt());
			}
			case 640 -> {
				// Thrown, lifted or pushed at some moment: a body lifted straight up lands back where it lay.
				double blastMoved = FURTHEST.getOrDefault("blast", 0.0), windMoved = FURTHEST.getOrDefault("wind", 0.0);
				double pushed = FURTHEST.getOrDefault("piston part", 0.0);
				blastThrew = blastMoved > 0.5;
				windThrew = windMoved > 0.5;
				pistonPushed = pushed > 0.3;
				if (pushed < 1.0) {
					log("the piston's push, tick by tick: " + PISTON_TRACE);
				}
				log(String.format(java.util.Locale.ROOT, "the blast's body got %.2f blocks from where it lay, the wind charge's %.2f; a part of the piston's body was pushed %.2f along the push",
						blastMoved, windMoved, pushed));
			}
			// Holding and pushing a body by hand: the player stands two blocks from the wind charge's body, looking at it.
			case 645 -> {
				handled = null;
				int id = (int) SCENE.getOrDefault("wind", new double[] {0, 0, 0, -1})[3];
				for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
					if (ragdoll.entity.getId() == id && ragdoll.built() && !ragdoll.failed && ragdoll.remote == null) {
						handled = ragdoll;
					}
				}
				if (handled != null) {
					var t = handled.bodies[handled.torso];
					handRestX = t.x;
					handRestZ = t.z;
					// 2.2 blocks behind the torso, or, if its limbs hide it from there, 2.2 blocks from it on another side.
					double[][] around = new double[8][];
					for (int i = 0; i < 8; i++) {
						double a = -Math.PI / 2.0 + i * Math.PI / 4.0;
						around[i] = new double[] {Math.cos(a) * 2.2, Math.sin(a) * 2.2};
					}
					double[] stand = torsoStand(minecraft, handled, 231.0, around);
					jump(minecraft, server, stand[0], stand[1], stand[2]);
					log(String.format(java.util.Locale.ROOT, "standing %s the body to hold to see its torso%s", (int) stand[3] == 0 ? "behind" : "at side " + (int) stand[3] + " of",
							stand[4] > 0.0 ? "" : " (it is hidden from every side)"));
					double[] aim = torsoAim(minecraft, handled);
					face(minecraft, aim[0], aim[1], aim[2]);
				}
				outlinesBefore = BodyHud.drawn;
				log("the body to hold: " + (handled == null ? "none" : EntityFilter.idOf(handled.entity.getType())));
			}
			case 650 -> {
				if (handled != null) {
					double[] aim = torsoAim(minecraft, handled);
					face(minecraft, aim[0], aim[1], aim[2]);
					log(String.format(java.util.Locale.ROOT, "aiming at the torso of the body to hold, %.2f blocks from its middle%s", aim[3],
							aim[4] > 0.0 ? "" : " (no point of it in sight past its other parts)"));
					handSeenX = handled.bodies[handled.torso].x;
					handSeenY = handled.bodies[handled.torso].y;
					handSeenZ = handled.bodies[handled.torso].z;
				}
			}
			case 651 -> {
				// Aimed again right before the button is pressed, in case the body still moves. With torsoAim's look kept
				// clear of the other parts, it is the torso that is held: 4 of 195 games held an arm, a leg or the head
				// instead, which carry the torso less far (0.74 blocks by an arm, 2026-12-16, Quilt 1.21.2-1.21.4).
				if (handled != null) {
					double[] aim = torsoAim(minecraft, handled);
					face(minecraft, aim[0], aim[1], aim[2]);
				}
			}
			case 652 -> {
				if (handled != null) {
					var t = handled.bodies[handled.torso];
					double fastest = 0.0;
					for (var b : handled.bodies) {
						fastest = Math.max(fastest, Math.sqrt(b.vx * b.vx + b.vy * b.vy + b.vz * b.vz));
					}
					log(String.format(java.util.Locale.ROOT, "the body to hold moved %.3f blocks since it was aimed at, its fastest part at %.2f, asleep %s; part %d under the look, the torso in sight %s",
							Math.sqrt((t.x - handSeenX) * (t.x - handSeenX) + (t.y - handSeenY) * (t.y - handSeenY) + (t.z - handSeenZ) * (t.z - handSeenZ)), fastest,
							handled.island.asleep, BodyHandling.targetPart(), torsoAim(minecraft, handled)[4] > 0.0));
				}
				handAimed = handled != null && BodyHandling.target() == handled.entity.getId();
				handOutlined = BodyHud.drawn > outlinesBefore;
				// The left mouse button pressed, as the game presses it: the hold hook takes it.
				minecraft.options.keyAttack.setDown(true);
				handHolding = true;
				((com.frostfleee.lib.mixin.MinecraftInputInvoker) minecraft).frostfleeelib$startAttack();
				handHeld = handled != null && BodyHandling.holds(handled.entity.getId());
				log("looking at the body: " + handAimed + " (target " + BodyHandling.target() + "), outlined " + handOutlined + " (" + (BodyHud.drawn - outlinesBefore)
						+ " frames), held " + handHeld + ": " + BodyHandling.heldDescription());
			}
			case 665 -> {
				if (handled != null) {
					var t = handled.bodies[handled.torso];
					handCarry = Math.hypot(t.x - handRestX, t.z - handRestZ);
				}
				handCarried = handHeld && handCarry > 0.8;
				handHolding = false;
				minecraft.options.keyAttack.setDown(false);
			}
			case 667 -> {
				handDropped = handled != null && !BodyHandling.holds(handled.entity.getId());
				log(String.format(java.util.Locale.ROOT, "the body held was carried %.2f blocks as the player turned; let go: %s", handCarry, handDropped));
			}
			case 680 -> {
				if (handled != null) {
					var t = handled.bodies[handled.torso];
					face(minecraft, t.x, t.y, t.z);
				}
			}
			case 684 -> {
				if (handled != null) {
					var t = handled.bodies[handled.torso];
					handRestX = t.x;
					handRestZ = t.z;
				}
				int pushesBefore = BodyHandling.localPushes;
				// The right mouse button, as the game presses it: the push hook takes it.
				((com.frostfleee.lib.mixin.MinecraftInputInvoker) minecraft).frostfleeelib$startUseItem();
				handShoved = BodyHandling.localPushes > pushesBefore;
			}
			case 696 -> {
				if (handled != null) {
					var t = handled.bodies[handled.torso];
					handShove = Math.hypot(t.x - handRestX, t.z - handRestZ);
				}
				handShoved &= handShove > 0.3;
				log(String.format(java.util.Locale.ROOT, "the body pushed by hand moved %.2f blocks", handShove));
			}
			// 1.2.2 Body Interactions. A reach of 12 (the attribute's id changed in 1.21.2; the other command fails).
			case 698 -> run(server, "attribute @p minecraft:entity_interaction_range base set 12", "attribute @p minecraft:player.entity_interaction_range base set 12");
			case 702 -> {
				reachUsed = BodyHandling.reach(minecraft.player);
				if (handled != null) {
					// About 9.5 blocks above the body, a little to one side: further than the old 8 blocks, within the new reach.
					// Its torso in sight from there, as at the hold before: one block to another side if its limbs hide it.
					var t = handled.bodies[handled.torso];
					double[] stand = torsoStand(minecraft, handled, t.y + 9.5 - minecraft.player.getEyeHeight(),
							new double[][] {{0.0, -1.0}, {1.0, 0.0}, {-1.0, 0.0}, {0.0, 1.0}, {1.0, -1.0}, {-1.0, -1.0}, {1.0, 1.0}, {-1.0, 1.0}});
					reachX = stand[0];
					reachY = stand[1];
					reachZ = stand[2];
					reachTest = true;
					log("hovering above the body to hold at offset " + (int) stand[3] + (stand[4] > 0.0 ? "" : " (its torso hidden from every one)"));
				}
				log(String.format(java.util.Locale.ROOT, "reach for mobs now %.1f", reachUsed));
			}
			case 706 -> {
				if (handled != null) {
					var t = handled.bodies[handled.torso];
					reachDistance = minecraft.player.getEyePosition().distanceTo(new net.minecraft.world.phys.Vec3(t.x, t.y, t.z));
				}
				reachAimed = handled != null && BodyHandling.target() == handled.entity.getId();
				guideAimRows = BodyHandling.hints().size();
				minecraft.options.keyAttack.setDown(true);
				handHolding = true;
				((com.frostfleee.lib.mixin.MinecraftInputInvoker) minecraft).frostfleeelib$startAttack();
				reachHoldDistance = BodyHandling.holdDistance();
			}
			case 712 -> {
				reachHeld = handled != null && BodyHandling.holds(handled.entity.getId()) && BodyHandling.holdDistance() > 8.0;
				guideHeldRows = BodyHandling.hints().size();
				log(String.format(java.util.Locale.ROOT, "a body %.2f blocks away: looked at %s, held %s at %.2f blocks (%s); the guide showed %d controls, %d while holding",
						reachDistance, reachAimed, reachHeld, reachHoldDistance, BodyHandling.heldDescription(), guideAimRows, guideHeldRows));
				// Third person: the held body is still outlined, though the crosshair is not drawn.
				minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
				outlinesThird = BodyHud.drawn;
			}
			case 718 -> {
				thirdOutlined = BodyHud.drawn > outlinesThird && handled != null && BodyHandling.holds(handled.entity.getId());
				log("the held body outlined in third person: " + thirdOutlined + " (" + (BodyHud.drawn - outlinesThird) + " frames)");
				minecraft.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
			}
			case 720 -> {
				// The wheel, as the game hands it on: up twice (one block closer), far down (the reach), far up (one block).
				int slot = selectedSlot(minecraft);
				double before = BodyHandling.holdDistance();
				scroll(minecraft, 1.0);
				scroll(minecraft, 1.0);
				double closer = BodyHandling.holdDistance();
				for (int i = 0; i < 60; i++) {
					scroll(minecraft, -1.0);
				}
				double furthest = BodyHandling.holdDistance();
				double reachNow = BodyHandling.reach(minecraft.player);
				for (int i = 0; i < 60; i++) {
					scroll(minecraft, 1.0);
				}
				double closest = BodyHandling.holdDistance();
				// The reach as the client has it now: the attribute set at step 698 can reach the client after step 702.
				reachUsed = BodyHandling.reach(minecraft.player);
				// Back out to three blocks for the push.
				for (int i = 0; i < 4; i++) {
					scroll(minecraft, -1.0);
				}
				int slotAfter = selectedSlot(minecraft);
				scrolled = Math.abs(closer - (before - 2 * BodyHandling.SCROLL_STEP)) < 1e-6 && Math.abs(furthest - reachNow) < 1e-6
						&& Math.abs(closest - BodyHandling.HOLD_MIN) < 1e-6 && slot == slotAfter && handled != null && BodyHandling.holds(handled.entity.getId());
				scrollReport = String.format(java.util.Locale.ROOT, "%.2f, two up %.2f, far down %.2f (reach %.2f), far up %.2f, then %.2f; hotbar slot %d then %d",
						before, closer, furthest, reachUsed, closest, BodyHandling.holdDistance(), slot, slotAfter);
				log("scrolling the held body: " + scrolled + ": " + scrollReport);
			}
			case 730 -> {
				watchSwing(server, minecraft.player.getUUID());
				// The right mouse button while holding: the body is let go and pushed, and the arm swings.
				if (handled != null) {
					var t = handled.bodies[handled.torso];
					handRestX = t.x;
					handRestZ = t.z;
				}
				int dropsBefore = BodyHandling.pushDrops, swingsBefore = BodyHandling.swings, pushesBefore = BodyHandling.localPushes;
				((com.frostfleee.lib.mixin.MinecraftInputInvoker) minecraft).frostfleeelib$startUseItem();
				pushLetGo = handled != null && !BodyHandling.holds(handled.entity.getId()) && BodyHandling.pushDrops > dropsBefore && BodyHandling.localPushes > pushesBefore;
				armSwung = BodyHandling.swings > swingsBefore;
				handHolding = false;
				minecraft.options.keyAttack.setDown(false);
			}
			case 742 -> {
				double moved = Double.NaN;
				if (handled != null) {
					var t = handled.bodies[handled.torso];
					moved = Math.hypot(t.x - handRestX, t.z - handRestZ);
				}
				pushedOnward = moved > 0.3;
				log("the pushed body: " + whereHandled(minecraft));
				log(String.format(java.util.Locale.ROOT, "pushed while held: let go %s, moved %.2f blocks, arm swung %s, the server saw the swing %s", pushLetGo, moved, armSwung, serverSwung));
			}
			case 770 -> {
				// The guide was read from step 750 on (see guideCheck): shown, then hidden with the setting off.
				guideToggles = guideOnRows == 2 && guideOffRows == 0;
				// The platform reaches far past any push (it ended four blocks past the body, which fell off it): a body
				// below it has gone through the floor.
				if (handled != null && handled.bodies[handled.torso].y < 230.0) {
					problems.add("the pushed body is below the floor");
				}
				log("the pushed body at the end: " + whereHandled(minecraft));
				log("the guide: " + guideOnRows + " controls with the setting on, " + guideOffRows + " with it off");
				reachTest = false;
				run(server, "attribute @p minecraft:entity_interaction_range base set 3", "attribute @p minecraft:player.entity_interaction_range base set 3");
			}
			// A piston pushed into the same body again while the game is frozen: its whole move is over when the game goes on.
			case 772 -> {
				FURTHEST.remove("piston part");
				double[] at = SCENE.get("piston");
				for (PhysicsRagdoll ragdoll : PhysicsHost.INSTANCE.ragdolls()) {
					if (at != null && ragdoll.built() && ragdoll.entity.getId() == (int) at[3]) {
						double[] along = new double[ragdoll.bodies.length], across = new double[ragdoll.bodies.length];
						for (int k = 0; k < along.length; k++) {
							along[k] = ragdoll.bodies[k].z;
							across[k] = ragdoll.bodies[k].x;
						}
						PARTS.put(ragdoll.entity.getId(), along);
						PARTS_X.put(ragdoll.entity.getId(), across);
					}
				}
				run(server, pistonAt());
				// Every block round the new piston (the first piston, from step 612, is still there), for the log when it
				// pushes short: once (2026-11-30) the body went back past it instead, and nothing found since explains it.
				if (pistonPlaced != null) {
					PISTON_TRACE.append("; blocks round it:");
					for (int dx = -2; dx <= 2; dx++) {
						for (int dz = -5; dz <= 3; dz++) {
							for (int dy = -1; dy <= 1; dy++) {
								var pos = new net.minecraft.core.BlockPos(pistonPlaced[0] + dx, pistonPlaced[1] + dy, pistonPlaced[2] + dz);
								var state = minecraft.level.getBlockState(pos);
								if (!state.isAir() && !(dy == -1 && state.is(net.minecraft.world.level.block.Blocks.STONE))) {
									PISTON_TRACE.append(' ').append(pos.toShortString()).append(' ').append(state.getBlock().getDescriptionId().replace("block.minecraft.", ""));
								}
							}
						}
					}
				}
				try {
					Thread.sleep(600);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			}
			case 789 -> {
				double pushed = FURTHEST.getOrDefault("piston part", 0.0);
				hitchPushed = pushed > 0.8;
				log(String.format(java.util.Locale.ROOT, "a piston while the game was frozen pushed a part %.2f", pushed) + "; " + PISTON_TRACE);
			}
			case 790 -> {
				boolean back = backAfterRespawn, goneOnRespawn = goneAfterRespawn;
				boolean interactions = reachAimed && reachHeld && guideAimRows == 2 && guideHeldRows == 4 && thirdOutlined && scrolled && pushLetGo && armSwung
						&& serverSwung && pushedOnward && guideToggles;
				// The mod's own resources are loaded (on Fabric and Quilt, by Fabric API's resource loader, which the jar
				// carries): without them the settings show their keys, and blood has no textures.
				translated = net.minecraft.locale.Language.getInstance().has("frostfleeelib.hud.key.attack");
				boolean handling = handAimed && handOutlined && handHeld && handCarried && handDropped && handShoved && interactions;
				boolean environment = wingsOnGround && blastThrew && windThrew && pistonPushed && hitchPushed && stallBody && handling;
				boolean extras = riderBody && (mannequinBody || !HAS_MANNEQUINS) && chestBurnt && netheriteKept && swordBurnt && pushMoved && highBodyFell
						&& arrowsOnBodies && noArrowsOnLiving && arrowsOnLiving && markingsBurnt && kneesFine && playerArrowsBend && playerSleeveBends
						&& limbsSteady() && boatBody && cartBody && elytraFollows && skeletonLanded && skeletonLoosened && sulfurBlockFollows
						&& bloodParticles && bloodStains && bloodOnBodies && bloodOnLiving && screenOpens && translated && environment && RagdollTracker.bodiesBuiltTwice == 0
						&& dismembered && ownSkins && corpseFire && PiecesTest.passed();
				// A resource pack's model drawn away from its physics (only measured with Entity Model Features: RagdollBuilder).
				for (String shape : RagdollBuilder.SHAPE_PROBLEMS) {
					if (!problems.contains(shape)) {
						problems.add(shape);
					}
				}
				boolean pass = missing.isEmpty() && problems.isEmpty() && drawsAfterMobs > 0 && playerBody && keptPastLifetime && back && goneOnRespawn && farBodyDrawn && extras;
				log("RESULT " + (pass ? "PASS" : "FAIL") + ": mobs without a body " + missing + ", problems " + problems
						+ ", posed draws " + drawsAfterMobs + ", player body " + (playerBody ? "followed by the camera" : "missing")
						+ (keptPastLifetime ? ", kept past its lifetime" : ", NOT kept past its lifetime")
						+ (back && goneOnRespawn ? ", gone on respawn" : ", NOT gone on respawn")
						+ (farBodyDrawn ? ", drawn far from its entity" : ", NOT drawn far from its entity")
						+ (riderBody ? ", rider a physics body" : ", rider NOT a physics body")
						+ (!HAS_MANNEQUINS ? "" : mannequinBody ? ", mannequin a body" : ", mannequin NOT a body")
						+ (chestBurnt && swordBurnt ? ", armor and sword burnt" : ", armor or sword NOT burnt")
						+ (netheriteKept ? ", netherite kept" : ", netherite burnt")
						+ (pushMoved ? ", body pushed" : ", body NOT pushed")						+ (highBodyFell ? ", body above the build limit fell" : ", body above the build limit did NOT fall")
						+ (arrowsOnBodies ? ", arrows on bodies" : ", NO arrows on bodies")
						+ (noArrowsOnLiving && arrowsOnLiving ? ", arrows on the living only with the setting" : ", arrows on the living WRONG")
						+ (markingsBurnt ? ", horse markings burnt" : ", horse markings NOT burnt")
						+ (kneesFine ? ", knees and elbows fine" : String.format(java.util.Locale.ROOT, ", knees and elbows WRONG (worst %.1f degrees past while landing)", kneeLandingWorst))
						+ (playerArrowsBend ? ", player arrows follow the bend" : ", player arrows do NOT follow the bend")
						+ (playerSleeveBends ? ", player sleeves bend" : ", player sleeves do NOT bend")
						+ (boatBody && cartBody ? ", boat and minecart riders bodies" : ", boat or minecart rider NOT a body")
						+ (elytraFollows ? ", elytra follows" : ", elytra does NOT follow")
						+ (skeletonLanded && skeletonLoosened ? ", skeletons break apart" : ", skeletons do NOT break apart (landing " + skeletonLanded + ", in the air " + skeletonLoosened + ")")
						+ (sulfurBlockFollows ? (HAS_SULFUR_CUBES ? ", sulfur cube block follows" : "") : ", sulfur cube block does NOT follow")
						+ (bloodParticles && bloodStains && bloodOnBodies && bloodOnLiving ? ", blood drawn" : ", blood NOT all drawn (particles " + bloodParticles + ", stains "
								+ bloodStains + ", bodies " + bloodOnBodies + ", living " + bloodOnLiving + ")")
						+ (screenOpens ? ", settings screen opens" : ", settings screen does NOT open")
						+ (translated ? ", own translations loaded" : ", own translations NOT loaded")
						+ (dismembered ? ", dismemberment cuts off heads and limbs" : ", dismemberment WRONG (" + dismemberReport + ")")
						+ (PiecesTest.passed() ? ", loose parts each a thing of their own (" + PiecesTest.report + ")" : ", loose parts NOT on their own " + PiecesTest.wrong)
						+ (ownSkins ? ", each repeated limb has its own blood" : ", repeated limbs do NOT have their own blood (" + ownSkinsReport + ")")
						+ (corpseFire ? ", corpses burn until water and catch fire" : ", corpse fire WRONG (" + corpseFireReport + ")")
						+ (wingsOnGround ? ", elytra wings a part" : ", elytra wings NOT a part on the ground")
						+ (hitchPushed ? ", pushed by a piston in a freeze" : ", NOT pushed by a piston in a freeze")
						+ (stallBody ? ", a body for a mob killed in a freeze" : ", NO body for a mob killed in a freeze")
						+ (blastThrew && windThrew && pistonPushed ? ", lying bodies thrown by a blast, a wind charge and a piston"
								: ", lying bodies NOT all moved (blast " + blastThrew + ", wind charge " + windThrew + ", piston " + pistonPushed + ")")
						+ (handling ? ", a body held, carried and pushed by hand"
								: ", a body NOT handled by hand (looked at " + handAimed + ", outlined " + handOutlined + ", held " + handHeld + ", carried " + handCarried
										+ ", let go " + handDropped + ", pushed " + handShoved + ", from far " + reachAimed + "/" + reachHeld + ", guide " + guideAimRows + "/"
										+ guideHeldRows + ", outlined in third person " + thirdOutlined + ", scrolled " + scrolled + ", pushed while held " + pushLetGo
										+ ", arm swung " + armSwung + ", swing seen by the server " + serverSwung + ", moved on " + pushedOnward + ", guide setting " + guideToggles + ")")
						+ (RagdollTracker.bodiesBuiltTwice == 0 ? ", one body per death" : ", " + RagdollTracker.bodiesBuiltTwice + " deaths given a second body")
						+ (limbsSteady() ? ", limbs steady (" + PoseWatch.shakes + " shakes in " + PoseWatch.jolts + " jolts, fastest " + Math.round(PoseWatch.fastest) + " degrees a tick)" : ", limbs NOT steady (" + PoseWatch.mismatches + " misplaced, " + PoseWatch.jumps + " jumps, " + PoseWatch.shakes
								+ " shakes in " + PoseWatch.jolts + " jolts, " + PoseWatch.twitching + " bodies twitching, fastest " + Math.round(PoseWatch.fastest) + " degrees a tick)"));
				if (!FLICKER_WATCH) {
					minecraft.stop();
				}
			}
			// The flicker watch's bodies (see FLICKER_WATCH_STEP): a row of mobs four to six blocks ahead, killed, and left
			// to settle, with the camera looking down at them.
			case 795 -> {
				if (FLICKER_WATCH) {
					minecraft.player.setXRot(35.0F);
					String[] kinds = {"zombie", "cow", "skeleton", "pig", "villager"};
					for (int i = 0; i < kinds.length; i++) {
						run(server, String.format(java.util.Locale.ROOT,
								"execute at @p rotated ~ 0 run summon minecraft:%s ^%.1f ^ ^%.1f {NoAI:1b,Tags:[\"flickerwatch\"]}", kinds[i], i * 1.5 - 3.0, 4.0 + (i % 2) * 2.0));
					}
				}
			}
			case 805 -> {
				if (FLICKER_WATCH) {
					run(server, "kill @e[tag=flickerwatch]");
				}
			}
			case 870 -> {
				if (FLICKER_WATCH) {
					log("flicker watch done: bodies in plain view for " + PhysicsRagdoll.framesInView + " frames, not drawn in " + PhysicsRagdoll.framesMissed + " of them");
					minecraft.stop();
				}
			}
			default -> {
			}
		}
	}

	/** Where the handled body is, and what the player's look meets, for the log. */
	private static String whereHandled(Minecraft minecraft) {
		if (handled == null) {
			return "none";
		}
		var t = handled.bodies[handled.torso];
		var player = minecraft.player;
		var eye = player.getEyePosition();
		var hit = player.pick(BodyHandling.reach(player), 1.0F, false);
		var crosshair = minecraft.hitResult;
		return String.format(java.util.Locale.ROOT, "torso (%.2f %.2f %.2f) v (%.2f %.2f %.2f), stage from y 231, eye (%.2f %.2f %.2f), %.2f away, reach %.1f, look %s, block hit %s %s at %.2f, crosshair %s, target %d (body %d), in the list %s, failed %s, retired %s, screen %s",
				t.x, t.y, t.z, t.vx, t.vy, t.vz, eye.x, eye.y, eye.z, eye.distanceTo(new net.minecraft.world.phys.Vec3(t.x, t.y, t.z)), BodyHandling.reach(player), player.getLookAngle(),
				hit.getType(), hit.getLocation(), eye.distanceTo(hit.getLocation()), crosshair == null ? "none" : crosshair.getType() + " " + crosshair.getLocation()
						+ (crosshair instanceof net.minecraft.world.phys.EntityHitResult e ? " " + e.getEntity() : ""),
				BodyHandling.target(), handled.entity.getId(), PhysicsHost.INSTANCE.ragdolls().contains(handled), handled.failed, handled.retired, Compat.screen());
	}

	/** The scroll wheel turned, as the game hands it on (window, sideways, up). */
	private static void scroll(Minecraft minecraft, double up) {
		((com.frostfleee.lib.mixin.MouseScrollInvoker) minecraft.mouseHandler).frostfleeelib$onScroll(windowHandle(minecraft), 0.0, up);
	}

	/** The game window's handle (its method's name changed in 26.x); 0 if it cannot be found. */
	private static long windowHandle(Minecraft minecraft) {
		Object window = minecraft.getWindow();
		for (String name : new String[] {"handle", "getWindow"}) {
			try {
				java.lang.reflect.Method method = window.getClass().getMethod(name);
				if (method.getReturnType() == long.class) {
					return (long) method.invoke(window);
				}
			} catch (ReflectiveOperationException | RuntimeException e) {
				// The other name.
			}
		}
		return 0L;
	}

	/** The hotbar slot picked (a method from 1.21.5, a field before). */
	private static int selectedSlot(Minecraft minecraft) {
		Object inventory = minecraft.player.getInventory();
		try {
			return (int) inventory.getClass().getMethod("getSelectedSlot").invoke(inventory);
		} catch (ReflectiveOperationException | RuntimeException e) {
			try {
				return inventory.getClass().getField("selected").getInt(inventory);
			} catch (ReflectiveOperationException | RuntimeException f) {
				return -1;
			}
		}
	}

	/**
	 * Looks for the swing of the push on each of the server's own ticks, up to step 738. A swing lasts six of them: a client
	 * that stood still for half a second found it over when it looked itself (NeoForge 1.21-1.21.1 gate of 2026-12-17).
	 */
	private static void watchSwing(MinecraftServer server, java.util.UUID id) {
		server.addTickable(() -> {
			if (!serverSwung && inWorld <= 738) {
				serverSwung = swingingOnServer(server, id);
			}
		});
	}

	/** Whether the server's copy of this player is swinging its arm (a method on 26.3, a field before). */
	private static boolean swingingOnServer(MinecraftServer server, java.util.UUID id) {
		var player = server.getPlayerList().getPlayer(id);
		if (player == null) {
			return false;
		}
		try {
			return (boolean) net.minecraft.world.entity.LivingEntity.class.getMethod("isSwinging").invoke(player);
		} catch (ReflectiveOperationException | RuntimeException e) {
			try {
				return net.minecraft.world.entity.LivingEntity.class.getField("swinging").getBoolean(player);
			} catch (ReflectiveOperationException | RuntimeException f) {
				return false;
			}
		}
	}

	/** Turns the player to look at a point. */
	/**
	 * A point on the torso of a body that the player's eyes see the torso at, before any other part: the hand checks hold
	 * the body by its torso. Aimed at the torso's middle, an arm lying across it was held instead (the Ragdoll Deaths gate's
	 * NeoForge 26.2-26.3 game of 2026-12-03), and a body held by a limb in an odd pose comes round less far (HoldTest).
	 * {x, y, z, how far from the torso's middle, 1 if the torso is seen there first}.
	 */
	private static double[] torsoAim(Minecraft minecraft, PhysicsRagdoll ragdoll) {
		var eye = minecraft.player.getEyePosition();
		return torsoAim(eye.x, eye.y, eye.z, ragdoll);
	}

	/**
	 * Where the player stands to see the torso before any other part: the first of the given offsets from the torso (x and
	 * z, at the given eye height above the player's feet y) that has a point of it in sight, or the first offset.
	 * {x, y, z of the feet, which offset, 1 if the torso is in sight from there}.
	 */
	private static double[] torsoStand(Minecraft minecraft, PhysicsRagdoll ragdoll, double feetY, double[][] offsets) {
		var t = ragdoll.bodies[ragdoll.torso];
		double eyeHeight = minecraft.player.getEyeHeight();
		for (int i = 0; i < offsets.length; i++) {
			double x = t.x + offsets[i][0], z = t.z + offsets[i][1];
			if (torsoAim(x, feetY + eyeHeight, z, ragdoll)[4] > 0.0) {
				return new double[] {x, feetY, z, i, 1.0};
			}
		}
		return new double[] {t.x + offsets[0][0], feetY, t.z + offsets[0][1], 0, 0.0};
	}

	private static double[] torsoAim(double eyeX, double eyeY, double eyeZ, PhysicsRagdoll ragdoll) {
		var eye = new net.minecraft.world.phys.Vec3(eyeX, eyeY, eyeZ);
		var t = ragdoll.bodies[ragdoll.torso];
		// First a point with the other parts well out of the way, then any point in sight.
		double[] clear = torsoAim(eye, t, 0.08);
		return clear != null ? clear : (clear = torsoAim(eye, t, 0.0)) != null ? clear : new double[] {t.x, t.y, t.z, 0.0, 0.0};
	}

	/** A point of the torso seen before any other part, also by looks passing this far beside it; null if there is none. */
	private static double[] torsoAim(net.minecraft.world.phys.Vec3 eye, com.frostfleee.lib.physics.Body t, double beside) {
		double[] steps = {0.0, 0.6, -0.6};
		for (double a : steps) {
			for (double b : steps) {
				for (double c : steps) {
					double lx = a * t.hx, ly = b * t.hy, lz = c * t.hz;
					// The point into the world: the torso's rotation applied to it.
					double cx = t.qy * lz - t.qz * ly, cy = t.qz * lx - t.qx * lz, cz = t.qx * ly - t.qy * lx;
					double ccx = t.qy * cz - t.qz * cy, ccy = t.qz * cx - t.qx * cz, ccz = t.qx * cy - t.qy * cx;
					double px = t.x + lx + 2.0 * (t.qw * cx + ccx), py = t.y + ly + 2.0 * (t.qw * cy + ccy), pz = t.z + lz + 2.0 * (t.qw * cz + ccz);
					boolean first = torsoFirst(eye, t, px, py, pz);
					for (int i = 0; first && beside > 0.0 && i < 6; i++) {
						double off = i % 2 == 0 ? beside : -beside;
						first = torsoFirst(eye, t, px + (i / 2 == 0 ? off : 0.0), py + (i / 2 == 1 ? off : 0.0), pz + (i / 2 == 2 ? off : 0.0));
					}
					if (first) {
						return new double[] {px, py, pz, Math.sqrt((px - t.x) * (px - t.x) + (py - t.y) * (py - t.y) + (pz - t.z) * (pz - t.z)), 1.0};
					}
				}
			}
		}
		return null;
	}

	/** Whether a look from the eye through this point meets the torso before any other part of any body. */
	private static boolean torsoFirst(net.minecraft.world.phys.Vec3 eye, com.frostfleee.lib.physics.Body t, double px, double py, double pz) {
		double dx = px - eye.x, dy = py - eye.y, dz = pz - eye.z, length = Math.sqrt(dx * dx + dy * dy + dz * dz);
		dx /= length;
		dy /= length;
		dz /= length;
		double torsoAt = RemoteRagdolls.hit(t, eye.x, eye.y, eye.z, dx, dy, dz);
		boolean first = torsoAt >= 0.0;
		for (PhysicsRagdoll other : PhysicsHost.INSTANCE.ragdolls()) {
			for (int i = 0; first && i < other.bodies.length; i++) {
				if (other.bodies[i] != t) {
					double at = RemoteRagdolls.hit(other.bodies[i], eye.x, eye.y, eye.z, dx, dy, dz);
					first = at < 0.0 || at > torsoAt;
				}
			}
		}
		return first;
	}

	/**
	 * Moves the player at once, on the client and on the server. Moved on the client alone, the server could call the
	 * move wrong and put the player back: once in 560 games (2026-12-12, Quilt 1.21.4, during a stall) "moved wrongly!"
	 * undid the move to the body to hold, and the look missed it. The server's teleport keeps the look as it is.
	 */
	static void jump(Minecraft minecraft, MinecraftServer server, double x, double y, double z) {
		minecraft.player.setPos(x, y, z);
		run(server, String.format(java.util.Locale.ROOT, "tp @p %.5f %.5f %.5f", x, y, z));
	}

	public static void face(Minecraft minecraft, double x, double y, double z) {
		var eye = minecraft.player.getEyePosition();
		double dx = x - eye.x, dy = y - eye.y, dz = z - eye.z;
		minecraft.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
		minecraft.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
	}

	/** The step each body was first seen built on. */
	private static final java.util.Map<PhysicsRagdoll, Integer> BUILT_AT = new java.util.IdentityHashMap<>();

	/** Notes what the 1.2.1 checks look for on a body. */
	private static void notice(PhysicsRagdoll ragdoll) {
		if (!ragdoll.built()) {
			return;
		}
		BUILT_AT.putIfAbsent(ragdoll, inWorld);
		String id = EntityFilter.idOf(ragdoll.entity.getType());
		boatBody |= id.equals("minecraft:zombie_villager") && ragdoll.seatThrow != null;
		cartBody |= id.equals("minecraft:drowned") && ragdoll.seatThrow != null;
		elytraFollows |= id.equals("minecraft:husk") && ragdoll.layersCarried > 0;
		if (ragdoll.special != null && ragdoll.special.brokeBy != null) {
			skeletonLanded |= ragdoll.special.brokeBy.equals("landing");
			// It lets go 1.5 seconds after death, to the tick (counted from when this client saw it die).
			skeletonLoosened |= ragdoll.special.brokeBy.equals("loosened") && ragdoll.special.brokeAt == SpecialBodies.LOOSEN_TICKS;
		}
		bloodOnBodies |= ragdoll.bloodPainted();
	}

	/** No body part drawn off its body, jumping, or thrashing: what a limb glitch looks like to the pose watch. */
	private static boolean limbsSteady() {
		return PoseWatch.mismatches == 0 && PoseWatch.jumps == 0 && PoseWatch.jolts <= 8 && PoseWatch.twitching == 0 && PoseWatch.fastest <= 70.0;
	}

	private static void stickArrows(MinecraftServer server, int count) {
		onServer(server, () -> {
			StringBuilder given = new StringBuilder();
			for (net.minecraft.server.level.ServerLevel level : server.getAllLevels()) {
				for (net.minecraft.world.entity.Entity entity : level.getAllEntities()) {
					if (entity instanceof net.minecraft.world.entity.LivingEntity living && !(entity instanceof net.minecraft.world.entity.player.Player) && living.isAlive()) {
						living.setArrowCount(count);
						given.append(' ').append(EntityFilter.idOf(entity.getType()).replace("minecraft:", ""));
					}
				}
			}
			log(count + " arrows each, on the server, at server tick " + server.getTickCount() + ":" + given);
		});
	}

	/** The living mobs near the player as this client sees them, with their arrows. */
	private static void logLivingArrows(Minecraft minecraft) {
		StringBuilder seen = new StringBuilder();
		for (net.minecraft.world.entity.Entity entity : minecraft.level.entitiesForRendering()) {
			if (entity instanceof net.minecraft.world.entity.LivingEntity living && !(entity instanceof net.minecraft.world.entity.player.Player) && living.isAlive()
					&& entity.distanceTo(minecraft.player) < 20) {
				seen.append(' ').append(EntityFilter.idOf(entity.getType()).replace("minecraft:", "")).append('=').append(living.getArrowCount()).append('/')
						.append(StuckArrows.shownOn(living));
			}
		}
		log("living mobs here (arrows / shown), step " + inWorld + " (server tick " + (startServerTick + inWorld - 1) + "), setting " + ConfigStore.get().stuckArrowsOnLiving + ":" + seen);
	}

	private static void report(Minecraft minecraft) {
		var lines = RagdollTracker.INSTANCE.physicsReport();
		log(lines.size() + " physics bodies, " + PhysicsPoseApplier.writes + " posed draws so far");
		for (String line : lines) {
			log("  " + line);
		}
	}

	static void run(MinecraftServer server, String... commands) {
		onServer(server, () -> {
			for (String command : commands) {
				server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
			}
		});
	}

	/** The work given to the server that it has not done yet (see tick: the steps wait for it). */
	private static final java.util.concurrent.atomic.AtomicInteger SERVER_PENDING = new java.util.concurrent.atomic.AtomicInteger();

	/**
	 * Gives the server work to do on its own thread, counted until it is done. The server takes such work only when a tick
	 * leaves it time: a server running behind runs tick after tick first. Twice on 2026-12-07 the arrows of step 141 were
	 * put on 14 ticks later, after step 149 had looked for them.
	 */
	static void onServer(MinecraftServer server, Runnable task) {
		SERVER_PENDING.incrementAndGet();
		server.execute(() -> {
			try {
				task.run();
			} finally {
				SERVER_PENDING.decrementAndGet();
			}
		});
	}

	static void log(String message) {
		RagdollClient.LOGGER.info("SELFTEST {}", message);
	}
}
