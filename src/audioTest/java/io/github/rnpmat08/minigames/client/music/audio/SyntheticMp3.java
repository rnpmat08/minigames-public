package io.github.rnpmat08.minigames.client.music.audio;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Builds disposable Layer III streams of silent frames. Zeroed side information is a legal frame with no
 * main data, so any sample rate and channel layout can be exercised without an encoder or stored media.
 */
final class SyntheticMp3 {
    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

    static int header(int version, int rateIndex, int bitrateIndex, boolean mono, boolean padding) {
        return 0xFFE00000 | version << 19 | 1 << 17 | 1 << 16 | bitrateIndex << 12 | rateIndex << 10
                | (padding ? 1 : 0) << 9 | (mono ? 3 : 0) << 6;
    }

    static byte[] frame(int header) {
        FrameHeader parsed = FrameHeader.parse(header);
        if (parsed == null) throw new IllegalArgumentException("Invalid synthetic header");
        byte[] frame = new byte[parsed.frameLength()];
        frame[0] = (byte) (header >>> 24);
        frame[1] = (byte) (header >>> 16);
        frame[2] = (byte) (header >>> 8);
        frame[3] = (byte) header;
        return frame;
    }

    SyntheticMp3 frames(int header, int count) {
        byte[] frame = frame(header);
        for (int i = 0; i < count; i++) bytes.writeBytes(frame);
        return this;
    }

    /** A LAME-style Info metadata frame, which must not count toward the timeline. */
    SyntheticMp3 infoFrame(int header) {
        byte[] frame = frame(header);
        int offset = FrameHeader.parse(header).sideInfoOffset();
        System.arraycopy("Info".getBytes(StandardCharsets.US_ASCII), 0, frame, offset, 4);
        bytes.writeBytes(frame);
        return this;
    }

    SyntheticMp3 raw(byte[] data) {
        bytes.writeBytes(data);
        return this;
    }

    /** ID3v2 tag with a declared body size; the body is filled with sync-like bytes to tempt a scanner. */
    SyntheticMp3 id3v2(int major, int bodySize, boolean footer) {
        bytes.writeBytes(id3Header(major, bodySize, footer ? 0x10 : 0));
        byte[] body = new byte[bodySize];
        for (int i = 0; i + 1 < bodySize; i += 2) {
            body[i] = (byte) 0xFF;
            body[i + 1] = (byte) 0xFB;
        }
        bytes.writeBytes(body);
        if (footer) bytes.writeBytes(new byte[10]);
        return this;
    }

    static byte[] id3Header(int major, int declaredSize, int flags) {
        return new byte[] {'I', 'D', '3', (byte) major, 0, (byte) flags,
                (byte) (declaredSize >>> 21 & 0x7F), (byte) (declaredSize >>> 14 & 0x7F),
                (byte) (declaredSize >>> 7 & 0x7F), (byte) (declaredSize & 0x7F)};
    }

    SyntheticMp3 id3v1() {
        byte[] tag = new byte[128];
        tag[0] = 'T';
        tag[1] = 'A';
        tag[2] = 'G';
        for (int i = 3; i < 128; i += 2) tag[i] = (byte) 0xFF;
        bytes.writeBytes(tag);
        return this;
    }

    SyntheticMp3 ape(int itemsBytes) {
        int tagSize = itemsBytes + 32;
        byte[] items = new byte[itemsBytes];
        java.util.Arrays.fill(items, (byte) 0xFF);
        bytes.writeBytes(items);
        java.nio.ByteBuffer footer = java.nio.ByteBuffer.allocate(32).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        footer.put("APETAGEX".getBytes(StandardCharsets.US_ASCII)).putInt(2000).putInt(tagSize).putInt(0).putInt(0).putLong(0);
        bytes.writeBytes(footer.array());
        return this;
    }

    byte[] bytes() {
        return bytes.toByteArray();
    }
}
