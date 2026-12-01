package io.github.rnpmat08.minigames.client.music.audio;

import io.github.rnpmat08.minigames.client.music.LocalAudioTransport;
import io.github.rnpmat08.minigames.client.music.MediaProbe;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Local MP3 transport. Client-thread state machine over one output; a single worker thread indexes,
 * seeks and primes each request. A finished preparation is published back through {@code clientExecutor}
 * and attached only if it is still the live request; otherwise it is closed without reaching the output.
 *
 * <p>The output exposes no per-instance pause or played-sample cursor, so pause captures the clock-derived
 * position and releases the output, and resume prepares a fresh stream at that position. Played position is
 * the start position plus the elapsed clock since the output's first read, bounded by delivered PCM and
 * the end of the request or track.
 */
final class StreamingAudioTransport implements LocalAudioTransport {
    private final AudioOutput output;
    private final Executor clientExecutor;
    private final LongSupplier clock;
    private final Mp3Limits limits;
    private final ThreadPoolExecutor worker;

    // Client-thread state.
    private long generation;
    private State state = State.IDLE;
    private Path asset;
    private MediaProbe.Format format;
    private long positionMillis;
    private long endMillis = NO_END;
    private String error;
    private float gain = 1.0F;
    private Request pending;
    private Active active;
    private boolean closed;

    // Worker-thread state: the index of the most recent asset, reused for seek and resume.
    private Path cachedPath;
    private Mp3Index cachedIndex;

