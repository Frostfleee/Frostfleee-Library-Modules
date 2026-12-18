package com.frostfleee.lib.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostfleee.lib.physics.Body;
import com.frostfleee.lib.physics.Joint;
import com.frostfleee.lib.rig.Rig;
import com.frostfleee.lib.rig.RigBook;
import java.util.Arrays;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

/**
 * A mob that dies while limp: its corpse starts where the limp body lies, even when the corpse has knees and elbows and
 * the limp body had whole limbs (see ServerRagdolls.continueFrom).
 */
class CarryOverTest {
	@Test
	void aCorpseWithKneesStartsWhereTheLimpBodyLies() {
		Rig plain = RigBook.find("minecraft:zombie", false, false), knees = RigBook.find("minecraft:zombie", false, true);
		Body[] limpRest = plain.place(0.0, 64.0, 0.0, 30.0, 1.0, 70.0).bodies();
		Rig.Placed corpse = knees.place(0.0, 64.0, 0.0, 30.0, 1.0, 70.0);
		// The limp body lies on its back two blocks away: every part turned 90 degrees about X round the feet, and moved.
		Quaterniond lie = new Quaterniond().rotateX(-Math.PI / 2.0);
		float[] pose = new float[limpRest.length * 7];
		for (int i = 0; i < limpRest.length; i++) {
			Body b = limpRest[i];
			Vector3d at = lie.transform(new Vector3d(b.x, b.y - 64.0, b.z)).add(2.0, 64.2, 1.0);
			Quaterniond q = new Quaterniond(lie).mul(new Quaterniond(b.qx, b.qy, b.qz, b.qw));
			System.arraycopy(new float[] {(float) at.x, (float) at.y, (float) at.z, (float) q.x, (float) q.y, (float) q.z, (float) q.w}, 0, pose, i * 7, 7);
		}
		String[] plainKeys = Arrays.stream(plain.parts()).map(Rig.Part::key).toArray(String[]::new);
		String[] kneeKeys = Arrays.stream(knees.parts()).map(Rig.Part::key).toArray(String[]::new);
		ServerRagdolls.carry(limpRest, plainKeys, pose, kneeKeys, corpse.bodies());
		for (Joint joint : corpse.joints()) {
			assertTrue(joint.separation() < 0.05, "every joint of the corpse still meets: " + joint.separation());
		}
		// The torso is exactly where the limp torso lies, and the body lies flat (no part far above the torso).
		Body torso = corpse.bodies()[0];
		assertEquals(pose[0], torso.x, 1.0e-4);
		assertEquals(pose[1], torso.y, 1.0e-4);
		assertEquals(pose[2], torso.z, 1.0e-4);
		for (Body b : corpse.bodies()) {
			assertTrue(Math.abs(b.y - torso.y) < 0.8, "lying flat: a part at height " + (b.y - torso.y) + " from the torso");
		}
	}

	/** A saved corpse is made again with knees and elbows exactly when it had them (see ServerRagdolls.startAgain). */
	@Test
	void aSavedCorpseKeepsItsKnees() {
		for (boolean knees : new boolean[] {true, false}) {
			String[] keys = Arrays.stream(RigBook.find("minecraft:player", false, knees).parts()).map(Rig.Part::key).toArray(String[]::new);
			assertEquals(knees, ServerRagdolls.hadKnees(keys));
		}
	}

	/** A saved corpse with knees and elbows, each part somewhere of its own (it came apart): each is back where it lay. */
	@Test
	void aSavedCorpseWithKneesIsBackPartForPart() {
		Rig knees = RigBook.find("minecraft:zombie", false, true);
		Body[] corpse = knees.place(5.0, 70.0, 5.0, 0.0, 1.0, 70.0).bodies();
		String[] keys = Arrays.stream(knees.parts()).map(Rig.Part::key).toArray(String[]::new);
		Body[] rest = ServerRagdolls.earlierRig("minecraft:zombie", false, keys).place(5.0, 70.0, 5.0, 0.0, 1.0, 70.0).bodies();
		float[] pose = new float[corpse.length * 7];
		for (int i = 0; i < corpse.length; i++) {
			Body b = corpse[i];
			System.arraycopy(new float[] {(float) b.x + 3.0F * i, (float) b.y + 1.0F, (float) b.z - 2.0F * i, (float) b.qx, (float) b.qy, (float) b.qz, (float) b.qw}, 0, pose,
					i * 7, 7);
		}
		ServerRagdolls.carry(rest, keys, pose, keys, corpse);
		for (int i = 0; i < corpse.length; i++) {
			assertEquals(pose[i * 7], corpse[i].x, 1.0e-4, keys[i]);
			assertEquals(pose[i * 7 + 1], corpse[i].y, 1.0e-4, keys[i]);
			assertEquals(pose[i * 7 + 2], corpse[i].z, 1.0e-4, keys[i]);
		}
	}

	@Test
	void theSameRigIsCopiedPartForPart() {
		Rig plain = RigBook.find("minecraft:cow", false);
		Body[] rest = plain.place(5.0, 70.0, 5.0, 0.0, 1.0, 500.0).bodies();
		Body[] corpse = plain.place(5.0, 70.0, 5.0, 0.0, 1.0, 500.0).bodies();
		float[] pose = new float[rest.length * 7];
		for (int i = 0; i < rest.length; i++) {
			Body b = rest[i];
			System.arraycopy(new float[] {(float) b.x + 1.0F, (float) b.y, (float) b.z - 2.0F, (float) b.qx, (float) b.qy, (float) b.qz, (float) b.qw}, 0, pose, i * 7, 7);
		}
		String[] keys = Arrays.stream(plain.parts()).map(Rig.Part::key).toArray(String[]::new);
		ServerRagdolls.carry(rest, keys, pose, keys, corpse);
		for (int i = 0; i < corpse.length; i++) {
			assertEquals(pose[i * 7], corpse[i].x, 1.0e-4);
			assertEquals(pose[i * 7 + 2], corpse[i].z, 1.0e-4);
		}
	}
}
