package io.github.rnpmat08.minigames.client.music.audio;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.function.BooleanSupplier;

/**
 * Bounded layout and sparse frame index of one MP3 file. Leading ID3v2 and trailing ID3v1/APEv2 tags are
 * validated and skipped by size without allocating their contents, so the decoder only ever sees frames.
 * A leading Xing/Info/VBRI metadata frame is excluded from the PCM timeline.
 */
final class Mp3Index {
    static final int ANCHOR_INTERVAL = 32;
    private static final int MAX_LEADING_TAGS = 8;

    final long fileSize;
    final long lastModified;
    final long audioStart;
    final long audioEnd;
    final FrameHeader reference;
    final long frameCount;
    final long skippedBytes;
    private final long[] anchors;

    private Mp3Index(long fileSize, long lastModified, long audioStart, long audioEnd, FrameHeader reference,
                     long frameCount, long skippedBytes, long[] anchors) {
        this.fileSize = fileSize;
        this.lastModified = lastModified;
        this.audioStart = audioStart;
        this.audioEnd = audioEnd;
        this.reference = reference;
        this.frameCount = frameCount;
        this.skippedBytes = skippedBytes;
        this.anchors = anchors;
    }

    int sampleRate() {
        return reference.sampleRate();
    }

    int channels() {
        return reference.channels();
    }

    int samplesPerFrame() {
        return reference.samplesPerFrame();
    }

    long totalSamples() {
        return frameCount * reference.samplesPerFrame();
    }

    long durationMillis() {
        return totalSamples() * 1000 / reference.sampleRate();
    }

    int anchorCount() {
        return anchors.length;
    }

    /** Byte offset of frame {@code anchor * ANCHOR_INTERVAL}. */
    long anchorOffset(int anchor) {
        return anchors[anchor];
    }

    boolean matches(BasicFileAttributes attributes) {
        return attributes.size() == fileSize && attributes.lastModifiedTime().toMillis() == lastModified;
    }

