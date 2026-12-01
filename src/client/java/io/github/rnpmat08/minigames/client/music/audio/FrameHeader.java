package io.github.rnpmat08.minigames.client.music.audio;

/** A parsed MPEG audio Layer III frame header. Free-format and reserved values are rejected. */
record FrameHeader(int version, int sampleRate, int channels, int frameLength, int samplesPerFrame, int sideInfoOffset) {
    static final int MPEG25 = 0;
    static final int MPEG2 = 2;
    static final int MPEG1 = 3;
    /** Largest legal Layer III frame: 320 kbit/s at 32 kHz or 160 kbit/s at 8 kHz, plus padding. */
    static final int MAX_FRAME_LENGTH = 1441;

    private static final int[] MPEG1_KBPS = {0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320};
    private static final int[] MPEG2_KBPS = {0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160};
    private static final int[][] RATES = {{11025, 12000, 8000}, null, {22050, 24000, 16000}, {44100, 48000, 32000}};

    /** Returns {@code null} when the four big-endian header bytes are not a supported Layer III frame. */
    static FrameHeader parse(int header) {
        if ((header >>> 21) != 0x7FF) return null;
        int version = (header >>> 19) & 3;
        int layer = (header >>> 17) & 3;
        int bitrateIndex = (header >>> 12) & 0xF;
        int rateIndex = (header >>> 10) & 3;
        if (version == 1 || layer != 1 || bitrateIndex == 0 || bitrateIndex == 15 || rateIndex == 3 || (header & 3) == 2) {
            return null;
        }
        boolean crc = ((header >>> 16) & 1) == 0;
        int padding = (header >>> 9) & 1;
        int channels = ((header >>> 6) & 3) == 3 ? 1 : 2;
        int sampleRate = RATES[version][rateIndex];
        boolean mpeg1 = version == MPEG1;
        int kbps = mpeg1 ? MPEG1_KBPS[bitrateIndex] : MPEG2_KBPS[bitrateIndex];
        int length = (mpeg1 ? 144_000 : 72_000) * kbps / sampleRate + padding;
        int sideInfo = mpeg1 ? (channels == 1 ? 17 : 32) : (channels == 1 ? 9 : 17);
        return new FrameHeader(version, sampleRate, channels, length, mpeg1 ? 1152 : 576, 4 + (crc ? 2 : 0) + sideInfo);
    }

    boolean sameStream(FrameHeader other) {
        return other.version == version && other.sampleRate == sampleRate && other.channels == channels;
    }
}
