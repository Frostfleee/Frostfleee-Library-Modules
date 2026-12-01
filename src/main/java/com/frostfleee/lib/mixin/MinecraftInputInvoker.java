package com.frostfleee.lib.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** For the self-test: presses the mouse buttons as the game does, so the body handling's hooks run as they would. */
@Mixin(Minecraft.class)
public interface MinecraftInputInvoker {
	@Invoker("startAttack")
	boolean frostfleeelib$startAttack();

	@Invoker("startUseItem")
	void frostfleeelib$startUseItem();
}
