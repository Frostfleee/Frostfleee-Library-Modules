package com.frostfleee.lib.world;

import com.frostfleee.lib.physics.Body;
import com.frostfleee.lib.physics.Island;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;

/**
 * Pistons push bodies: a block a piston is moving (or the piston's head) carries every part of a body it moves into,
 * at the piston's speed, the way it carries mobs and items. Without this the moving block only squeezes the part out
 * slowly, as a block that appeared inside it would, and the piston passes through the body.
 */
public final class Pistons {
	/** A piston moves its block one block in two ticks: ten blocks a second. A part is moved a little faster. */
	private static final double SPEED = 11.0;
	/** How close ahead of the moving block a part must be to be carried, in blocks. */
	private static final double AHEAD = 0.3;

	/** For the self-test's log: how many times a part was carried by a moving block. */
	public static int driven;
	/**
	 * For the self-test's log: what each push did (a move caught under way and how far along, or one missed and how far
	 * the body was moved out in front of it). The self-test reads and clears it; it stops growing at 2000 characters.
	 */
	public static final StringBuilder TRACE = new StringBuilder();

	private static void trace(String what) {
		if (TRACE.length() < 2000) {
			TRACE.append(what).append("; ");
		}
	}

	private Pistons() {
	}

	/** A block a piston started to move on this client, and which way. */
	private record Move(Level level, PistonMovingBlockEntity block, BlockPos pos, Direction way) {
	}

	/** The moves that started since the last tick, and those of them that were over before the physics saw them. */
	private static final java.util.List<Move> STARTED = new java.util.ArrayList<>(), MISSED = new java.util.ArrayList<>();

	/** A piston starts to move a block on this client; called on the game's own thread. */
	public static void started(Level level, PistonMovingBlockEntity block) {
		if (STARTED.size() < 1024) {
			STARTED.add(new Move(level, block, block.getBlockPos().immutable(), block.getMovementDirection()));
		}
	}

	/**
	 * Once a client tick, before any body is pushed: a move that started since the last tick and is already over (the
	 * game hitched, and its start and its end came together) is still given to the bodies, for this one tick. A move that
	 * is under way is found by {@link #push} as usual.
	 */
	public static void beginTick() {
		MISSED.clear();
		for (Move move : STARTED) {
			if (move.level.getBlockEntity(move.pos) != move.block || move.block.getProgress(1.0F) >= 1.0F) {
				MISSED.add(move);
			}
		}
		STARTED.clear();
	}

	/**
	 * Carries the body's parts along with any block a piston is moving into them.
	 *
	 * @return whether a part was carried (the body is woken then)
	 */
	public static boolean push(Level level, Island island) {
		Body[] bodies = island.bodies;
		com.frostfleee.lib.physics.Drive.clear(bodies);
		double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
		double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
		for (Body b : bodies) {
			double r = radius(b);
			minX = Math.min(minX, b.x - r);
			minY = Math.min(minY, b.y - r);
			minZ = Math.min(minZ, b.z - r);
			maxX = Math.max(maxX, b.x + r);
			maxY = Math.max(maxY, b.y + r);
			maxZ = Math.max(maxZ, b.z + r);
		}
		boolean pushed = false;
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		// A block that moves into the body's space is at most a block away from it now.
		for (int x = (int) Math.floor(minX) - 1; x <= (int) Math.floor(maxX) + 1; x++) {
			for (int y = (int) Math.floor(minY) - 1; y <= (int) Math.floor(maxY) + 1; y++) {
				for (int z = (int) Math.floor(minZ) - 1; z <= (int) Math.floor(maxZ) + 1; z++) {
					BlockEntity entity = level.getBlockEntity(at.set(x, y, z));
					if (entity instanceof PistonMovingBlockEntity moving) {
						pushed |= carry(moving, x, y, z, bodies);
					}
				}
			}
		}
		for (Move move : MISSED) {
			BlockPos p = move.pos;
			if (move.level == level && p.getX() >= minX - 2 && p.getX() <= maxX + 1 && p.getY() >= minY - 2 && p.getY() <= maxY + 1
					&& p.getZ() >= minZ - 2 && p.getZ() <= maxZ + 1) {
				// The block is already where it stops, perhaps with a part inside it, where it would only be held: the body
				// is first moved out in front of it, as the piston would have, and then sent on.
				moveOut(level, move.way, p, bodies);
				pushed |= sweep(move.way, 0.0, p.getX(), p.getY(), p.getZ(), bodies);
			}
		}
		if (pushed && island.asleep) {
			island.wake();
		}
		return pushed;
	}

