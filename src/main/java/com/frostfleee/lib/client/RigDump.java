package com.frostfleee.lib.client;

import com.frostfleee.lib.mixin.CreateWorldScreenAccessor;
import com.frostfleee.lib.physics.Body;
import com.frostfleee.lib.physics.Joint;
import com.frostfleee.lib.rig.Rig;
import com.frostfleee.lib.rig.RigBook;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;

/**
 * Development only: measures every mob's ragdoll and writes the rigs a server builds bodies from (see {@link Rig}). It
 * runs when the game is started with {@code -Dfrostfleeelib.dumprigs=<file>}: it creates a world, kills each kind of mob
 * in front of the camera with no AI (and its baby, where it has one), records the body the client builds for it, writes
 * the file and closes the game.
 */
public final class RigDump {
	public static final String TARGET = System.getProperty("frostfleeelib.dumprigs");
	public static final boolean ENABLED = TARGET != null;
	/**
	 * With {@code -Dfrostfleeelib.dumpknees=true}: measured with Knees and Elbows on, as {@code <mob>#knees} rigs (only those
	 * whose limbs bend), which the server builds a corpse from when Ragdoll Deaths' Knees and Elbows is on.
	 */
	public static final boolean KNEES = Boolean.getBoolean("frostfleeelib.dumpknees");
	private static com.frostfleee.lib.core.RagdollConfig before;

	private static final int TICKS_PER_MOB = 12;
	private static final java.util.Set<String> SKIPPED = java.util.Set.of("minecraft:player", "minecraft:ender_dragon", "minecraft:wither",
			"minecraft:armor_stand", "minecraft:giant", "minecraft:creaking");

	private static int ticks;
	private static boolean opened, created, prepared;
	private static int createScreenTicks;
	private static List<String> queue;
	private static int index = -1;
	private static int startedAt;
	private static String current;
	private static final Map<String, Rig> rigs = new LinkedHashMap<>();

	private RigDump() {
	}

	/** Called for every ragdoll as it is built; keeps the first one built for the mob being measured. */
	static void record(PhysicsRagdoll ragdoll) {
		if (!ENABLED || current == null || !ragdoll.built()) {
			return;
		}
		LivingEntity entity = ragdoll.entity;
		String id = EntityFilter.idOf(entity.getType()) + (KNEES ? "#knees" : "") + (entity.isBaby() ? "#baby" : "");
		if (!id.equals(current) || rigs.containsKey(id)) {
			return;
		}
		double turn = Math.toRadians(180.0 - entity.yBodyRot);
		// From the world into the mob's own space: the inverse of the turn the model is drawn with.
		double cos = Math.cos(-turn), sin = Math.sin(-turn), s = Math.sin(-turn / 2.0), c = Math.cos(-turn / 2.0);
		double total = 0.0;
		for (Body b : ragdoll.bodies) {
			total += b.mass;
		}
		Rig.Part[] parts = new Rig.Part[ragdoll.bodies.length];
		for (int i = 0; i < parts.length; i++) {
			Body b = ragdoll.bodies[i];
			double dx = b.x - entity.getX(), dy = b.y - entity.getY(), dz = b.z - entity.getZ();
			double lx = cos * dx + sin * dz, lz = -sin * dx + cos * dz;
			double qx = c * b.qx + s * b.qz, qy = c * b.qy + s * b.qw, qz = c * b.qz - s * b.qx, qw = c * b.qw - s * b.qy;
			parts[i] = new Rig.Part(keyOf(ragdoll, i), ragdoll.roles != null && ragdoll.roles[i] != null ? ragdoll.roles[i].name() : "BODY",
					b.hx, b.hy, b.hz, b.mass / total, new double[] {lx, dy, lz, qx, qy, qz, qw},
					new double[] {b.friction, b.restitution, b.linearDrag, b.angularDrag});
		}
		List<Rig.Link> links = new ArrayList<>();
		for (Joint j : ragdoll.island.joints) {
			links.add(new Rig.Link(indexOf(ragdoll.bodies, j.a), indexOf(ragdoll.bodies, j.b), j.type, j.localFrame(),
					new double[] {j.lo, j.hi, j.swing1Lo, j.swing1Hi, j.swing2Lo, j.swing2Hi, j.twistLo, j.twistHi, j.damping, j.breakForce}));
		}
		// The standing size: a dying player or mannequin has a box of only 0.2 blocks (the server scales rigs by width).
		var size = entity.getDimensions(net.minecraft.world.entity.Pose.STANDING);
		// The reflexes: which joints move on their own while the body falls, and from what rest pose (the server's corpses
		// get the same ones; it has no models to read them from).
		Rig.Reflex[] reflexes = null;
		double[] torsoRest = null;
		if (ragdoll.reflexes != null) {
			List<Rig.Reflex> found = new ArrayList<>();
			java.util.List<Joint> joints = java.util.Arrays.asList(ragdoll.island.joints);
			for (Reflexes.Fibre f : ragdoll.reflexes.fibres()) {
				int link = joints.indexOf(f.joint());
				if (link >= 0) {
					found.add(new Rig.Reflex(link, f.role().name(), f.side().name(), f.hinge(), f.nested(), new double[] {f.rest()[0], f.rest()[1], f.rest()[2]}));
				}
			}
			float[] rest = ragdoll.reflexes.torsoRest();
			reflexes = found.toArray(Rig.Reflex[]::new);
			torsoRest = new double[] {rest[0], rest[1], rest[2]};
		}
		rigs.put(id, new Rig(id, size.width(), size.height(), parts, links.toArray(Rig.Link[]::new), reflexes, torsoRest));
		RagdollClient.LOGGER.info("RIGDUMP {} parts {} joints {}", id, parts.length, links.size());
	}

