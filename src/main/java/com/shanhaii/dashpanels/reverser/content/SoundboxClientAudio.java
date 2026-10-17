package com.shanhaii.dashpanels.reverser.content;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

/** Client-only sound playback kept out of common module field signatures. */
final class SoundboxClientAudio {
    private SoundboxClientAudio() {
    }

    static boolean isActive(Object sound) {
        return sound instanceof SoundInstance instance
                && Minecraft.getInstance().getSoundManager().isActive(instance);
    }

    static Object play(SoundEvent event, BlockPos position, Object previous) {
        Minecraft minecraft = Minecraft.getInstance();
        if (previous instanceof SoundInstance previousSound) {
            minecraft.getSoundManager().stop(previousSound);
        }
        SimpleSoundInstance sound = new SimpleSoundInstance(event, SoundSource.BLOCKS, 1.0F, 1.0F,
                RandomSource.create(), position);
        minecraft.getSoundManager().play(sound);
        return sound;
    }
}
