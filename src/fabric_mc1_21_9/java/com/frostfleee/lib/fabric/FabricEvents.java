package com.frostfleee.lib.fabric;

import com.frostfleee.lib.client.RagdollClient;
import com.frostfleee.lib.client.RagdollTracker;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientWorldEvents;

/**
 * Registers the game events the mod listens to. This copy is for 1.21.9 and 1.21.10, whose Fabric API still calls a level a
 * world; ghost bodies are added by a mixin on 1.21.x, as on NeoForge and Forge.
 */
final class FabricEvents {
	private FabricEvents() {
	}

	static void register(RagdollTracker tracker) {
		ClientTickEvents.END_WORLD_TICK.register(tracker::tick);
		ClientEntityEvents.ENTITY_UNLOAD.register((entity, level) -> tracker.onUnload(entity));
		ClientWorldEvents.AFTER_CLIENT_WORLD_CHANGE.register((minecraft, level) -> RagdollClient.onLevelChange());
	}
}
