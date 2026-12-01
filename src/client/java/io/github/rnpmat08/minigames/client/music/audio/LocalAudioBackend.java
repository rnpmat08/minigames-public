package io.github.rnpmat08.minigames.client.music.audio;

import io.github.rnpmat08.minigames.client.music.LocalAudioTransport;
import io.github.rnpmat08.minigames.client.music.MediaProbe;
import java.util.concurrent.Executor;
import net.minecraft.client.Minecraft;

/** Factories for the local MP3 backend. The caller owns the transport and closes it when the client stops. */
public final class LocalAudioBackend {
    private LocalAudioBackend() { }

    public static MediaProbe probe() {
        return new Mp3MediaProbe();
    }

    /** Call on the client thread after the sound manager exists. */
    public static LocalAudioTransport transport(Minecraft client) {
        return transport(client, client::execute);
    }

    /** Allows an owner to validate its menu before a prepared stream is attached. */
    public static LocalAudioTransport transport(Minecraft client, Executor clientExecutor) {
        return new StreamingAudioTransport(new MinecraftAudioOutput(client.getSoundManager()), clientExecutor,
                System::nanoTime, Mp3Limits.DEFAULT);
    }
}
