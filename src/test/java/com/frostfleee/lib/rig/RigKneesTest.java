package com.frostfleee.lib.rig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostfleee.lib.physics.Body;
import com.frostfleee.lib.physics.Joint;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The rigs with knees and elbows (measured with Ragdoll Deaths' Knees and Elbows on), which a server builds corpses from
 * when that setting is on, and the reflexes measured with every rig.
 */
class RigKneesTest {
	private static final String LOWER = "/frostfleeelib_lower";

	@Test
	void humanoidsHaveKneesAndElbows() {
		for (String id : new String[] {"minecraft:zombie", "minecraft:skeleton", "minecraft:player", "minecraft:villager"}) {
			Rig plain = RigBook.find(id, false, false);
			Rig knees = RigBook.find(id, false, true);
			assertNotNull(knees, id);
			List<String> plainKeys = Arrays.stream(plain.parts()).map(Rig.Part::key).toList();
			int lower = 0;
			for (Rig.Part part : knees.parts()) {
				if (part.key().endsWith(LOWER)) {
					lower++;
					assertTrue(plainKeys.contains(part.key().substring(0, part.key().length() - LOWER.length())), id + ": " + part.key() + " is half of a limb the plain rig has");
				} else {
					assertTrue(plainKeys.contains(part.key()), id + ": " + part.key() + " is in the plain rig too");
				}
			}
			if (!id.equals("minecraft:villager")) {
				assertEquals(4, lower, id + ": both arms and both legs bend");
			}
			assertEquals(knees.parts().length - 1, knees.links().length, id + ": every part but the torso hangs from a joint");
			boolean hinged = false;
			for (Rig.Link link : knees.links()) {
				hinged |= link.type() == Joint.Type.HINGE && knees.parts()[link.b()].key().endsWith(LOWER);
			}
			assertTrue(hinged, id + ": the lower halves hang from hinges");
		}
	}

	@Test
	void aMobWhoseLimbsDoNotBendKeepsItsOwnRig() {
		// A cow's legs are not arms or legs to the builder: they never bend, and no rig with knees was kept for it.
		assertSame(RigBook.find("minecraft:cow", false), RigBook.find("minecraft:cow", false, true));
	}

	/**
	 * The waist gap (2026-12-01): a client that built a zombie's body with knees drew each upper leg where the server's
	 * whole leg was. The upper half's middle is well above the whole leg's: that offset was the gap.
	 */
	@Test
	void anUpperLegSitsHigherThanTheWholeLeg() {
		Rig plain = RigBook.find("minecraft:zombie", false, false);
		Rig knees = RigBook.find("minecraft:zombie", false, true);
		double whole = part(plain, "right_leg").pose()[1], upper = part(knees, "right_leg").pose()[1];
		assertTrue(upper - whole > 0.15, "upper half at " + upper + ", whole leg at " + whole);
	}

	@Test
	void aPlacedRigWithKneesHoldsTogether() {
		for (String id : new String[] {"minecraft:zombie", "minecraft:player"}) {
			Rig.Placed placed = RigBook.find(id, false, true).place(3.0, 70.0, -2.0, 45.0, 1.0, 70.0);
			for (Joint joint : placed.joints()) {
				assertTrue(joint.separation() < 0.05, id + ": a joint's two pins meet where the rig was measured");
			}
			double low = Double.MAX_VALUE;
			for (Body b : placed.bodies()) {
				low = Math.min(low, b.y - b.halfHeight());
			}
			assertEquals(70.0, low, 0.15, id + ": the feet are on the ground");
		}
	}

	@Test
	void reflexesAreMeasuredWithTheRigs() {
		for (boolean bends : new boolean[] {false, true}) {
			Rig zombie = RigBook.find("minecraft:zombie", false, bends);
			assertNotNull(zombie.reflexes(), "zombie reflexes, knees " + bends);
			assertNotNull(zombie.torsoRest());
			boolean arm = false, hinge = false;
			for (Rig.Reflex reflex : zombie.reflexes()) {
				assertTrue(reflex.link() >= 0 && reflex.link() < zombie.links().length);
				arm |= reflex.role().equals("ARM");
				hinge |= reflex.hinge();
			}
			assertTrue(arm, "an arm has a reflex");
			assertEquals(bends, hinge, "a knee or an elbow is in the list exactly when the rig has them");
		}
	}

	private static Rig.Part part(Rig rig, String key) {
		for (Rig.Part part : rig.parts()) {
			if (part.key().equals(key)) {
				return part;
			}
		}
		throw new AssertionError(rig.id() + " has no part " + key);
	}
}
