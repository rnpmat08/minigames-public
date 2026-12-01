package io.github.rnpmat08.minigames.client.music.audio;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/**
 * Walks consecutive Layer III frames inside {@code [start, end)} of an already-bounded file region.
 * The walk is a pure function of the bytes from the starting offset and the reference format, so a
 * scanner reopened at an indexed frame visits exactly the frames that the full index scan visited.
 */
final class FrameScanner {
    private static final int BUFFER_BYTES = 64 << 10;

    private final SeekableByteChannel channel;
    private final long end;
    private final int maxResync;
    private final BooleanSupplier cancelled;
    private final byte[] buffer = new byte[BUFFER_BYTES];
    private long bufferStart;
    private int bufferLength;
    private FrameHeader reference;
    private long next;
    private long frameOffset = -1;
    private FrameHeader frame;
    private long skippedBytes;

    FrameScanner(SeekableByteChannel channel, long start, long end, FrameHeader reference, int maxResync, BooleanSupplier cancelled) {
        this.channel = channel;
        this.next = start;
        this.end = end;
        this.reference = reference;
        this.maxResync = maxResync;
        this.cancelled = cancelled;
    }

    /** Advances to the next accepted frame; returns {@code null} at the end of decodable audio. */
    FrameHeader next() throws IOException {
        long position = next;
        FrameHeader header = acceptable(position, reference != null);
        if (header == null) {
            long limit = Math.min(end - 4, position + maxResync);
            for (long candidate = position + 1; candidate <= limit; candidate++) {
                header = acceptable(candidate, false);
                if (header != null) {
                    skippedBytes += candidate - position;
                    position = candidate;
                    break;
                }
            }
            if (header == null) return finish();
        }
        if (position + header.frameLength() > end) return finish();
        if (reference == null) reference = header;
        frame = header;
        frameOffset = position;
        next = position + header.frameLength();
        return header;
    }

    FrameHeader reference() {
        return reference;
    }

    long frameOffset() {
        return frameOffset;
    }

    long skippedBytes() {
        return skippedBytes;
    }

    /** Copies the current frame, header included, into {@code target}. */
    void copyFrame(byte[] target) throws IOException {
        int length = frame.frameLength();
        if (fill(frameOffset, length) < length) throw new IOException("Audio file ended unexpectedly");
        System.arraycopy(buffer, (int) (frameOffset - bufferStart), target, 0, length);
    }

    private FrameHeader finish() {
        frame = null;
        frameOffset = -1;
        next = end;
        return null;
    }

    /** A header at an expected boundary is trusted; a resynchronized one must be followed by another. */
    private FrameHeader acceptable(long position, boolean expectedBoundary) throws IOException {
        FrameHeader header = headerAt(position);
        if (header == null || (reference != null && !reference.sameStream(header))) return null;
        if (expectedBoundary) return header;
        long following = position + header.frameLength();
        if (following + 4 > end) return following <= end ? header : null;
        FrameHeader after = headerAt(following);
        return after != null && header.sameStream(after) ? header : null;
    }

    private FrameHeader headerAt(long position) throws IOException {
        if (position < 0 || position + 4 > end || fill(position, 4) < 4) return null;
        int index = (int) (position - bufferStart);
        int value = (buffer[index] & 0xFF) << 24 | (buffer[index + 1] & 0xFF) << 16
                | (buffer[index + 2] & 0xFF) << 8 | buffer[index + 3] & 0xFF;
        return FrameHeader.parse(value);
    }

    /** Ensures bytes from {@code position} are buffered and returns how many (up to {@code wanted}) are. */
    private int fill(long position, int wanted) throws IOException {
        long available = bufferStart + bufferLength - position;
        if (position >= bufferStart && available >= wanted) return wanted;
        if (cancelled.getAsBoolean()) throw new CancellationException();
        int length = (int) Math.min(BUFFER_BYTES, end - position);
        ByteBuffer target = ByteBuffer.wrap(buffer, 0, Math.max(length, 0));
        channel.position(position);
        while (target.hasRemaining() && channel.read(target) >= 0) {
            // Keep reading until the bounded window is full or the channel ends.
        }
        bufferStart = position;
        bufferLength = target.position();
        return Math.min(wanted, bufferLength);
    }
}
