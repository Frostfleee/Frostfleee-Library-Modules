package com.frostfleee.lib.client;

import net.minecraft.sounds.SoundEvent;

/**
 * A block's sounds, the way every game version can give them (a block's sound type before 26.4, its sound set from
 * 26.4 on). A sound it does not have is null.
 */
public record BlockSounds(SoundEvent fall, SoundEvent breaks, float volume, float pitch) {
}
