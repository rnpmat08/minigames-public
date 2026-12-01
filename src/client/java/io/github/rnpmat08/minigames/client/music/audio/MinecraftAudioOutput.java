package io.github.rnpmat08.minigames.client.music.audio;

import java.util.concurrent.CompletableFuture;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;

/**
 * Plays prepared streams as relative, non-looping MUSIC sounds through Fabric's custom stream hook.
 * The instance is tickable so mod gain changes reach the live channel and a stop request is honored
 * by the engine even if it races channel creation.
 */
final class MinecraftAudioOutput implements AudioOutput {
    /** Streamed placeholder declared in {@code assets/minigames/sounds.json}. */
    static final Identifier STREAM_SOUND = Identifier.fromNamespaceAndPath("minigames", "music.local_stream");

    private final SoundManager sounds;

    MinecraftAudioOutput(SoundManager sounds) {
        this.sounds = sounds;
    }

    @Override
    public Handle start(AudioStream stream, float gain) {
        StreamInstance instance = new StreamInstance(stream, gain);
        if (sounds.play(instance) == SoundEngine.PlayResult.NOT_STARTED) {
            instance.stopped = true;
            return null;
        }
        return instance;
    }

    private final class StreamInstance extends AbstractSoundInstance implements TickableSoundInstance, Handle {
        private final AudioStream stream;
        private volatile boolean stopped;

        StreamInstance(AudioStream stream, float gain) {
            super(STREAM_SOUND, SoundSource.MUSIC, SoundInstance.createUnseededRandom());
            this.stream = stream;
            this.volume = gain;
            this.pitch = 1.0F;
            this.looping = false;
            this.delay = 0;
            this.relative = true;
            this.attenuation = SoundInstance.Attenuation.NONE;
        }

        @Override
        public CompletableFuture<AudioStream> getAudioStream(SoundBufferLibrary loader, Identifier id, boolean repeatInstantly) {
            // Already prepared off-thread; a stopped instance's stream is closed and reads as empty.
            return CompletableFuture.completedFuture(stream);
        }

        @Override
        public boolean canStartSilent() {
            // Keeps the timeline running at zero mod, Music or Master gain.
            return true;
        }

        @Override
        public boolean isStopped() {
            return stopped;
        }

        @Override
        public void tick() {
            // Volume is read by the engine on each tick; nothing else changes.
        }

        @Override
        public boolean active() {
            return !stopped && sounds.isActive(this);
        }

        @Override
        public void setGain(float gain) {
            this.volume = gain;
        }

        @Override
        public void stop() {
            stopped = true;
            sounds.stop(this);
        }
    }
}