    StreamingAudioTransport(AudioOutput output, Executor clientExecutor, LongSupplier clock, Mp3Limits limits) {
        this.output = Objects.requireNonNull(output);
        this.clientExecutor = Objects.requireNonNull(clientExecutor);
        this.clock = Objects.requireNonNull(clock);
        this.limits = Objects.requireNonNull(limits);
        this.worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(), task -> {
            Thread thread = new Thread(task, "Minigames music preparation");
            thread.setDaemon(true);
            return thread;
        });
    }

    @Override
    public void play(long generation, Path asset, MediaProbe.Format format, long positionMillis, long endMillis) {
        if (generation <= 0) throw new IllegalArgumentException("Generation must be positive");
        if (endMillis < 0) throw new IllegalArgumentException("End must not be negative");
        Objects.requireNonNull(asset);
        Objects.requireNonNull(format);
        release();
        this.generation = generation;
        this.asset = asset;
        this.format = format;
        this.endMillis = endMillis;
        this.positionMillis = Math.clamp(positionMillis, 0, lastMillis());
        if (closed) {
            fail("Audio playback is shut down");
            return;
        }
        prepare();
    }

    @Override
    public void seek(long positionMillis) {
        if (closed || format == null) return;
        long target = Math.clamp(positionMillis, 0, lastMillis());
        switch (state) {
            case PLAYING, PREPARING -> {
                release();
                this.positionMillis = target;
                prepare();
            }
            case PAUSED -> this.positionMillis = target;
            case ENDED -> {
                // Seeking a finished track stages it without restarting; resume plays from the target.
                this.positionMillis = target;
                state = State.PAUSED;
            }
            default -> { }
        }
    }

    @Override
    public void pause() {
        if (state == State.PLAYING) {
            positionMillis = currentPosition();
            release();
            state = State.PAUSED;
        } else if (state == State.PREPARING) {
            release();
            state = State.PAUSED;
        }
    }

    @Override
    public void resume() {
        if (state == State.PAUSED && !closed) {
            error = null;
            prepare();
        }
    }

    @Override
    public void setGain(float gain) {
        this.gain = Float.isNaN(gain) ? 0.0F : Math.clamp(gain, 0.0F, 1.0F);
        if (active != null) active.handle.setGain(this.gain);
    }

    @Override
    public Snapshot snapshot() {
        refresh();
        return new Snapshot(generation, state, currentPosition(), format == null ? 0 : format.durationMillis(), error);
    }

    @Override
    public void stop() {
        release();
        state = State.IDLE;
        asset = null;
        format = null;
        positionMillis = 0;
        endMillis = NO_END;
        error = null;
    }

    @Override
    public void close() {
        if (closed) return;
        stop();
        closed = true;
        worker.shutdownNow();
        try {
            worker.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** True once close has finished and no preparation can run. For lifecycle checks. */
    boolean workerTerminated() {
        return worker.isTerminated();
    }

    private void prepare() {
        state = State.PREPARING;
        error = null;
        Request request = new Request(asset, format, positionMillis, endMillis);
        pending = request;
        try {
            request.future = worker.submit(() -> run(request));
        } catch (RejectedExecutionException rejected) {
            pending = null;
            fail("Audio playback is shut down");
        }
    }

    /** Worker thread: index (cached per asset), seek with preroll and prime the first frame. */
    private void run(Request request) {
        Mp3PcmStream stream = null;
        try {
            Mp3Index index = index(request.asset, request);
            if (index.sampleRate() != request.format.sampleRate() || index.channels() != request.format.channels()) {
                throw new Mp3FormatException("Audio file format changed since it was imported");
            }
            Mp3PcmDecoder decoder = new Mp3PcmDecoder(request.asset, index, limits, request::cancelled);
            try {
                long position = Math.min(request.positionMillis, index.durationMillis());
                long sample = position * index.sampleRate() / 1000;
                decoder.seekToSample(sample);
                long end = request.endMillis >= index.durationMillis() ? Long.MAX_VALUE
                        : request.endMillis * index.sampleRate() / 1000;
                stream = new Mp3PcmStream(decoder, index.sampleRate(), sample, end, clock);
            } finally {
                if (stream == null) decoder.close();
            }
            if (!request.offer(stream)) return;
            stream = null;
            clientExecutor.execute(() -> attach(request));
        } catch (CancellationException ignored) {
            // A newer request or stop superseded this one.
        } catch (IOException | RuntimeException failure) {
            String message = failure instanceof Mp3FormatException ? failure.getMessage() : "Audio file could not be read";
            if (!request.cancelled()) clientExecutor.execute(() -> failed(request, message));
        } finally {
            if (stream != null) stream.close();
        }
    }

    private Mp3Index index(Path file, Request request) throws IOException {
        if (cachedIndex != null && file.equals(cachedPath)) {
            BasicFileAttributes attributes = Mp3Index.checkedAttributes(file, limits);
            if (cachedIndex.matches(attributes)) return cachedIndex;
        }
        cachedIndex = null;
        Mp3Index index = Mp3Index.scan(file, limits, request::cancelled);
        cachedPath = file;
        cachedIndex = index;
        return index;
    }

    /** Client thread: hand a prepared stream to the output only if its request is still live. */
    private void attach(Request request) {
        Mp3PcmStream stream = request.take();
        if (request != pending || closed) {
            if (stream != null) stream.close();
            return;
        }
        pending = null;
        if (stream == null) return;
        // The persisted duration was measured at import and may come from an older decoder.
        format = new MediaProbe.Format(stream.durationMillis(), format.sampleRate(), format.channels());
        AudioOutput.Handle handle;
        try {
            handle = output.start(stream, gain);
        } catch (RuntimeException failure) {
            handle = null;
        }
        if (handle == null) {
            stream.close();
            fail("Audio output is unavailable");
            return;
        }
        active = new Active(stream, handle);
        state = State.PLAYING;
    }

    private void failed(Request request, String message) {
        if (request != pending || closed) return;
        pending = null;
        fail(message);
    }

    private void fail(String message) {
        release();
        state = State.FAILED;
        error = message;
    }

    /** Observes the output: natural end, a decode failure, or loss of the channel to a stop or reload. */
    private void refresh() {
        if (state != State.PLAYING || active == null || active.handle.active()) return;
        Mp3PcmStream stream = active.stream;
        long position = currentPosition();
        String failure = stream.failure();
        boolean exhausted = stream.exhausted();
        release();
        if (failure != null) {
            positionMillis = position;
            state = State.FAILED;
            error = failure;
        } else if (exhausted) {
            positionMillis = lastMillis();
            state = State.ENDED;
        } else {
            positionMillis = position;
            state = State.PAUSED;
            error = "Audio output was interrupted";
        }
    }

    private long currentPosition() {
        if (state != State.PLAYING || active == null) return positionMillis;
        Mp3PcmStream stream = active.stream;
        long first = stream.firstReadNanos();
        if (first == Mp3PcmStream.NOT_READ) return stream.startMillis();
        long elapsed = Math.max(0, clock.getAsLong() - first) / 1_000_000;
        long bound = Math.min(lastMillis(), Math.max(stream.startMillis(), stream.deliveredMillis()));
        return Math.min(stream.startMillis() + elapsed, bound);
    }

    /** Where this request ends: its own end, or the track's if that comes first. */
    private long lastMillis() {
        return Math.min(format.durationMillis(), endMillis);
    }

    /** Invalidates pending preparation and stops and closes any live output. Idempotent. */
    private void release() {
        if (pending != null) {
            pending.cancel();
            worker.purge();
            pending = null;
        }
        if (active != null) {
            Active previous = active;
            active = null;
            previous.handle.stop();
            previous.stream.close();
        }
    }

    private record Active(Mp3PcmStream stream, AudioOutput.Handle handle) { }

    /** Ownership handshake for a prepared stream between the worker and the client thread. */
    private static final class Request {
        final Path asset;
        final MediaProbe.Format format;
        final long positionMillis;
        final long endMillis;
        volatile Future<?> future;
        private volatile boolean cancelled;
        private Mp3PcmStream prepared;

        Request(Path asset, MediaProbe.Format format, long positionMillis, long endMillis) {
            this.asset = asset;
            this.format = format;
            this.positionMillis = positionMillis;
            this.endMillis = endMillis;
        }

        boolean cancelled() {
            return cancelled;
        }

        synchronized boolean offer(Mp3PcmStream stream) {
            if (cancelled) return false;
            prepared = stream;
            return true;
        }

        synchronized Mp3PcmStream take() {
            Mp3PcmStream stream = prepared;
            prepared = null;
            return stream;
        }

        void cancel() {
            Mp3PcmStream orphan;
            synchronized (this) {
                cancelled = true;
                orphan = prepared;
                prepared = null;
            }
            if (orphan != null) orphan.close();
            Future<?> running = future;
            if (running != null) running.cancel(false);
        }
    }
}
