package io.github.rnpmat08.minigames.client.music;

import java.io.IOException;
import java.nio.file.Path;

/** Inspects a validated local file on the calling worker thread. */
@FunctionalInterface
public interface MediaProbe {
    Format inspect(Path file) throws IOException;

    /** Duration and positions share the decoded PCM timeline, before output buffering. */
    record Format(long durationMillis, int sampleRate, int channels) {
        public Format {
            if (durationMillis <= 0 || sampleRate <= 0 || channels < 1 || channels > 2) {
                throw new IllegalArgumentException("Invalid audio format");
            }
        }
    }
}
