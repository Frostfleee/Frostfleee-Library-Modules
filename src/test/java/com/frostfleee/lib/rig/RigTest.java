package com.frostfleee.lib.rig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostfleee.lib.physics.Body;
import com.frostfleee.lib.physics.Joint;
import org.junit.jupiter.api.Test;

/** The rigs in the jar, and a rig placed in the world where its mob stands. */
class RigTest {
	@Test
	void theJarHasRigsForCommonMobs() {
		for (String id : new String[] {"minecraft:zombie", "minecraft:cow", "minecraft:spider", "minecraft:skeleton", "minecraft:villager", "minecraft:mannequin"}) {
			Rig rig = RigBook.find(id, false);
			assertNotNull(rig, id);
			assertTrue(rig.parts().length >= 1, id);
			assertEquals(rig.parts().length - 1, rig.links().length, id + ": every part but the torso hangs from a joint");
		}
		assertNotNull(RigBook.find("minecraft:player", false), "a player uses the mannequin's rig");
		assertNotNull(RigBook.find("minecraft:zombie", true), "a baby without a rig of its own uses the adult's");
	}

	@Test
	void aPlacedZombieStandsWhereItsFeetAre() {
		Rig rig = RigBook.find("minecraft:zombie", false);
		Rig.Placed placed = rig.place(10.0, 64.0, -5.0, 0.0, 1.0, 70.0);
		double low = Double.MAX_VALUE, high = -Double.MAX_VALUE, mass = 0.0;
		for (Body b : placed.bodies()) {
			low = Math.min(low, b.y - b.halfHeight());
			high = Math.max(high, b.y + b.halfHeight());
			assertTrue(Math.abs(b.x - 10.0) < 1.0 && Math.abs(b.z + 5.0) < 1.0, "every part is near the mob");
			mass += b.mass;
		}
		assertEquals(64.0, low, 0.15, "the lowest part reaches the feet");
		assertEquals(rig.height() + 64.0, high, 0.35, "the highest part reaches the top of the head");
		assertEquals(70.0, mass, 0.5);
		for (Joint joint : placed.joints()) {
			assertTrue(joint.separation() < 0.05, "a joint's two pins meet where the rig was measured");
		}
	}

	@Test
	void turningAndScalingKeepTheShape() {
		Rig rig = RigBook.find("minecraft:cow", false);
		Rig.Placed facing = rig.place(0.0, 0.0, 0.0, 90.0, 2.0, 100.0);
		for (Joint joint : facing.joints()) {
			assertTrue(joint.separation() < 0.1, "joints stay together on a turned, doubled cow");
		}
		for (Body b : facing.bodies()) {
			assertFalse(Double.isNaN(b.x + b.y + b.z + b.qx + b.qy + b.qz + b.qw));
		}
	}

	@Test
	void aMobWithoutARigIsOneBox() {
		Rig rig = Rig.box("othermod:blob", 1.0, 2.0);
		Rig.Placed placed = rig.place(0.0, 0.0, 0.0, 0.0, 1.0, 50.0);
		assertEquals(1, placed.bodies().length);
		assertEquals(1.0, placed.bodies()[0].y, 1.0e-9);
	}

	@Test
	void everyRigIsMeasuredAtItsStandingSize() {
		// A rig's size is the mob's standing box, which bodies are scaled by. The mannequin's was once read while dying
		// (0.2 blocks for players and mannequins), and limp players' bodies came out three times too big.
		for (Rig rig : RigBook.all().values()) {
			double torsoY = rig.parts()[0].pose()[1];
			assertTrue(torsoY < rig.height(), rig.id() + ": the torso (at " + torsoY + ") is above the measured height " + rig.height());
			assertTrue(rig.width() > 0.2 || rig.id().endsWith("#baby"), rig.id() + ": measured " + rig.width() + " wide");
		}
		Rig player = RigBook.find("minecraft:player", false);
		assertEquals(0.6, player.width(), 1.0e-6, "a player's body is built at a player's width");
	}
}
