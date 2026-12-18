package com.frostfleee.lib.core;

/**
 * Fixes to the game itself that the mod's own runs (its self-test first) were crashing on. See the mixins named here.
 */
public final class GameFixes {
	/** Calls through {@code EnvironmentAttributeSafeReadMixin}: above 0 once its guard is in place. */
	public static volatile long safeAttributeReads;

	private GameFixes() {
	}
}
