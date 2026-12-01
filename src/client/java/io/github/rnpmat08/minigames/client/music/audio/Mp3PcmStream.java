package io.github.rnpmat08.minigames.client.music.audio;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;
import javax.sound.sampled.AudioFormat;
import net.minecraft.client.sounds.AudioStream;

/**
 * A prepared, already-positioned PCM stream handed to Minecraft's streaming channel. Reads run on the
 * sound executor and decode at most one bounded buffer per call into a reused direct buffer. Close is
 * idempotent and may race with reads; a closed or exhausted stream returns empty buffers.
 */
final class Mp3PcmStream implements AudioStream {
    static final long NOT_READ = Long.MIN_VALUE;
    /** Upper bound for one read: two seconds at 48 kHz stereo. Minecraft requests one second. */
    static final int MAX_READ_BYTES = 2 * 48_000 * 2 * 2;
    private static final AtomicInteger OPEN = new AtomicInteger();

    private final Mp3PcmDecoder decoder;
    private final AudioFormat format;
    private final LongSupplier clock;
    private final int frameBytes;
    private final long startSample;
    private final long endSample;
    private final int sampleRate;
    private ByteBuffer output = ByteBuffer.allocateDirect(0);
    private short[] samples = new short[0];
    private boolean closed;
    private volatile long firstReadNanos = NOT_READ;
    private volatile long deliveredSamples;
    private volatile boolean exhausted;
    private volatile String failure;

    Mp3PcmStream(Mp3PcmDecoder decoder, int sampleRate, long startSample, LongSupplier clock) {
        this(decoder, sampleRate, startSample, Long.MAX_VALUE, clock);
    }

    /** Ends cleanly before {@code endSample}, or at the end of the track if that comes first. */
    Mp3PcmStream(Mp3PcmDecoder decoder, int sampleRate, long startSample, long endSample, LongSupplier clock) {
        this.decoder = decoder;
        this.sampleRate = sampleRate;
        this.startSample = startSample;
        this.endSample = endSample;
        this.clock = clock;
        this.format = new AudioFormat(sampleRate, 16, decoder.channels(), true, false);
        this.frameBytes = 2 * decoder.channels();
        OPEN.incrementAndGet();
    }

    /** Streams created and not yet closed, across all transports. Diagnostics and leak checks only. */
    static int openCount() {
        return OPEN.get();
    }

    @Override
    public AudioFormat getFormat() {
        return format;
    }

    @Override
    public synchronized ByteBuffer read(int size) {
        if (firstReadNanos == NOT_READ) firstReadNanos = clock.getAsLong();
        int bytes = Math.clamp(size, 0, MAX_READ_BYTES) / frameBytes * frameBytes;
        if (output.capacity() < bytes) output = ByteBuffer.allocateDirect(bytes).order(ByteOrder.LITTLE_ENDIAN);
        output.clear().limit(0);
        if (closed || exhausted || bytes == 0) return output;
        long left = Math.max(0, endSample - startSample - deliveredSamples);
        int count = (int) Math.min(bytes / 2, Math.min(left, MAX_READ_BYTES) * decoder.channels());
        if (samples.length < count) samples = new short[count];
        int written;
        try {
            written = count == 0 ? -1 : decoder.read(samples, 0, count);
        } catch (IOException | RuntimeException error) {
            failure = error.getMessage() == null ? "Audio decoding failed" : error.getMessage();
            written = -1;
        }
        if (written <= 0) {
            exhausted = true;
            return output;
        }
        output.limit(written * 2);
        for (int i = 0; i < written; i++) output.putShort(i * 2, samples[i]);
        deliveredSamples += written / decoder.channels();
        return output;
    }

    /** Clock reading at Minecraft's first read, which immediately precedes the channel starting. */
    long firstReadNanos() {
        return firstReadNanos;
    }

    long startMillis() {
        return startSample * 1000 / sampleRate;
    }

    long durationMillis() {
        return decoder.durationMillis();
    }

    /** Track time just past the last sample handed to the output. */
    long deliveredMillis() {
        return (startSample + deliveredSamples) * 1000 / sampleRate;
    }

    /** True only after a read reached the stream's end (or failed). */
    boolean exhausted() {
        return exhausted;
    }

    String failure() {
        return failure;
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        // Not marked exhausted: an engine-side close (reload, device loss) is an interruption, not an end.
        closed = true;
        OPEN.decrementAndGet();
        try {
            decoder.close();
        } catch (IOException ignored) {
            // Nothing further to release.
        }
    }
}