	/** Moves the whole body the way the block went, until no part of it that the block reached is inside it; not into other blocks. */
	private static void moveOut(Level level, Direction way, BlockPos pos, Body[] bodies) {
		double dx = way.getStepX(), dy = way.getStepY(), dz = way.getStepZ();
		// Where the block's front face is along the way it went.
		double front = (pos.getX() + 0.5) * dx + (pos.getY() + 0.5) * dy + (pos.getZ() + 0.5) * dz + 0.5;
		double need = 0.0;
		for (Body b : bodies) {
			double r = radius(b);
			if (b.x > pos.getX() - r && b.x < pos.getX() + 1 + r && b.y > pos.getY() - r && b.y < pos.getY() + 1 + r
					&& b.z > pos.getZ() - r && b.z < pos.getZ() + 1 + r) {
				need = Math.max(need, front + r - (b.x * dx + b.y * dy + b.z * dz));
			}
		}
		need = Math.min(need, 1.5);
		double wanted = need;
		// In short steps, stopping before any part's middle would enter a block. The block that moved is no obstacle, for
		// any part: a piston's head is a thin plate with a gap behind it, and a part in that gap has to come out through the
		// plate. It was once left out only for parts whose middle was in it, and a part 0.02 outside it, whose probe reached
		// the plate, stopped the whole body before it moved at all (gates of 2026-12-01 and -02: "moved out 0.00").
		for (double step = Math.min(0.1, need); need > 1.0e-6; need -= step, step = Math.min(0.1, need)) {
			for (int k = 0; k < bodies.length; k++) {
				Body b = bodies[k];
				double x = b.x + dx * step, y = b.y + dy * step, z = b.z + dz * step;
				if (blocked(level, x, y, z, pos) && !blocked(level, b.x, b.y, b.z, pos)) {
					trace(String.format(java.util.Locale.ROOT, "missed %s %s: moved out %.2f of %.2f, stopped by part %d at %.2f %.2f %.2f", pos.toShortString(), way,
							wanted - need, wanted, k, b.x, b.y, b.z));
					return;
				}
			}
			for (Body b : bodies) {
				b.x += dx * step;
				b.y += dy * step;
				b.z += dz * step;
			}
		}
		trace(String.format(java.util.Locale.ROOT, "missed %s %s: moved out %.2f", pos.toShortString(), way, wanted));
	}

	/** Whether a small box round this point is in a block's shape, the block at {@code ignored} left out. */
	private static boolean blocked(Level level, double x, double y, double z, BlockPos ignored) {
		net.minecraft.world.phys.AABB probe = new net.minecraft.world.phys.AABB(x - 0.05, y - 0.05, z - 0.05, x + 0.05, y + 0.05, z + 0.05);
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		for (int bx = (int) Math.floor(probe.minX); bx <= (int) Math.floor(probe.maxX); bx++) {
			for (int by = (int) Math.floor(probe.minY); by <= (int) Math.floor(probe.maxY); by++) {
				for (int bz = (int) Math.floor(probe.minZ); bz <= (int) Math.floor(probe.maxZ); bz++) {
					if (bx == ignored.getX() && by == ignored.getY() && bz == ignored.getZ()) {
						continue;
					}
					at.set(bx, by, bz);
					for (net.minecraft.world.phys.AABB box : level.getBlockState(at).getCollisionShape(level, at).toAabbs()) {
						if (box.move(bx, by, bz).intersects(probe)) {
							return true;
						}
					}
				}
			}
		}
		return false;
	}

	private static boolean carry(PistonMovingBlockEntity moving, int x, int y, int z, Body[] bodies) {
		Direction way = moving.getMovementDirection();
		float progress = moving.getProgress(1.0F);
		if (progress >= 1.0F) {
			return false;
		}
		boolean pushed = sweep(way, progress, x, y, z, bodies);
		trace(String.format(java.util.Locale.ROOT, "under way %d %d %d %s at %.2f, carried %s", x, y, z, way, progress, pushed));
		return pushed;
	}

	private static boolean sweep(Direction way, double progress, int x, int y, int z, Body[] bodies) {
		// The block entity sits where the block ends up; the block itself is still behind that by what is left to go.
		double dx = way.getStepX(), dy = way.getStepY(), dz = way.getStepZ();
		double back = progress - 1.0;
		// The space the block sweeps from where it is now to where it stops (x, y, z), reaching a little ahead the way
		// it moves. Only where it is now was checked before, once a tick: a part just in front of where the block
		// stops was often never reached, and the piston passed it by.
		double fromX = Math.min(x, x + dx * back), toX = Math.max(x, x + dx * back) + 1.0;
		double fromY = Math.min(y, y + dy * back), toY = Math.max(y, y + dy * back) + 1.0;
		double fromZ = Math.min(z, z + dz * back), toZ = Math.max(z, z + dz * back) + 1.0;
		boolean pushed = false;
		for (Body b : bodies) {
			double r = radius(b);
			double lowX = fromX - r + Math.min(0.0, dx * AHEAD), highX = toX + r + Math.max(0.0, dx * AHEAD);
			double lowY = fromY - r + Math.min(0.0, dy * AHEAD), highY = toY + r + Math.max(0.0, dy * AHEAD);
			double lowZ = fromZ - r + Math.min(0.0, dz * AHEAD), highZ = toZ + r + Math.max(0.0, dz * AHEAD);
			if (b.x < lowX || b.x > highX || b.y < lowY || b.y > highY || b.z < lowZ || b.z > highZ) {
				continue;
			}
			if (com.frostfleee.lib.physics.Drive.drive(bodies, b, dx, dy, dz, SPEED)) {
				pushed = true;
				driven++;
			}
		}
		return pushed;
	}

	/** A part as a ball about the size of its box. */
	private static double radius(Body b) {
		return Math.max(b.hx, Math.max(b.hy, b.hz));
	}
}
