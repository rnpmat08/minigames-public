package io.github.rnpmat08.minigames.client.music.audio;

/**
 * Input bounds enforced before any decoder sees a file. Defaults follow the provisional MUS-010 bounds
 * (100 MiB per file, two hours per track) and remain subject to release tuning.
 */
public record Mp3Limits(long maxFileBytes, long maxDurationMillis, int maxTagBytes, int maxResyncBytes) {
    public static final Mp3Limits DEFAULT = new Mp3Limits(100L << 20, 2L * 60 * 60 * 1000, 16 << 20, 64 << 10);

    public Mp3Limits {
        if (maxFileBytes <= 0 || maxDurationMillis <= 0 || maxTagBytes < 0 || maxResyncBytes < 4) {
            throw new IllegalArgumentException("Invalid MP3 limits");
        }
    }
}
