package com.frostfleee.lib.client;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/**
 * Whether a corpse is burning. A mob or player that dies burning keeps its flames on its body, and a body that touches
 * lava or fire (fire, soul fire) catches fire, as a living mob does. Unlike a living mob it never burns out by itself:
 * only water, rain or powder snow puts it out, with the game's hiss.
 *
 * <p>Each body part is tested once a tick: the column of blocks from its lowest point to its highest. The flames are
 * drawn by the game's own flame drawing, moved onto the body (see EntityRenderDispatcherMixin).
 */
final class CorpseFire {
	/** For the self-test: how many corpses caught fire after death, and how many were put out. */
	static int caught, putOut;
	/** For the self-test: how many corpses took the flames they died in a tick or more after their death (see diedBurning). */
	static int litLate;
	/** For the self-test: the most client ticks a dead mob had run before the flames it died in reached its corpse. */
	static int litLateTicks;

	private boolean burning, everPutOut;
	/** When the body was made, for diedBurning's window. */
	private final long madeAt = System.nanoTime();
	/** This tick's finds, over every part tested. */
	private boolean fireNow, waterNow;
	private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

	CorpseFire(boolean burning) {
		this.burning = burning;
	}

	boolean burning() {
		return burning;
	}

	/**
	 * The flames the mob died in, seen after its body was made: the server sends a death at once (entity event 3, on
	 * which the client sets the mob's health to 0) but its burning flag only with the next tick's entity data, so a mob
	 * set on fire and killed in one tick (a Fire Aspect blow that kills) is dead on the client before it burns there.
	 */
	void diedBurning(int deathTime) {
		// Within three of its ticks, or 300 ms: a client running behind (a freeze, a slow frame) catches up ten ticks a frame,
		// between two reads of what the server sent, so the flag can come ten or more ticks after the death on it.
		if (!burning && !everPutOut && (deathTime <= 3 || System.nanoTime() - madeAt < 300_000_000L)) {
			burning = true;
			litLate++;
			litLateTicks = Math.max(litLateTicks, deathTime);
		}
	}

	/** Starts a tick's test of the body's parts. */
	void begin() {
		fireNow = false;
		waterNow = false;
	}

	/** One part of the body: a column at (x, z) from {@code bottom} to {@code top}. */
	void touch(Level level, double x, double bottom, double top, double z) {
		int bx = Mth.floor(x), bz = Mth.floor(z);
		for (int y = Mth.floor(bottom); y <= Mth.floor(top); y++) {
			cursor.set(bx, y, bz);
			FluidState fluid = level.getFluidState(cursor);
			if (!fluid.isEmpty() && bottom < y + fluid.getHeight(level, cursor)) {
				if (fluid.is(FluidTags.LAVA)) {
					fireNow = true;
				} else if (fluid.is(FluidTags.WATER)) {
					waterNow = true;
				}
			}
			BlockState block = level.getBlockState(cursor);
			if (block.is(BlockTags.FIRE)) {
				fireNow = true;
			} else if (block.is(Blocks.POWDER_SNOW) || block.is(Blocks.WATER_CAULDRON)) {
				waterNow = true;
			}
		}
	}

	/**
	 * Ends the tick: lava or fire lights the body (and keeps it lit, as it does a living mob standing in it); else water,
	 * rain on the body or powder snow puts it out. {@code (x, y, z)} is the body's middle, for the rain and the hiss.
	 */
	void end(Level level, double x, double y, double z) {
		if (fireNow) {
			if (!burning) {
				burning = true;
				caught++;
			}
			return;
		}
		if (!burning) {
			return;
		}
		cursor.set(Mth.floor(x), Mth.floor(y), Mth.floor(z));
		boolean rain = level.isRainingAt(cursor) || level.isRainingAt(cursor.move(0, 1, 0));
		if (waterNow || rain) {
			burning = false;
			everPutOut = true;
			putOut++;
			// The game's own hiss for a burning mob put out (Entity.playEntityOnFireExtinguishedSound).
			level.playLocalSound(x, y, z, SoundEvents.GENERIC_EXTINGUISH_FIRE, SoundSource.NEUTRAL, 0.7F,
					1.6F + (level.getRandom().nextFloat() - level.getRandom().nextFloat()) * 0.4F, false);
		}
	}
}
