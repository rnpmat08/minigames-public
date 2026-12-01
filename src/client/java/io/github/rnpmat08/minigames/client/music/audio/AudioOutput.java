package io.github.rnpmat08.minigames.client.music.audio;

import net.minecraft.client.sounds.AudioStream;

/** Client-thread output seam. Production uses Minecraft's sound engine; checks use a fake sink. */
interface AudioOutput {
    /** Starts a prepared stream, or returns {@code null} when the output rejects it. */
    Handle start(AudioStream stream, float gain);

    interface Handle {
        /** False once the output has drained, stopped or dropped the stream. */
        boolean active();

        void setGain(float gain);

        void stop();
    }
}
