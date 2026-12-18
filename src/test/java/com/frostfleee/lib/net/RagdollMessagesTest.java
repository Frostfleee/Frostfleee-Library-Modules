package com.frostfleee.lib.net;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.DataInputStream;
import java.io.IOException;
import org.junit.jupiter.api.Test;

/** What the server writes about bodies, the client reads back the same. */
class RagdollMessagesTest {
	@Test
	void startReadsBack() throws IOException {
		float[] pose = {1.5F, 64.25F, -3.0F, 0.0F, 0.70710677F, 0.0F, 0.70710677F, -2.0F, 65.0F, 4.0F, 0.5F, 0.5F, 0.5F, 0.5F};
		DataInputStream in = RagdollMessages.read(RagdollMessages.start(42, true, new String[] {"body", "left_leg/frostfleeelib_lower"}, pose));
		assertEquals(RagdollMessages.START, in.readByte());
		assertEquals(42, in.readInt());
		assertTrue(in.readBoolean());
		assertArrayEquals(new String[] {"body", "left_leg/frostfleeelib_lower"}, RagdollMessages.readKeys(in));
		float[] read = RagdollMessages.readPose(in);
		assertEquals(pose.length, read.length);
		for (int i = 0; i < pose.length; i++) {
			// Positions exactly, rotations to the 1/32767 they are sent with.
			assertEquals(pose[i], read[i], i % 7 < 3 ? 0.0 : 1.0e-4, "number " + i);
		}
	}

	@Test
	void posesOfSeveralBodiesReadBack() throws IOException {
		float[][] poses = {{1, 2, 3, 0, 0, 0, 1}, {4, 5, 6, 0, 1, 0, 0, 7, 8, 9, 1, 0, 0, 0}};
		DataInputStream in = RagdollMessages.read(RagdollMessages.poses(new int[] {7, 9}, poses));
		assertEquals(RagdollMessages.POSES, in.readByte());
		assertEquals(2, in.readUnsignedShort());
		assertEquals(7, in.readInt());
		assertEquals(7, RagdollMessages.readPose(in).length);
		assertEquals(9, in.readInt());
		assertEquals(14, RagdollMessages.readPose(in).length);
	}

	@Test
	void playerMessagesReadBack() throws IOException {
		DataInputStream hello = RagdollMessages.read(RagdollMessages.hello());
		assertEquals(RagdollMessages.HELLO, hello.readByte());
		assertEquals(RagdollMessages.VERSION, hello.readInt());
		DataInputStream grab = RagdollMessages.read(RagdollMessages.grab(5, 3, 2.5F));
		assertEquals(RagdollMessages.GRAB, grab.readByte());
		assertEquals(5, grab.readInt());
		assertEquals(3, grab.readUnsignedShort());
		assertEquals(2.5F, grab.readFloat());
		assertEquals(RagdollMessages.TOGGLE, RagdollMessages.read(RagdollMessages.toggle()).readByte());
		assertEquals(RagdollMessages.DROP, RagdollMessages.read(RagdollMessages.drop()).readByte());
		DataInputStream cut = RagdollMessages.read(RagdollMessages.cut(12, new int[] {1, 2, 4}));
		assertEquals(RagdollMessages.CUT, cut.readByte());
		assertEquals(12, cut.readInt());
		assertEquals(3, cut.readUnsignedShort());
		assertEquals(1, cut.readUnsignedShort());
		assertEquals(2, cut.readUnsignedShort());
		assertEquals(4, cut.readUnsignedShort());
		DataInputStream end = RagdollMessages.read(RagdollMessages.end(11));
		assertEquals(RagdollMessages.END, end.readByte());
		assertEquals(11, end.readInt());
	}

	@Test
	void whichPartsAreJoinedAndWhoHoldsEachComesThrough() throws Exception {
		DataInputStream apart = RagdollMessages.read(RagdollMessages.apart(12, new int[] {0, 1, 1, RagdollMessages.GONE}));
		assertEquals(RagdollMessages.APART, apart.readByte());
		assertEquals(12, apart.readInt());
		assertArrayEquals(new int[] {0, 1, 1, RagdollMessages.GONE}, RagdollMessages.readApart(apart));
		DataInputStream held = RagdollMessages.read(RagdollMessages.held(12, 7, new int[] {-1, 7, 9}));
		assertEquals(RagdollMessages.HELD, held.readByte());
		assertEquals(12, held.readInt());
		assertEquals(7, held.readInt());
		assertArrayEquals(new int[] {-1, 7, 9}, RagdollMessages.readHolders(held));
		// A server whose library names one holder for the whole body.
		DataInputStream whole = RagdollMessages.read(RagdollMessages.held(12, 7));
		whole.readByte();
		whole.readInt();
		assertEquals(7, whole.readInt());
		assertEquals(null, RagdollMessages.readHolders(whole));
	}
}
