package com.frostfleee.lib.physics;

/**
 * The bodies and joints of one ragdoll. It sleeps and wakes as a whole, or, once parts came off, piece by piece (see
 * {@link #rest}), and when its state goes bad (NaN, an exploding solve) only this island is marked {@link #failed}, so
 * the caller can fall back for that one body.
 */
public final class Island {
	public final Body[] bodies;
	public final Joint[] joints;
	public boolean asleep;

	public boolean failed;
	/** Whether parts of this ragdoll that are not jointed to each other collide (arm against torso). */
	public boolean selfCollide = true;

	double quiet;
	double maxSpeed;
	double minX, minY, minZ, maxX, maxY, maxZ;
	/**
	 * The space the parts take up: one region round the whole body, or, once parts that came off lie well apart, one
	 * round each piece, so that nothing between a torso and the head carried away from it is looked at or woken.
	 */
	Region[] regions = {new Region()};
	private final Region whole = regions[0];
	private final Region[] pieces;
	/** Which parts are still joined: for each part, the lowest index among the parts joined to it; null when not worked out. */
	private int[] groups;
	/** For a body in pieces: how long each piece has lain still, in seconds, under the index of its first part. */
	final double[] still;

	/** A box round some parts, and the world's boxes near it as last fetched. */
	static final class Region {
		double minX, minY, minZ, maxX, maxY, maxZ;
		final BoxBuffer statics = new BoxBuffer();
		// The region the cached world boxes cover and the world stamp they were fetched at.
		long boxStamp = Long.MIN_VALUE;
		double boxMinX, boxMinY, boxMinZ, boxMaxX, boxMaxY, boxMaxZ;

		private void empty() {
			minX = minY = minZ = Double.MAX_VALUE;
			maxX = maxY = maxZ = -Double.MAX_VALUE;
		}

		private void include(double x0, double y0, double z0, double x1, double y1, double z1) {
			minX = Math.min(minX, x0);
			minY = Math.min(minY, y0);
			minZ = Math.min(minZ, z0);
			maxX = Math.max(maxX, x1);
			maxY = Math.max(maxY, y1);
			maxZ = Math.max(maxZ, z1);
		}

		/** About how many blocks are looked at to fetch the boxes round it. */
		private double blocks() {
			return (maxX - minX + 2.0) * (maxY - minY + 2.0) * (maxZ - minZ + 2.0);
		}

		boolean overlaps(Region o) {
			return minX <= o.maxX && maxX >= o.minX && minY <= o.maxY && maxY >= o.minY && minZ <= o.maxZ && maxZ >= o.minZ;
		}
	}

	public Island(Body[] bodies, Joint[] joints) {
		this.bodies = bodies;
		this.joints = joints;
		this.pieces = new Region[bodies.length];
		this.still = new double[bodies.length];
		int[] counts = new int[bodies.length];
		for (int i = 0; i < bodies.length; i++) {
			bodies[i].island = this;
			bodies[i].index = i;
		}
		for (Joint j : joints) {
			counts[j.a.index]++;
			counts[j.b.index]++;
		}
		for (int i = 0; i < bodies.length; i++) {
			bodies[i].linked = new int[counts[i]];
			counts[i] = 0;
		}
		for (Joint j : joints) {
			j.a.linked[counts[j.a.index]++] = j.b.index;
			j.b.linked[counts[j.b.index]++] = j.a.index;
		}
	}

	/**
	 * Lets parts whose boxes overlap right now stay that far inside each other. Called once, when the ragdoll is made:
	 * parts the model already draws inside each other (legs meeting at a body, a tail root inside a hip) would otherwise
	 * be shoved apart at once. They collide from the start, but only once they are further inside each other than they
	 * began; that allowance shrinks as they come apart and is gone once they no longer touch. (Letting them pass through
	 * each other until they came apart left a zombie's legs, which touch at the hips, free to sink into each other for
	 * good when it lay with its legs together.)
	 */
	public void ignoreOverlaps() {
		BoxCollision test = new BoxCollision();
		for (int i = 0; i < bodies.length; i++) {
			test.setA(bodies[i]);
			for (int j = i + 1; j < bodies.length; j++) {
				test.setB(bodies[j]);
				if (test.collide(-0.01)) {
					double inside = deepest(test);
					bodies[i].untilApart = append(bodies[i].untilApart, j);
					bodies[i].apartAllowance = appendAllowance(bodies[i].apartAllowance, inside);
					bodies[j].untilApart = append(bodies[j].untilApart, i);
					bodies[j].apartAllowance = appendAllowance(bodies[j].apartAllowance, inside);
				}
			}
		}
	}

