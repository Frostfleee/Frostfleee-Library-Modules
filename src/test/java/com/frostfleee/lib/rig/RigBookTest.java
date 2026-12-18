package com.frostfleee.lib.rig;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RigBookTest {
	/** Another mod's entity shaped like a player (Ragdoll Stuff's player corpse) gets the player's body, with knees too. */
	@Test
	void anEntityShapedLikeAPlayerGetsThePlayersRig() {
		assertNull(RigBook.find("test:player_corpse", false));
		RigBook.shapedLikeAPlayer("test:player_corpse");
		assertTrue(RigBook.find("test:player_corpse", false).parts().length >= 6);
		assertSame(RigBook.find("minecraft:player", false), RigBook.find("test:player_corpse", false));
		assertSame(RigBook.find("minecraft:player", false, true), RigBook.find("test:player_corpse", false, true));
	}
}