    static BasicFileAttributes checkedAttributes(Path file, Mp3Limits limits) throws IOException {
        BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException missing) {
            throw new Mp3FormatException("Audio file is missing");
        }
        if (!attributes.isRegularFile()) throw new Mp3FormatException("Audio source is not a regular file");
        if (attributes.size() <= 0) throw new Mp3FormatException("Audio file is empty");
        if (attributes.size() > limits.maxFileBytes()) throw new Mp3FormatException("Audio file exceeds the size limit");
        return attributes;
    }

    static SeekableByteChannel open(Path file) throws IOException {
        return Files.newByteChannel(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
    }

    static Mp3Index scan(Path file, Mp3Limits limits, BooleanSupplier cancelled) throws IOException {
        BasicFileAttributes attributes = checkedAttributes(file, limits);
        try (SeekableByteChannel channel = open(file)) {
            long size = channel.size();
            if (size != attributes.size()) throw new Mp3FormatException("Audio file changed while reading");
            long start = skipLeadingTags(channel, size, limits);
            long end = trimTrailingTags(channel, start, size, limits);
            FrameScanner scanner = new FrameScanner(channel, start, end, null, limits.maxResyncBytes(), cancelled);
            FrameHeader first = scanner.next();
            if (first == null) throw new Mp3FormatException("No MP3 audio frames found");
            long maxSamples = Math.multiplyExact(limits.maxDurationMillis(), (long) first.sampleRate()) / 1000;
            long maxFrames = maxSamples / first.samplesPerFrame() + 1;
            long[] anchors = new long[64];
            int anchorCount = 0;
            long frames = 0;
            FrameHeader header = first;
            if (isMetadataFrame(scanner, first)) header = scanner.next();
            while (header != null) {
                if (frames % ANCHOR_INTERVAL == 0) {
                    if (anchorCount == anchors.length) anchors = Arrays.copyOf(anchors, anchorCount * 2);
                    anchors[anchorCount++] = scanner.frameOffset();
                }
                if (++frames > maxFrames) throw new Mp3FormatException("Track exceeds the duration limit");
                header = scanner.next();
            }
            if (frames == 0) throw new Mp3FormatException("No MP3 audio frames found");
            return new Mp3Index(size, attributes.lastModifiedTime().toMillis(), start, end, scanner.reference(),
                    frames, scanner.skippedBytes(), Arrays.copyOf(anchors, anchorCount));
        }
    }

    private static boolean isMetadataFrame(FrameScanner scanner, FrameHeader header) throws IOException {
        byte[] frame = new byte[header.frameLength()];
        scanner.copyFrame(frame);
        return tagAt(frame, header.sideInfoOffset(), "Xing") || tagAt(frame, header.sideInfoOffset(), "Info")
                || tagAt(frame, 36, "VBRI");
    }

    private static boolean tagAt(byte[] frame, int offset, String tag) {
        if (offset + 4 > frame.length) return false;
        for (int i = 0; i < 4; i++) {
            if (frame[offset + i] != tag.charAt(i)) return false;
        }
        return true;
    }

    private static long skipLeadingTags(SeekableByteChannel channel, long size, Mp3Limits limits) throws IOException {
        long position = 0;
        long tagBytes = 0;
        byte[] header = new byte[10];
        for (int tags = 0; tags < MAX_LEADING_TAGS && read(channel, position, header, size) == 10; tags++) {
            if (header[0] != 'I' || header[1] != 'D' || header[2] != '3') break;
            int major = header[3];
            if (major < 2 || major > 4 || header[4] == (byte) 0xFF) throw new Mp3FormatException("Unsupported ID3 tag");
            int body = 0;
            for (int i = 6; i < 10; i++) {
                if ((header[i] & 0x80) != 0) throw new Mp3FormatException("Malformed ID3 tag");
                body = body << 7 | header[i];
            }
            long total = 10L + body + (major == 4 && (header[5] & 0x10) != 0 ? 10 : 0);
            tagBytes += total;
            if (tagBytes > limits.maxTagBytes()) throw new Mp3FormatException("Metadata tags exceed the size limit");
            if (position + total >= size) throw new Mp3FormatException("Metadata tag extends past the audio");
            position += total;
        }
        return position;
    }

    private static long trimTrailingTags(SeekableByteChannel channel, long start, long size, Mp3Limits limits) throws IOException {
        long end = size;
        byte[] probe = new byte[32];
        if (end - start >= 128 && read(channel, end - 128, probe, end) >= 3 && startsWith(probe, "TAG")) end -= 128;
        if (end - start >= 32 && read(channel, end - 32, probe, end) == 32 && startsWith(probe, "APETAGEX")) {
            ByteBuffer footer = ByteBuffer.wrap(probe).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            long tagSize = Integer.toUnsignedLong(footer.getInt(12));
            boolean hasHeader = (footer.getInt(20) & 0x80000000) != 0;
            long total = tagSize + (hasHeader ? 32 : 0);
            if (tagSize < 32 || total > limits.maxTagBytes() || total >= end - start) {
                throw new Mp3FormatException("Malformed APE tag");
            }
            end -= total;
        }
        if (end <= start) throw new Mp3FormatException("No MP3 audio frames found");
        return end;
    }

    private static boolean startsWith(byte[] bytes, String text) {
        byte[] expected = text.getBytes(StandardCharsets.US_ASCII);
        return Arrays.equals(bytes, 0, expected.length, expected, 0, expected.length);
    }

    private static int read(SeekableByteChannel channel, long position, byte[] target, long limit) throws IOException {
        int length = (int) Math.min(target.length, Math.max(0, limit - position));
        ByteBuffer buffer = ByteBuffer.wrap(target, 0, length);
        channel.position(position);
        while (buffer.hasRemaining() && channel.read(buffer) >= 0) {
            // Bounded read of a small header.
        }
        return buffer.position();
    }
}