	/** How far the two boxes of the last test are inside each other, at the deepest of its points (0 if not at all). */
	static double deepest(BoxCollision test) {
		double inside = 0.0;
		for (int k = 0; k < test.count; k++) {
			inside = Math.max(inside, -test.depth[k]);
		}
		return inside;
	}

	/** Whether parts i and j started inside each other and have not yet come apart (see ignoreOverlaps). */
	static boolean waitingApart(Body a, int j) {
		return allowanceIndex(a, j) >= 0;
	}

	private static int allowanceIndex(Body a, int j) {
		for (int k = 0; k < a.untilApart.length; k++) {
			if (a.untilApart[k] == j) {
				return k;
			}
		}
		return -1;
	}

	/** How far part j may still be inside part a (see ignoreOverlaps). */
	static double allowance(Body a, int j) {
		int k = allowanceIndex(a, j);
		return k < 0 ? 0.0 : a.apartAllowance[k];
	}

	/** Parts i and j are now this far inside each other: the allowance never grows back past it. */
	static void shrinkAllowance(Body a, int i, Body b, int j, double inside) {
		int ka = allowanceIndex(a, j), kb = allowanceIndex(b, i);
		if (ka >= 0) {
			a.apartAllowance[ka] = Math.min(a.apartAllowance[ka], inside);
		}
		if (kb >= 0) {
			b.apartAllowance[kb] = Math.min(b.apartAllowance[kb], inside);
		}
	}

	/** Parts i and j have come apart: from now on they collide like any other two parts. */
	static void apart(Body a, int i, Body b, int j) {
		int ka = allowanceIndex(a, j), kb = allowanceIndex(b, i);
		if (ka >= 0) {
			a.apartAllowance = removeAt(a.apartAllowance, ka);
		}
		if (kb >= 0) {
			b.apartAllowance = removeAt(b.apartAllowance, kb);
		}
		a.untilApart = remove(a.untilApart, j);
		b.untilApart = remove(b.untilApart, i);
	}

	private static double[] appendAllowance(double[] list, double value) {
		double[] longer = java.util.Arrays.copyOf(list, list.length + 1);
		longer[list.length] = value;
		return longer;
	}

	private static double[] removeAt(double[] list, int index) {
		double[] out = new double[list.length - 1];
		System.arraycopy(list, 0, out, 0, index);
		System.arraycopy(list, index + 1, out, index, list.length - index - 1);
		return out;
	}

	private static int[] remove(int[] list, int value) {
		int n = 0;
		int[] out = new int[list.length];
		for (int v : list) {
			if (v != value) {
				out[n++] = v;
			}
		}
		return java.util.Arrays.copyOf(out, n);
	}

	private static int[] append(int[] list, int value) {
		for (int v : list) {
			if (v == value) {
				return list;
			}
		}
		int[] longer = java.util.Arrays.copyOf(list, list.length + 1);
		longer[list.length] = value;
		return longer;
	}

	/**
	 * Breaks a joint for good: the two parts come apart, and from now on they collide with each other like any
	 * other two parts.
	 */
	public void release(Joint joint) {
		joint.broken = true;
		joint.a.linked = without(joint.a.linked, joint.b.index);
		joint.b.linked = without(joint.b.linked, joint.a.index);
		groups = null;
		wake();
	}

	/** Puts a released joint back: only for a body that follows the server's, where that joint still holds. */
	public void join(Joint joint) {
		if (!joint.broken) {
			return;
		}
		joint.broken = false;
		joint.a.linked = append(joint.a.linked, joint.b.index);
		joint.b.linked = append(joint.b.linked, joint.a.index);
		groups = null;
	}

