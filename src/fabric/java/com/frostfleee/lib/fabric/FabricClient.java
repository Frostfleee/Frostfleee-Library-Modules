package com.frostfleee.lib.fabric;

import com.frostfleee.lib.client.RagdollClient;
import com.frostfleee.lib.client.RagdollTracker;
import net.fabricmc.api.ClientModInitializer;

/** The Fabric and Quilt entrypoint. */
public final class FabricClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		RagdollClient.init();
		RagdollTracker tracker = RagdollTracker.INSTANCE;

		FabricEvents.register(tracker);
	}
}
