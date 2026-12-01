package io.github.rnpmat08.minigames.client.music.audio;

import io.github.rnpmat08.minigames.client.music.MediaProbe;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Validates a local MP3 and measures its decoded PCM timeline. File and tag bounds are checked before
 * any decoder runs, every frame is indexed, and leading and middle audio are decoded to prove the file is
 * playable with the same assumptions as playback. Invalid input throws {@link Mp3FormatException}.
 */
public final class Mp3MediaProbe implements MediaProbe {
    private static final int VERIFY_SAMPLES = 8 * 1152;

    private final Mp3Limits limits;

    public Mp3MediaProbe() {
        this(Mp3Limits.DEFAULT);
    }

    public Mp3MediaProbe(Mp3Limits limits) {
        this.limits = limits;
    }

    @Override
    public Format inspect(Path file) throws IOException {
        Mp3Index index = Mp3Index.scan(file, limits, () -> Thread.currentThread().isInterrupted());
        long duration = index.durationMillis();
        if (duration <= 0) throw new Mp3FormatException("Track is too short");
        try (Mp3PcmDecoder decoder = new Mp3PcmDecoder(file, index, limits, () -> Thread.currentThread().isInterrupted())) {
            short[] buffer = new short[VERIFY_SAMPLES * index.channels()];
            verify(decoder, 0, buffer);
            verify(decoder, index.totalSamples() / 2, buffer);
            if (decoder.decodeErrors() > 0) throw new Mp3FormatException("Audio data is damaged");
        }
        return new Format(duration, index.sampleRate(), index.channels());
    }

    private static void verify(Mp3PcmDecoder decoder, long sample, short[] buffer) throws IOException {
        decoder.seekToSample(sample);
        if (decoder.read(buffer, 0, buffer.length) <= 0) throw new Mp3FormatException("Audio could not be decoded");
    }
}
