package com.frostfleee.lib.mixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** For the self-test: turns the scroll wheel as the game does, so the body handling's scroll hook runs as it would. */
@Mixin(MouseHandler.class)
public interface MouseScrollInvoker {
	@Invoker("onScroll")
	void frostfleeelib$onScroll(long window, double sideways, double up);
}
