package io.github.rnpmat08.minigames.client.mixin;

import io.github.rnpmat08.minigames.client.music.ClientMusic;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.MusicManager;
import net.minecraft.sounds.SoundSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Holds Minecraft's background music while an imported song plays, then returns it to its normal schedule. */
@Mixin(MusicManager.class)
abstract class MusicManagerMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow private SoundInstance currentMusic;
    @Shadow private float currentGain;
    @Shadow private int nextSongDelay;
    @Unique private boolean minigames$held;

    @Shadow public abstract void stopPlaying();

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void minigames$holdForImportedMusic(CallbackInfo ci) {
        if (ClientMusic.holdsBackgroundMusic()) {
            if (currentMusic != null) {
                stopPlaying();
                // stopPlaying overflows the delay set while a track plays. Vanilla caps this value to its
                // usual random wait on the next tick, as it does after a track ends by itself.
                nextSongDelay = Integer.MAX_VALUE;
            }
            if (!minigames$held) {
                minigames$held = true;
                // Vanilla biome fades scale the whole Music category, which imported songs share.
                minecraft.getSoundManager().updateCategoryVolume(SoundSource.MUSIC, 1.0F);
            }
            ci.cancel();
        } else if (minigames$held) {
            minigames$held = false;
            minecraft.getSoundManager().updateCategoryVolume(SoundSource.MUSIC, currentGain);
        }
    }
}
