package io.github.rnpmat08.minigames.client.music;

import java.nio.file.Path;

/**
 * One client-owned output. All calls and observed state belong to the client thread.
 * Implementations prepare/decode off-thread and discard late work after replacement or stop.
 */
public interface LocalAudioTransport extends AutoCloseable {
    enum State { IDLE, PREPARING, PLAYING, PAUSED, ENDED, FAILED }

    /** A positive generation identifies each play request. Position denotes played PCM time. */
    record Snapshot(long generation, State state, long positionMillis, long durationMillis, String error) {}

    /** An end position beyond every track. */
    long NO_END = Long.MAX_VALUE;

    /** Replace the current output. Path is a readable, catalog-managed local audio file. */
    default void play(long generation, Path asset, MediaProbe.Format format, long positionMillis) {
        play(generation, asset, format, positionMillis, NO_END);
    }

    /** Reaching {@code endMillis} on the source timeline is a natural end. Positions stay on that timeline. */
    void play(long generation, Path asset, MediaProbe.Format format, long positionMillis, long endMillis);

    /** Seek within the track, retaining the current playing or paused intent. */
    void seek(long positionMillis);

    void pause();

    void resume();

    /** Mod gain in [0, 1]. Minecraft applies its Music and Master settings separately. */
    void setGain(float gain);

    Snapshot snapshot();

    /** Invalidate outstanding preparation, stop output, and release the associated asset. */
    void stop();

    @Override
    void close();
}