	/**
	 * Which parts are still joined to each other, through joints part to part: for each part, the lowest index among the
	 * parts of its piece. A whole body is one piece (all 0); a part that came off is a piece of its own. Not to be changed.
	 */
	public int[] groups() {
		int[] known = groups;
		if (known == null) {
			known = new int[bodies.length];
			java.util.Arrays.fill(known, -1);
			for (int i = 0; i < bodies.length; i++) {
				if (known[i] < 0) {
					boolean[] joined = Hold.joined(bodies, i);
					for (int k = i; k < bodies.length; k++) {
						if (joined[k]) {
							known[k] = i;
						}
					}
				}
			}
			groups = known;
		}
		return known;
	}

	/** Whether the body is in more than one piece: some part came off. */
	public boolean apart() {
		for (int group : groups()) {
			if (group != 0) {
				return true;
			}
		}
		return false;
	}

	/** The piece with this part vanishes on its own (see {@link Body#gone}); the rest of the body stays as it is. */
	public void vanish(int part) {
		boolean[] joined = Hold.joined(bodies, part);
		for (int i = 0; i < bodies.length; i++) {
			if (joined[i]) {
				Body b = bodies[i];
				b.gone = true;
				b.vx = b.vy = b.vz = b.wx = b.wy = b.wz = 0.0;
				b.heldWeight = 1.0;
				b.gripped = false;
			}
		}
		for (Joint joint : joints) {
			// Nothing is left for these to hold together.
			if (!joint.broken && joint.a.gone && joint.b.gone) {
				release(joint);
			}
		}
		wake();
	}

	/** Whether every part has vanished. */
	public boolean allGone() {
		for (Body b : bodies) {
			if (!b.gone) {
				return false;
			}
		}
		return true;
	}

	/** Works out {@link #regions} from the parts' bounds: called at each step once those are known. */
	void measure() {
		whole.minX = minX;
		whole.minY = minY;
		whole.minZ = minZ;
		whole.maxX = maxX;
		whole.maxY = maxY;
		whole.maxZ = maxZ;
		if (!apart()) {
			choose(false, 1);
			return;
		}
		int[] group = groups();
		int count = 0;
		for (int i = 0; i < bodies.length; i++) {
			Body b = bodies[i];
			if (b.gone) {
				continue;
			}
			if (group[i] == i) {
				if (pieces[i] == null) {
					pieces[i] = new Region();
				}
				pieces[i].empty();
				count++;
			}
			pieces[group[i]].include(b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ);
		}
		double apart = 0.0;
		for (int i = 0; i < bodies.length; i++) {
			if (group[i] == i && !bodies[i].gone) {
				apart += pieces[i].blocks();
			}
		}
		// Pieces lying in a heap share one region, as before they came apart: fetching one is cheaper than one each.
		choose(count > 1 && whole.blocks() > SPREAD * apart, count);
	}

	/** The pieces get a region each once one round all of them would be this many times as big. */
	private static final double SPREAD = 1.5;

	private void choose(boolean each, int count) {
		if (!each) {
			if (regions.length != 1 || regions[0] != whole) {
				regions = new Region[] {whole};
			}
			return;
		}
		if (regions.length != count || regions[0] == whole) {
			regions = new Region[count];
		}
		int n = 0;
		for (int i = 0; i < bodies.length; i++) {
			if (groups[i] == i && !bodies[i].gone) {
				regions[n++] = pieces[i];
			}
		}
	}

	/** The region this part lies in. */
	Region regionOf(int part) {
		return regions[0] == whole ? whole : pieces[groups()[part]];
	}

	private static int[] without(int[] list, int value) {
		int at = -1;
		for (int i = 0; i < list.length; i++) {
			if (list[i] == value) {
				at = i;
			}
		}
		if (at < 0) {
			return list;
		}
		int[] shorter = new int[list.length - 1];
		System.arraycopy(list, 0, shorter, 0, at);
		System.arraycopy(list, at + 1, shorter, at, shorter.length - at);
		return shorter;
	}

	public void wake() {
		asleep = false;
		quiet = 0.0;
		java.util.Arrays.fill(still, 0.0);
	}

	/**
	 * Wakes the piece with this part and no other: the rest of a body that came apart goes on lying where it lies. The
	 * same as {@link #wake()} for a body in one piece.
	 */
	public void wake(int part) {
		asleep = false;
		quiet = 0.0;
		still[groups()[part]] = 0.0;
	}

