package com.frostfleee.lib.forge;

import com.frostfleee.lib.client.RagdollClient;
import com.frostfleee.lib.client.RagdollTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/** The Forge client half for Forge 51 to 55 (Minecraft 1.21 to 1.21.5), which still use the older event bus. */
final class ForgeClient {
	private ForgeClient() {
	}

	static void init(FMLJavaModLoadingContext context) {
		RagdollClient.init();
		RagdollTracker tracker = RagdollTracker.INSTANCE;

		MinecraftForge.EVENT_BUS.addListener((TickEvent.LevelTickEvent event) -> {
			if (event.phase == TickEvent.Phase.END && event.level instanceof ClientLevel level) {
				tracker.tick(level);
			}
		});
		MinecraftForge.EVENT_BUS.addListener((EntityLeaveLevelEvent event) -> {
			if (event.getLevel().isClientSide()) {
				tracker.onUnload(event.getEntity());
			}
		});
		MinecraftForge.EVENT_BUS.addListener((LevelEvent.Load event) -> {
			if (event.getLevel() instanceof ClientLevel) {
				RagdollClient.onLevelChange();
			}
		});
	}
}
