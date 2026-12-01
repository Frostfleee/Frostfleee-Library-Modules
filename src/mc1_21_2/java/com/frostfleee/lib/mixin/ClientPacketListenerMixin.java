package com.frostfleee.lib.mixin;

import com.frostfleee.lib.client.RecentExplosions;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class ClientPacketListenerMixin {
	/** The explosion packet carries no radius before 1.21.9: about that of a creeper or of TNT. */
	private static final float USUAL_RADIUS = 4.0F;

	// Remembers where each explosion went off, so a body killed by TNT (whose damage carries no position) can be
	// thrown away from the real blast. This copy is for 1.21.2 to 1.21.8.
	@Inject(method = "handleExplosion", at = @At("TAIL"))
	private void frostfleeelib$rememberExplosion(ClientboundExplodePacket packet, CallbackInfo ci) {
		// A wind charge's burst says so by its gust: about a wind charge's size (a breeze's is bigger).
		boolean wind = RecentExplosions.isGust(packet.explosionParticle());
		float radius = !wind ? USUAL_RADIUS : packet.explosionParticle().getType() == net.minecraft.core.particles.ParticleTypes.GUST_EMITTER_LARGE ? 3.0F : 1.2F;
		RecentExplosions.record(packet.center(), radius, wind);
	}
}