	/**
	 * Works out which pieces of a body that came apart lie still on their own (see {@link Body#resting}): those that have
	 * not moved for a while and that no moving piece touches, so that a pile of them still holds together. Before this a
	 * body slept only as a whole, and while a player held one bone every other bone was kept awake: a thin one standing on
	 * its end crept and turned for as long as that lasted. Called at each step, with the parts' bounds known.
	 *
	 * @param others the other ragdolls a piece may be lying against, or null when ragdolls do not touch each other
	 */
	void rest(double delay, java.util.List<Island> others) {
		if (!apart()) {
			for (Body b : bodies) {
				b.resting = false;
			}
			return;
		}
		int[] group = groups();
		for (int i = 0; i < bodies.length; i++) {
			Body b = bodies[i];
			if (b.gripped || b.heldWeight != 1.0 || b.driveWeight != 1.0) {
				still[group[i]] = 0.0;
			}
		}
		boolean[] moving = new boolean[bodies.length];
		for (int i = 0; i < bodies.length; i++) {
			// What lies in water or lava only rests with the whole body, as before: the water carries it, and lava takes it.
			if (still[group[i]] < delay || !bodies[i].gone && bodies[i].inFluid()) {
				moving[group[i]] = true;
			}
		}
		if (others != null) {
			for (Island other : others) {
				if (other == this || other.asleep || other.failed || !overlaps(other)) {
					continue;
				}
				for (int i = 0; i < bodies.length; i++) {
					if (!moving[group[i]] && other.movingAgainst(bodies[i], delay)) {
						moving[group[i]] = true;
					}
				}
			}
		}
		for (boolean spread = true; spread;) {
			spread = false;
			for (int i = 0; i < bodies.length; i++) {
				if (!moving[group[i]] || bodies[i].gone) {
					continue;
				}
				for (int k = 0; k < bodies.length; k++) {
					if (!moving[group[k]] && !bodies[k].gone && bodies[i].overlaps(bodies[k])) {
						moving[group[k]] = true;
						spread = true;
					}
				}
			}
		}
		for (int i = 0; i < bodies.length; i++) {
			Body b = bodies[i];
			if (moving[group[i]] || b.gone) {
				b.resting = false;
				continue;
			}
			if (!b.resting) {
				b.resting = true;
				b.restSolid = Double.NaN;
			}
			b.vx = b.vy = b.vz = b.wx = b.wy = b.wz = 0.0;
			b.im = b.iix = b.iiy = b.iiz = 0.0;
			b.refresh();
			// Its bounds as it lies still, the same at every step: what is round it is judged by them.
			b.updateBounds(0.0);
		}
	}

	/** Whether a part of this ragdoll that has not come to rest touches that body. */
	private boolean movingAgainst(Body other, double delay) {
		if (other.gone) {
			return false;
		}
		boolean apart = apart();
		for (int i = 0; i < bodies.length; i++) {
			if (!bodies[i].gone && (!apart || still[groups[i]] < delay) && bodies[i].overlaps(other)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Wakes whatever of this sleeping ragdoll the moving one reaches. Of two bodies in pieces only the pieces that meet
	 * count: a piece lying against this one does not wake it because another, far off, is being carried about.
	 */
	boolean wokenBy(Island mover, double speed) {
		if (mover.maxSpeed <= speed || !mover.overlaps(this)) {
			return false;
		}
		if (!mover.apart() && !apart()) {
			wake();
			return true;
		}
		boolean woken = false;
		for (Body b : mover.bodies) {
			if (b.gone || mover.apart() && b.speed() <= speed) {
				continue;
			}
			for (Body mine : bodies) {
				if (!mine.gone && b.overlaps(mine)) {
					wake(mine.index);
					woken = true;
				}
			}
		}
		return woken;
	}

	public double kineticEnergy() {
		double e = 0.0;
		for (Body b : bodies) {
			e += b.kineticEnergy();
		}
		return e;
	}

	boolean overlaps(Island o) {
		if (!(minX <= o.maxX && maxX >= o.minX && minY <= o.maxY && maxY >= o.minY && minZ <= o.maxZ && maxZ >= o.minZ)) {
			return false;
		}
		if (regions.length == 1 && o.regions.length == 1) {
			return true;
		}
		for (Region mine : regions) {
			for (Region other : o.regions) {
				if (mine.overlaps(other)) {
					return true;
				}
			}
		}
		return false;
	}
}
