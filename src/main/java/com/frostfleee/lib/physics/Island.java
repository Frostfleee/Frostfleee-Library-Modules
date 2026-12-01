package com.frostfleee.lib.physics;

/**
 * The bodies and joints of one ragdoll. It sleeps and wakes as a whole, and when its state goes bad (NaN, an
 * exploding solve) only this island is marked {@link #failed}, so the caller can fall back for that one body.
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
	final BoxBuffer statics = new BoxBuffer();
	// The region the cached world boxes cover and the world stamp they were fetched at.
	long boxStamp = Long.MIN_VALUE;
	double boxMinX, boxMinY, boxMinZ, boxMaxX, boxMaxY, boxMaxZ;

	public Island(Body[] bodies, Joint[] joints) {
		this.bodies = bodies;
		this.joints = joints;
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
		wake();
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
	}

	public double kineticEnergy() {
		double e = 0.0;
		for (Body b : bodies) {
			e += b.kineticEnergy();
		}
		return e;
	}

	boolean overlaps(Island o) {
		return minX <= o.maxX && maxX >= o.minX && minY <= o.maxY && maxY >= o.minY && minZ <= o.maxZ && maxZ >= o.minZ;
	}
}
