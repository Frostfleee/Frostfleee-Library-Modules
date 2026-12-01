package com.frostfleee.lib.net;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * What the server and its players say about bodies, as plain bytes. A mod carries them in one network payload of its
 * own each way; the library writes and reads what is inside, so both sides always agree on the format.
 *
 * <p>To players: a body starts (its parts and first pose), bodies move (their poses, every tick they move), a body is
 * held or let go, a body ends. From players: hello (the player has the mod), the ragdoll key, holding a body, letting
 * it go, and pushing one.
 */
public final class RagdollMessages {
	/** Raised whenever the format changes; a side that sees another version ignores what it cannot read. */
	public static final int VERSION = 1;

	public static final byte START = 1, POSES = 2, END = 3, HELD = 4;
	public static final byte HELLO = 10, TOGGLE = 11, GRAB = 12, DROP = 13, PUSH = 14;

	private RagdollMessages() {
	}

	public static byte[] start(int entityId, boolean living, String[] keys, float[] pose) {
		return write(out -> {
			out.writeByte(START);
			out.writeInt(entityId);
			out.writeBoolean(living);
			out.writeShort(keys.length);
			for (String key : keys) {
				out.writeUTF(key);
			}
			writePose(out, pose);
		});
	}

	/** Several bodies' poses at once: entity ids and poses, in the same order. */
	public static byte[] poses(int[] entityIds, float[][] poses) {
		return write(out -> {
			out.writeByte(POSES);
			out.writeShort(entityIds.length);
			for (int i = 0; i < entityIds.length; i++) {
				out.writeInt(entityIds[i]);
				writePose(out, poses[i]);
			}
		});
	}

	public static byte[] end(int entityId) {
		return write(out -> {
			out.writeByte(END);
			out.writeInt(entityId);
		});
	}

	/** Who holds the body now: the holder's entity id, or -1 when nobody does. */
	public static byte[] held(int entityId, int holderId) {
		return write(out -> {
			out.writeByte(HELD);
			out.writeInt(entityId);
			out.writeInt(holderId);
		});
	}

	/** The player pushes one part of a body, along a direction (a unit vector: where they look). */
	public static byte[] push(int entityId, int body, float dx, float dy, float dz) {
		return write(out -> {
			out.writeByte(PUSH);
			out.writeInt(entityId);
			out.writeShort(body);
			out.writeFloat(dx);
			out.writeFloat(dy);
			out.writeFloat(dz);
		});
	}

	public static byte[] hello() {
		return write(out -> {
			out.writeByte(HELLO);
			out.writeInt(VERSION);
		});
	}

	public static byte[] toggle() {
		return write(out -> out.writeByte(TOGGLE));
	}

	/** The player picks up a body by one of its parts, held this far in front of their eyes. */
	public static byte[] grab(int entityId, int body, float distance) {
		return write(out -> {
			out.writeByte(GRAB);
			out.writeInt(entityId);
			out.writeShort(body);
			out.writeFloat(distance);
		});
	}

	public static byte[] drop() {
		return write(out -> out.writeByte(DROP));
	}

	/** Reads one message: the first byte says what it is, the reader takes the rest. */
	public static DataInputStream read(byte[] bytes) {
		return new DataInputStream(new ByteArrayInputStream(bytes));
	}

	public static String[] readKeys(DataInputStream in) throws IOException {
		String[] keys = new String[in.readUnsignedShort()];
		for (int i = 0; i < keys.length; i++) {
			keys[i] = in.readUTF();
		}
		return keys;
	}

	/** Positions as floats; rotations as four signed shorts, which is far finer than anything drawn needs. */
	private static void writePose(DataOutputStream out, float[] pose) throws IOException {
		int n = pose.length / 7;
		out.writeShort(n);
		for (int i = 0; i < n; i++) {
			int k = i * 7;
			out.writeFloat(pose[k]);
			out.writeFloat(pose[k + 1]);
			out.writeFloat(pose[k + 2]);
			for (int j = 3; j < 7; j++) {
				out.writeShort(Math.round(Math.max(-1.0F, Math.min(1.0F, pose[k + j])) * 32767.0F));
			}
		}
	}

	public static float[] readPose(DataInputStream in) throws IOException {
		int n = in.readUnsignedShort();
		float[] pose = new float[n * 7];
		for (int i = 0; i < n; i++) {
			int k = i * 7;
			pose[k] = in.readFloat();
			pose[k + 1] = in.readFloat();
			pose[k + 2] = in.readFloat();
			for (int j = 3; j < 7; j++) {
				pose[k + j] = in.readShort() / 32767.0F;
			}
		}
		return pose;
	}

	private interface Writer {
		void write(DataOutputStream out) throws IOException;
	}

	private static byte[] write(Writer writer) {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream(64);
		try (DataOutputStream out = new DataOutputStream(bytes)) {
			writer.write(out);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return bytes.toByteArray();
	}
}
