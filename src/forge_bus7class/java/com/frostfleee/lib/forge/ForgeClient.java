package com.frostfleee.lib.forge;

import com.frostfleee.lib.client.RagdollClient;
import com.frostfleee.lib.client.RagdollTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/** The Forge client half for Forge 56 to 58 (Minecraft 1.21.6 to 1.21.8): the new event bus, whose events are still classes. */
final class ForgeClient {
	private ForgeClient() {
	}

	static void init(FMLJavaModLoadingContext context) {
		RagdollClient.init();
		RagdollTracker tracker = RagdollTracker.INSTANCE;

		TickEvent.LevelTickEvent.Post.BUS.addListener(event -> {
			if (event.level instanceof ClientLevel level) {
				tracker.tick(level);
			}
		});
		EntityLeaveLevelEvent.BUS.addListener(event -> {
			if (event.getLevel().isClientSide()) {
				tracker.onUnload(event.getEntity());
			}
		});
		LevelEvent.Load.BUS.addListener(event -> {
			if (event.getLevel() instanceof ClientLevel) {
				RagdollClient.onLevelChange();
			}
		});
	}
}
