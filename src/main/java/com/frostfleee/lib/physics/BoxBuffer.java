package com.frostfleee.lib.physics;

/** A reusable list of fixed world boxes (block collision shapes) with their surface material. */
public final class BoxBuffer {
	static final int STRIDE = 8;

	double[] data = new double[STRIDE * 32];
	int count;

	public void clear() {
		count = 0;
	}

	public int size() {
		return count;
	}

	/**
	 * @param friction Coulomb friction of the surface (stone about 0.8, ice about 0.05)
	 * @param restitution bounciness, 0 for nearly everything, high for slime
	 */
	public void add(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
			double friction, double restitution) {
		// A box that carries straight on from the last one along X, with the same surface, just makes that one
		// longer: a floor of blocks becomes a few long strips. Fewer boxes to test, and no seams to catch on.
		if (count > 0) {
			int last = (count - 1) * STRIDE;
			if (data[last + 3] == minX && data[last + 1] == minY && data[last + 2] == minZ && data[last + 4] == maxY && data[last + 5] == maxZ
					&& data[last + 6] == friction && data[last + 7] == restitution) {
				data[last + 3] = maxX;
				return;
			}
		}
		int at = count * STRIDE;
		if (at == data.length) {
			data = java.util.Arrays.copyOf(data, data.length * 2);
		}
		data[at] = minX;
		data[at + 1] = minY;
		data[at + 2] = minZ;
		data[at + 3] = maxX;
		data[at + 4] = maxY;
		data[at + 5] = maxZ;
		data[at + 6] = friction;
		data[at + 7] = restitution;
		count++;
	}

	/**
	 * Joins boxes stacked straight on top of each other (the same X and Z extent, the same surface, one's top the
	 * other's bottom) into one tall box: a wall of blocks becomes a few tall slabs. The seam between two blocks of a
	 * wall is not a real edge, but a part pressed into the wall there was pushed by the upper block's bottom edge, down
	 * and away: the head of a zombie in a bubble column one block wide was held under the water by it (2026-12-03).
	 */
	public void joinStacks() {
		// The blocks are collected a layer at a time from the bottom (see BlockColliders), so the box on top of one comes
		// after it: one pass forward finds the whole stack. A joined box is marked (its top below its bottom) and dropped.
		for (int i = 0; i < count; i++) {
			int a = i * STRIDE;
			if (data[a + 4] < data[a + 1]) {
				continue;
			}
			for (int j = i + 1; j < count; j++) {
				int b = j * STRIDE;
				if (data[b + 1] == data[a + 4] && data[b + 4] >= data[b + 1] && data[b] == data[a] && data[b + 3] == data[a + 3] && data[b + 2] == data[a + 2]
						&& data[b + 5] == data[a + 5] && data[b + 6] == data[a + 6] && data[b + 7] == data[a + 7]) {
					data[a + 4] = data[b + 4];
					data[b + 4] = data[b + 1] - 1.0;
				}
			}
		}
		int kept = 0;
		for (int i = 0; i < count; i++) {
			if (data[i * STRIDE + 4] >= data[i * STRIDE + 1]) {
				if (kept != i) {
					System.arraycopy(data, i * STRIDE, data, kept * STRIDE, STRIDE);
				}
				kept++;
			}
		}
		count = kept;
	}
}
