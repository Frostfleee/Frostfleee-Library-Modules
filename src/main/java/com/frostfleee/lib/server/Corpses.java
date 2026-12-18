package com.frostfleee.lib.server;

import com.frostfleee.lib.core.DeathFluids;
import com.frostfleee.lib.core.JointRole;
import com.frostfleee.lib.core.RagdollConfig;
import com.frostfleee.lib.physics.Body;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * The server's corpses, by Ragdoll Deaths' settings alone (owner, 2026-12-01): which deaths get one, how the killing
 * blow throws it, how long it lies. A mod that runs corpses on the server (Ragdoll Stuff) asks here, with
 * {@link com.frostfleee.lib.core.DeathSettings#get()}, so a corpse every player sees acts as Ragdoll Deaths' own would.
 */
public final class Corpses {
	private Corpses() {
	}

	/**
	 * Whether this dead mob or player becomes a corpse: death bodies on, as physics bodies, players' too for a player,
	 * not asleep, not one of the Always Vanilla Death mobs, and a rider only if Thrown Riders lets it (as Ragdoll
	 * Deaths decides for its own bodies, less the render distance, which is each player's own).
	 */
	public static boolean allowed(LivingEntity entity, RagdollConfig config) {
		if (!config.enabled || !config.physicsRagdolls) {
			return false;
		}
		if (entity instanceof Player && !config.playerRagdolls) {
			return false;
		}
		if (entity.isSleeping() || config.isExcluded(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString())) {
			return false;
		}
		return !entity.isPassenger() || isVehicleRider(entity) || config.throwRiders && isMountedRider(entity);
	}

	/**
	 * Riding a mob (a horse, a spider, a chicken, a ravager) and above any water or lava, so the body can be thrown
	 * off. Boats and minecarts are {@link #isVehicleRider}.
	 */
	public static boolean isMountedRider(LivingEntity entity) {
		return entity.getVehicle() instanceof LivingEntity && !entity.isInWater() && !entity.isInLava();
	}

	/**
	 * Seated in a boat, a raft or a minecart (of any kind): the body slumps out of the seat with the vehicle's
	 * momentum, whatever Thrown Riders is set to. Known by the vehicle's id, which has had different classes across
	 * game versions; modded boats and carts named that way count too.
	 */
	public static boolean isVehicleRider(LivingEntity entity) {
		Entity vehicle = entity.getVehicle();
		if (vehicle == null || vehicle instanceof LivingEntity) {
			return false;
		}
		String path = BuiltInRegistries.ENTITY_TYPE.getKey(vehicle.getType()).getPath();
		return path.endsWith("boat") || path.endsWith("raft") || path.contains("minecart");
	}

	/**
	 * The killing blow throws the corpse as Ragdoll Deaths throws its own bodies (Hit Strength, Explosion Strength).
	 *
	 * @return a few words for the log
	 */
	public static String blow(ServerRagdoll ragdoll, RagdollConfig config) {
		String what = com.frostfleee.lib.client.DeathBlow.apply(ragdoll.entity, ragdoll.bodies, ragdoll.joints, ragdoll.roles, config);
		// Skeletons come apart, a snow golem loses its head, a blaze its rods: as Ragdoll Deaths' own bodies do.
		ragdoll.special = CorpseSpecials.create(ragdoll, com.frostfleee.lib.client.DeathBlow.lastStrength);
		// Dismemberment, by Ragdoll Deaths' setting on this server: the head, arms and legs come off, as on its own bodies.
		if (config.dismemberment && ragdoll.special == null) {
			ragdoll.cuts = com.frostfleee.lib.world.Dismemberment.cut(ragdoll.island, ragdoll.bodies, ragdoll.roles, ragdoll.entity.getUUID().getMostSignificantBits());
			if (ragdoll.cuts.length > 0) {
				what += "; " + ragdoll.cuts.length + " parts off";
			}
		}
		ragdoll.island.wake();
		return what;
	}

	/**
	 * Whether the corpse's time is up: its Body Lifetime, or for a player with Player Body Until Respawn, until they
	 * are back; with Sink in Lava, once it has gone under.
	 */
	public static boolean expired(ServerRagdoll ragdoll, RagdollConfig config) {
		// A corpse in pieces loses them one by one in lava (see ServerRagdolls.vanishPieces).
		if (!ragdoll.island.apart() && DeathFluids.goneInLava(ragdoll.lavaTicks[0], config)) {
			return true;
		}
		if (config.playerBodyUntilRespawn && ragdoll.entity instanceof Player dead) {
			return respawned(dead);
		}
		return ragdoll.age >= config.bodyLifetimeTicks;
	}

	/** A dead player is back: the server swaps in a new, living player with the same id when they respawn. */
	private static boolean respawned(Player dead) {
		if (!(dead.level() instanceof ServerLevel level)) {
			return true;
		}
		Player now = level.getServer().getPlayerList().getPlayer(dead.getUUID());
		return now != null && now != dead && now.isAlive();
	}

	/** Water and lava on a corpse's part, as Ragdoll Deaths' FluidForces does it: lift, drag and turning drag. */
	static void fluid(Body b, JointRole role, boolean torso, boolean lava, double under, int lavaTicks, RagdollConfig config) {
		double floats = lava ? DeathFluids.lavaFloat(lavaTicks, config) : DeathFluids.waterFloat(role, torso, config);
		b.lift = DeathFluids.GRAVITY * floats * under;
		double speed = Math.sqrt((b.vx - b.flowX) * (b.vx - b.flowX) + (b.vy - b.flowY) * (b.vy - b.flowY) + (b.vz - b.flowZ) * (b.vz - b.flowZ));
		b.fluidDrag = (lava ? DeathFluids.LAVA_DRAG + DeathFluids.LAVA_SPEED_DRAG * speed : DeathFluids.WATER_DRAG + DeathFluids.WATER_SPEED_DRAG * speed) * under;
		b.fluidSpinDrag = (lava ? DeathFluids.LAVA_DRAG : DeathFluids.WATER_SPIN_DRAG) * under;
	}
}
