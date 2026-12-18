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
 * held or let go, parts came off it, a body ends. From players: hello (the player has the mod), the ragdoll key, holding a body, letting
 * it go, and pushing one.
 */
public final class RagdollMessages {
	/** Raised whenever the format changes; a side that sees another version ignores what it cannot read. */
	public static final int VERSION = 1;

	/** CUT came in 1.0.1 (Dismemberment): a player whose library is older skips it, as it skips anything it does not know. */
	public static final byte START = 1, POSES = 2, END = 3, HELD = 4, CUT = 5;
	/** CORPSE and LOOT came in 1.0.1 (Ragdoll Stuff's player corpses), skipped by older libraries the same way. */
	public static final byte CORPSE = 6;
	/** RULES came in 1.0.1 too: the server's rules for handling bodies, sent when a player says hello and when they change. */
	public static final byte RULES = 7;
	/** APART came in 1.0.1 as well: which parts of a corpse are still joined, and which vanished on their own. */
	public static final byte APART = 8;
	public static final byte HELLO = 10, TOGGLE = 11, GRAB = 12, DROP = 13, PUSH = 14, LOOT = 15;

	/**
	 * A player's corpse that outlives them, sent before its START: the entity with the body's id (one the mod made for it,
	 * such as a mannequin in the dead player's skin) is drawn as this body, alive as it is.
	 *
	 * @param bodyId   the body's network id: the id of the entity that stands for the corpse
	 * @param diedAsId the dead player's entity id while they lie dead, drawn as nothing meanwhile; -1 when they are gone
	 * @param lootable whether it holds items that the player told may take
	 * @param burning  whether it burns (sent again when that changes: a dead player is sent no entity data, so the corpse
	 *                 they watch is told this way)
	 */
	public record Corpse(int bodyId, int diedAsId, java.util.UUID owner, String name, boolean lootable, boolean burning) {
	}

	public static byte[] corpse(Corpse corpse) {
		return write(out -> {
			out.writeByte(CORPSE);
			out.writeInt(corpse.bodyId());
			out.writeInt(corpse.diedAsId());
			out.writeLong(corpse.owner().getMostSignificantBits());
			out.writeLong(corpse.owner().getLeastSignificantBits());
			out.writeUTF(corpse.name());
			out.writeBoolean(corpse.lootable());
			out.writeBoolean(corpse.burning());
		});
	}

	/** The rest of a CORPSE message, after its first byte. */
	public static Corpse readCorpse(DataInputStream in) throws IOException {
		int bodyId = in.readInt();
		int diedAsId = in.readInt();
		java.util.UUID owner = new java.util.UUID(in.readLong(), in.readLong());
		String name = in.readUTF();
		boolean lootable = in.readBoolean();
		// A server with an older library sends no burning: such a corpse never burns by this message.
		return new Corpse(bodyId, diedAsId, owner, name, lootable, in.available() > 0 && in.readBoolean());
	}

	/**
	 * The server's rules for handling bodies that a client must know to show the right controls.
	 *
	 * @param carryOthersCorpses whether a player may hold another player's corpse (off: only their own)
	 */
	public record Rules(boolean carryOthersCorpses) {
		/** What a client assumes before (or without) being told: no rule holds anyone back. */
		public static final Rules OPEN = new Rules(true);
	}

	public static byte[] rules(Rules rules) {
		return write(out -> {
			out.writeByte(RULES);
			out.writeBoolean(rules.carryOthersCorpses());
		});
	}

	/** The rest of a RULES message, after its first byte. Rules added later are read only when present. */
	public static Rules readRules(DataInputStream in) throws IOException {
		return new Rules(in.available() <= 0 || in.readBoolean());
	}

	/** The player asks to loot the corpse with this body id. */
	public static byte[] loot(int bodyId) {
		return write(out -> {
			out.writeByte(LOOT);
			out.writeInt(bodyId);
		});
	}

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

	/** Parts that came off a corpse (Dismemberment): the server's body index of each. */
	public static byte[] cut(int entityId, int[] bodies) {
		return write(out -> {
			out.writeByte(CUT);
			out.writeInt(entityId);
			out.writeShort(bodies.length);
			for (int body : bodies) {
				out.writeShort(body);
			}
		});
	}

	/** In an APART message, the piece of a part that has vanished on its own (it sank in lava, or fell out of the world). */
	public static final int GONE = 0xFFFF;

	/**
	 * Which parts of a corpse are still joined (it came apart by Dismemberment, or as a skeleton, a blaze or a breeze
	 * does): for each of the server's bodies, the lowest index among those joined to it, or {@link #GONE}.
	 */
	public static byte[] apart(int entityId, int[] pieces) {
		return write(out -> {
			out.writeByte(APART);
			out.writeInt(entityId);
			out.writeShort(pieces.length);
			for (int piece : pieces) {
				out.writeShort(piece);
			}
		});
	}

	/** The rest of an APART message, after its entity id. */
	public static int[] readApart(DataInputStream in) throws IOException {
		int[] pieces = new int[in.readUnsignedShort()];
		for (int i = 0; i < pieces.length; i++) {
			pieces[i] = in.readUnsignedShort();
		}
		return pieces;
	}

	/** Who holds the body now: the holder's entity id, or -1 when nobody does. */
	public static byte[] held(int entityId, int holderId) {
		return held(entityId, holderId, null);
	}

	/**
	 * Who holds the body now, part by part: parts that came off are held each on their own, by different players.
	 *
	 * @param holderId one of its holders, for a player whose library knows only one, or -1
	 * @param holders  for each of the server's bodies, its holder's entity id or -1; null when one holds (or nobody) it all
	 */
	public static byte[] held(int entityId, int holderId, int[] holders) {
		return write(out -> {
			out.writeByte(HELD);
			out.writeInt(entityId);
			out.writeInt(holderId);
			if (holders != null) {
				out.writeShort(holders.length);
				for (int holder : holders) {
					out.writeInt(holder);
				}
			}
		});
	}

	/** The rest of a HELD message, after the holder: each part's holder, or null when the message names only one for all. */
	public static int[] readHolders(DataInputStream in) throws IOException {
		if (in.available() <= 0) {
			return null;
		}
		int[] holders = new int[in.readUnsignedShort()];
		for (int i = 0; i < holders.length; i++) {
			holders[i] = in.readInt();
		}
		return holders;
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
