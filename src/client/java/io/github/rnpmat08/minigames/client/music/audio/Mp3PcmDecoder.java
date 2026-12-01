package io.github.rnpmat08.minigames.client.music.audio;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.function.BooleanSupplier;
import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.BitstreamException;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.SampleBuffer;

/**
 * Decodes 16-bit interleaved PCM from an indexed MP3, starting at any sample. A seek reopens the
 * frame walk at the nearest sparse anchor at least {@link #PREROLL_FRAMES} before the target, decodes
 * and discards the preroll to rebuild the bit reservoir and filter state, then skips to the exact sample.
 * Every indexed frame contributes exactly one frame of samples, so the timeline matches the index.
 */
final class Mp3PcmDecoder implements Closeable {
    /** Covers the largest Layer III bit reservoir at the lowest bitrates, plus overlap state. */
    static final int PREROLL_FRAMES = 24;
    private static final int MAX_CONSECUTIVE_ERRORS = 64;

    private final Mp3Index index;
    private final Mp3Limits limits;
    private final BooleanSupplier cancelled;
    private final SeekableByteChannel channel;
    private final short[] frame;
    private Bitstream bitstream;
    private Decoder decoder;
    private long nextFrame;
    private int framePosition;
    private int frameLength;
    private int consecutiveErrors;
    private long decodeErrors;
    private boolean closed;

    Mp3PcmDecoder(Path file, Mp3Index index, Mp3Limits limits, BooleanSupplier cancelled) throws IOException {
        if (!index.matches(Mp3Index.checkedAttributes(file, limits))) throw new Mp3FormatException("Audio file changed since it was inspected");
        this.index = index;
        this.limits = limits;
        this.cancelled = cancelled;
        this.channel = Mp3Index.open(file);
        this.frame = new short[index.samplesPerFrame() * index.channels()];
        if (channel.size() != index.fileSize) {
            channel.close();
            throw new Mp3FormatException("Audio file changed since it was inspected");
        }
    }

    int channels() {
        return index.channels();
    }

    long durationMillis() {
        return index.durationMillis();
    }

    long decodeErrors() {
        return decodeErrors;
    }

    /** Positions the decoder so the next PCM sample is {@code sample} (clamped to the track). */
    void seekToSample(long sample) throws IOException {
        long target = Math.clamp(sample, 0, index.totalSamples());
        long targetFrame = target / index.samplesPerFrame();
        long firstFrame = Math.max(0, targetFrame - PREROLL_FRAMES);
        int anchor = (int) Math.min(firstFrame / Mp3Index.ANCHOR_INTERVAL, index.anchorCount() - 1);
        nextFrame = (long) anchor * Mp3Index.ANCHOR_INTERVAL;
        FrameScanner scanner = new FrameScanner(channel, index.anchorOffset(anchor), index.audioEnd, index.reference,
                limits.maxResyncBytes(), cancelled);
        bitstream = new Bitstream(new FrameFeed(scanner, index.frameCount - nextFrame));
        decoder = new Decoder();
        framePosition = frameLength = 0;
        consecutiveErrors = 0;
        while (nextFrame < targetFrame) {
            if (!decodeNextFrame()) return;
        }
        if (target < index.totalSamples() && decodeNextFrame()) {
            framePosition = (int) (target - targetFrame * index.samplesPerFrame()) * index.channels();
        }
    }

    /** Fills {@code target} with interleaved samples; returns the count written, or -1 at the end. */
    int read(short[] target, int offset, int length) throws IOException {
        int written = 0;
        while (written < length) {
            if (framePosition == frameLength && !decodeNextFrame()) break;
            int count = Math.min(length - written, frameLength - framePosition);
            System.arraycopy(frame, framePosition, target, offset + written, count);
            framePosition += count;
            written += count;
        }
        return written == 0 && length > 0 ? -1 : written;
    }

    private boolean decodeNextFrame() throws IOException {
        if (closed) throw new IOException("Decoder closed");
        if (cancelled.getAsBoolean()) throw new java.util.concurrent.CancellationException();
        framePosition = frameLength = 0;
        if (nextFrame >= index.frameCount) return false;
        Header header;
        try {
            header = bitstream.readFrame();
        } catch (BitstreamException failure) {
            throw new IOException("Audio data is damaged", failure);
        }
        if (header == null) return false;
        int produced = 0;
        try {
            SampleBuffer output = (SampleBuffer) decoder.decodeFrame(header, bitstream);
            if (decoder.getOutputChannels() != index.channels() || output.getSampleFrequency() != index.sampleRate()) {
                throw new Mp3FormatException("Audio format changes within the track");
            }
            produced = Math.min(output.getBufferLength(), frame.length);
            System.arraycopy(output.getBuffer(), 0, frame, 0, produced);
            consecutiveErrors = 0;
        } catch (Mp3FormatException failure) {
            throw failure;
        } catch (Exception failure) {
            // JLayer can throw unchecked exceptions on damaged main data; keep the timeline with silence.
            decodeErrors++;
            if (++consecutiveErrors > MAX_CONSECUTIVE_ERRORS) throw new IOException("Audio data is damaged", failure);
        } finally {
            bitstream.closeFrame();
        }
        Arrays.fill(frame, produced, frame.length, (short) 0);
        frameLength = frame.length;
        nextFrame++;
        return true;
    }

    @Override
    public void close() throws IOException {
        if (closed) return;
        closed = true;
        try {
            if (bitstream != null) bitstream.close();
        } catch (BitstreamException ignored) {
            // The channel below is the owned resource.
        } finally {
            channel.close();
        }
    }

    /** Presents only indexed frame bytes to JLayer, so it never parses tags or junk between frames. */
    private static final class FrameFeed extends InputStream {
        private final FrameScanner scanner;
        private final byte[] bytes = new byte[FrameHeader.MAX_FRAME_LENGTH];
        private long remaining;
        private int position;
        private int length;

        FrameFeed(FrameScanner scanner, long frames) {
            this.scanner = scanner;
            this.remaining = frames;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) == 1 ? one[0] & 0xFF : -1;
        }

        @Override
        public int read(byte[] target, int offset, int count) throws IOException {
            if (count == 0) return 0;
            if (position == length) {
                if (remaining <= 0) return -1;
                FrameHeader header = scanner.next();
                if (header == null) {
                    remaining = 0;
                    return -1;
                }
                scanner.copyFrame(bytes);
                remaining--;
                position = 0;
                length = header.frameLength();
            }
            int copied = Math.min(count, length - position);
            System.arraycopy(bytes, position, target, offset, copied);
            position += copied;
            return copied;
        }
    }
}