	/** The model part a body moves, named by its path: the same name the server's body and the client's carry. */
	public static String keyOf(PhysicsRagdoll ragdoll, int body) {
		PhysicsRagdoll.Link best = null;
		for (PhysicsRagdoll.Link link : ragdoll.links) {
			if (link.body() == body && !link.hidden() && (best == null || link.path().length < best.path().length)) {
				best = link;
			}
		}
		return best == null ? "" : String.join("/", best.path());
	}

	private static int indexOf(Body[] bodies, Body body) {
		for (int i = 0; i < bodies.length; i++) {
			if (bodies[i] == body) {
				return i;
			}
		}
		throw new IllegalStateException("a joint's body is not in its ragdoll");
	}

	public static void clientTick(Minecraft minecraft) {
		if (!ENABLED) {
			return;
		}
		ticks++;
		minecraft.options.pauseOnLostFocus = false;
		if (minecraft.level == null || minecraft.player == null) {
			if (!opened && (Compat.screen() instanceof TitleScreen || ticks > 600 && !(Compat.screen() instanceof CreateWorldScreen))) {
				opened = true;
				Compat.openCreateWorld(minecraft);
			} else if (!created && Compat.screen() instanceof CreateWorldScreen screen && ++createScreenTicks > 20) {
				created = true;
				((CreateWorldScreenAccessor) screen).frostfleeelib$create();
			}
			return;
		}
		if (Compat.screen() instanceof net.minecraft.client.gui.screens.PauseScreen) {
			Compat.setScreen(null);
		}
		MinecraftServer server = minecraft.getSingleplayerServer();
		if (!prepared) {
			prepared = true;
			startedAt = ticks + 60;
			if (KNEES) {
				before = ConfigStore.get().copy();
				com.frostfleee.lib.core.RagdollConfig knees = before.copy();
				knees.kneesAndElbows = true;
				ConfigStore.save(knees);
			}
			queue = new ArrayList<>();
			for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
				String id = BuiltInRegistries.ENTITY_TYPE.getKey(type).toString();
				if (!SKIPPED.contains(id)) {
					queue.add(id);
				}
			}
			run(server, "gamerule doMobLoot false", "gamerule doMobSpawning false", "gamerule doDaylightCycle false", "time set noon",
					"gamemode spectator @p", "tp @p 0 201 0 0 0", "fill -8 199 -8 8 199 8 minecraft:stone", "fill -8 200 -8 8 220 8 minecraft:air");
			return;
		}
		if (ticks < startedAt) {
			return;
		}
		int step = ticks - startedAt;
		int mob = step / TICKS_PER_MOB, at = step % TICKS_PER_MOB;
		if (mob >= queue.size() * 2) {
			write();
			minecraft.stop();
			return;
		}
		String id = queue.get(mob / 2);
		boolean baby = mob % 2 == 1;
		if (at == 0) {
			current = id + (KNEES ? "#knees" : "") + (baby ? "#baby" : "");
			// Summoned in front of the camera, facing it, with no AI: standing still in the pose it is drawn in.
			String nbt = "{NoAI:1b,Silent:1b,Rotation:[180f,0f]" + (baby ? ",IsBaby:1b,Age:-24000" : "") + "}";
			run(server, "kill @e[type=!minecraft:player]", "summon " + id + " 0 200 4 " + nbt);
		} else if (at == 6) {
			run(server, "kill @e[type=!minecraft:player]");
		} else if (at == TICKS_PER_MOB - 1) {
			current = null;
		}
	}

	private static void run(MinecraftServer server, String... commands) {
		server.execute(() -> {
			for (String command : commands) {
				server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
			}
		});
	}

	private static void write() {
		// A baby that is drawn with the adult's model gives the adult's rig again, smaller: keep only babies of their own.
		if (before != null) {
			ConfigStore.save(before);
		}
		List<Rig> out = new ArrayList<>();
		for (Rig rig : rigs.values()) {
			if (KNEES && !bends(rig)) {
				// Its limbs do not bend: the rig without knees is the same.
				continue;
			}
			if (rig.id().endsWith("#baby")) {
				Rig adult = rigs.get(rig.id().substring(0, rig.id().length() - 5));
				if (adult != null && sameShape(adult, rig)) {
					continue;
				}
			}
			out.add(rig);
		}
		try {
			Path path = Path.of(TARGET);
			Files.createDirectories(path.toAbsolutePath().getParent());
			Files.writeString(path, RigBook.GSON.toJson(out));
			RagdollClient.LOGGER.info("RIGDUMP wrote {} rigs to {}", out.size(), path.toAbsolutePath());
		} catch (java.io.IOException e) {
			RagdollClient.LOGGER.error("RIGDUMP could not write {}", TARGET, e);
		}
	}

	private static boolean bends(Rig rig) {
		for (Rig.Part part : rig.parts()) {
			if (part.key().endsWith(LimbSplitter.LOWER)) {
				return true;
			}
		}
		return false;
	}

	private static boolean sameShape(Rig adult, Rig baby) {
		if (adult.parts().length != baby.parts().length) {
			return false;
		}
		for (int i = 0; i < adult.parts().length; i++) {
			if (!adult.parts()[i].key().equals(baby.parts()[i].key())) {
				return false;
			}
		}
		double scale = baby.width() / adult.width();
		for (int i = 0; i < adult.parts().length; i++) {
			if (Math.abs(adult.parts()[i].hy() * scale - baby.parts()[i].hy()) > 0.02) {
				return false;
			}
		}
		return true;
	}
}
