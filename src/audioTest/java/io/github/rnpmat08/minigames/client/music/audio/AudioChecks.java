package io.github.rnpmat08.minigames.client.music.audio;

import io.github.rnpmat08.minigames.client.music.LocalAudioTransport;
import io.github.rnpmat08.minigames.client.music.LocalAudioTransport.State;
import io.github.rnpmat08.minigames.client.music.MediaProbe;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.sound.v1.FabricSoundInstance;

/**
 * Headless MP3 backend checks. The default mode is self-contained. An explicit fixture directory
 * selects the recorded-tone and long-seek checks and requires all fixture files.
 */
public final class AudioChecks {
    private static final int MPEG1 = FrameHeader.MPEG1;
    private static final int MPEG2 = FrameHeader.MPEG2;
    private static final int MPEG25 = FrameHeader.MPEG25;
    private static final int STEREO_44K = SyntheticMp3.header(MPEG1, 0, 9, false, false);
    private static final BooleanSupplier LIVE = () -> false;

    private static Path temp;

    private AudioChecks() { }

    public static void main(String[] args) throws Exception {
        temp = Files.createTempDirectory("minigames-audio-checks");
        try {
            if (args.length == 0) {
                headers();
                syntheticFormats();
                fileBounds();
                tagsAndResync();
                streamContract();
            boundedPlayback();
                placeholderResource();
                transportLifecycle();
            } else if (args.length == 1) {
                Path fixtures = Path.of(args[0]);
                for (String name : new String[]{"cbr.mp3", "vbr.mp3", "long.mp3", "silence.mp3", "corrupt.mp3"}) {
                    Path file = fixtures.resolve(name);
                    if (!Files.isRegularFile(file)) throw new IOException("Missing audio fixture: " + file);
                }
                fixtureProbes(fixtures);
                fixtureMarkersAndSeek(fixtures);
            } else {
                throw new IllegalArgumentException("Expected at most one audio fixture directory");
            }
            check(Mp3PcmStream.openCount() == 0, "Every stream was closed");
            System.out.println(args.length == 0 ? "Audio backend checks passed." : "Audio fixture checks passed.");
        } finally {
            try (Stream<Path> files = Files.walk(temp)) {
                files.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
            }
        }
    }

    private static void headers() {
        FrameHeader cbr = FrameHeader.parse(SyntheticMp3.header(MPEG1, 0, 9, false, false));
        equal(cbr.frameLength(), 417, "MPEG-1 128 kbit/s 44.1 kHz frame length");
        equal(FrameHeader.parse(SyntheticMp3.header(MPEG1, 0, 9, false, true)).frameLength(), 418, "Padded frame length");
        FrameHeader low = FrameHeader.parse(SyntheticMp3.header(MPEG2, 0, 8, true, false));
        equal(low.sampleRate(), 22050, "MPEG-2 sample rate");
        equal(low.samplesPerFrame(), 576, "MPEG-2 samples per frame");
        equal(low.channels(), 1, "Mono channel count");
        FrameHeader lowest = FrameHeader.parse(SyntheticMp3.header(MPEG25, 2, 1, true, false));
        equal(lowest.sampleRate(), 8000, "MPEG-2.5 sample rate");
        equal(lowest.frameLength(), 72, "MPEG-2.5 8 kbit/s frame length");
        int valid = SyntheticMp3.header(MPEG1, 0, 9, false, false);
        check(FrameHeader.parse(valid & ~(3 << 17) | 3 << 17) == null, "Layer I is rejected");
        check(FrameHeader.parse(valid & ~(0xF << 12)) == null, "Free-format bitrate is rejected");
        check(FrameHeader.parse(valid | 0xF << 12) == null, "Reserved bitrate is rejected");
        check(FrameHeader.parse(valid | 3 << 10) == null, "Reserved sample rate is rejected");
        check(FrameHeader.parse(valid & ~(3 << 19) | 1 << 19) == null, "Reserved version is rejected");
        check(FrameHeader.parse(0) == null, "Missing sync is rejected");
    }

    private static void syntheticFormats() throws IOException {
        int[][] layouts = {{MPEG1, 0, 9, 0}, {MPEG1, 1, 14, 0}, {MPEG2, 0, 8, 1}, {MPEG2, 2, 1, 0}, {MPEG25, 2, 1, 1}, {MPEG25, 0, 5, 0}};
        for (int[] layout : layouts) {
            int header = SyntheticMp3.header(layout[0], layout[1], layout[2], layout[3] == 1, false);
            FrameHeader parsed = FrameHeader.parse(header);
            int frames = 300;
            Path file = write("synthetic.mp3", new SyntheticMp3().infoFrame(header).frames(header, frames).bytes());
            MediaProbe.Format format = new Mp3MediaProbe().inspect(file);
            long samples = (long) frames * parsed.samplesPerFrame();
            String label = parsed.sampleRate() + " Hz/" + parsed.channels() + "ch";
            equal(format.sampleRate(), parsed.sampleRate(), label + " sample rate");
            equal(format.channels(), parsed.channels(), label + " channels");
            equal(format.durationMillis(), samples * 1000 / parsed.sampleRate(), label + " duration excludes the Info frame");
            Mp3Index index = Mp3Index.scan(file, Mp3Limits.DEFAULT, LIVE);
            try (Mp3PcmDecoder decoder = new Mp3PcmDecoder(file, index, Mp3Limits.DEFAULT, LIVE)) {
                decoder.seekToSample(0);
                short[] pcm = decodeAll(decoder, parsed.channels());
                equal(pcm.length, (int) (samples * parsed.channels()), label + " decodes every frame");
                check(allZero(pcm), label + " silence decodes to silence");
                long target = samples / 3 + 17;
                decoder.seekToSample(target);
                equal(decodeAll(decoder, parsed.channels()).length, (int) ((samples - target) * parsed.channels()), label + " seek lands on the exact sample");
            }
        }
    }

    private static void fileBounds() throws IOException {
        Mp3MediaProbe probe = new Mp3MediaProbe();
        rejects(probe, write("empty.mp3", new byte[0]), "Audio file is empty");
        rejects(probe, temp.resolve("missing.mp3"), "Audio file is missing");
        Path directory = Files.createDirectories(temp.resolve("folder.mp3"));
        rejects(probe, directory, "Audio source is not a regular file");
        byte[] audio = new SyntheticMp3().frames(STEREO_44K, 200).bytes();
        Path ordinary = write("bounded.mp3", audio);
        rejects(new Mp3MediaProbe(new Mp3Limits(audio.length - 1, 3_600_000, 1 << 20, 4096)), ordinary, "Audio file exceeds the size limit");
        rejects(new Mp3MediaProbe(new Mp3Limits(1 << 20, 1000, 1 << 20, 4096)), ordinary, "Track exceeds the duration limit");
        rejects(probe, write("text.mp3", "ID3 not really an mp3\n".getBytes(StandardCharsets.US_ASCII)), null);
        rejects(probe, write("noise.mp3", noise(256 << 10, 7)), "No MP3 audio frames found");
        rejects(probe, write("one-header.mp3", Arrays.copyOf(SyntheticMp3.frame(STEREO_44K), 200)), "No MP3 audio frames found");
    }

    private static void tagsAndResync() throws IOException {
        Mp3MediaProbe probe = new Mp3MediaProbe();
        byte[] audio = new SyntheticMp3().frames(STEREO_44K, 120).bytes();
        long expected = new Mp3MediaProbe().inspect(write("plain.mp3", audio)).durationMillis();

        byte[] tagged = new SyntheticMp3().id3v2(3, 5000, false).id3v2(4, 700, true).raw(audio).ape(300).id3v1().bytes();
        Path taggedFile = write("tagged.mp3", tagged);
        equal(probe.inspect(taggedFile).durationMillis(), expected, "Tags and sync-like tag bytes do not change the timeline");
        Mp3Index index = Mp3Index.scan(taggedFile, Mp3Limits.DEFAULT, LIVE);
        equal(index.audioStart, 10L + 5000 + 10 + 700 + 10, "Leading tags are skipped by declared size");
        equal(index.audioEnd, (long) tagged.length - 128 - 332, "Trailing ID3v1 and APE tags are trimmed");
        equal(index.skippedBytes, 0L, "No resynchronization inside tagged audio");

        byte[] oversized = new SyntheticMp3().raw(SyntheticMp3.id3Header(3, 200_000_000, 0)).raw(audio).bytes();
        rejects(probe, write("huge-tag.mp3", oversized), "Metadata tags exceed the size limit");
        byte[] pastEnd = new SyntheticMp3().raw(SyntheticMp3.id3Header(3, audio.length + 100, 0)).raw(audio).bytes();
        rejects(probe, write("past-end.mp3", pastEnd), "Metadata tag extends past the audio");
        byte[] malformed = SyntheticMp3.id3Header(3, 100, 0);
        malformed[7] = (byte) 0x80;
        rejects(probe, write("malformed-tag.mp3", new SyntheticMp3().raw(malformed).raw(audio).bytes()), "Malformed ID3 tag");
        rejects(new Mp3MediaProbe(new Mp3Limits(1 << 20, 3_600_000, 1000, 4096)),
                write("tag-limit.mp3", new SyntheticMp3().id3v2(3, 2000, false).raw(audio).bytes()), "Metadata tags exceed the size limit");
        byte[] badApe = new SyntheticMp3().raw(audio).ape(0).bytes();
        ByteBuffer.wrap(badApe).order(ByteOrder.LITTLE_ENDIAN).putInt(badApe.length - 32 + 12, 8);
        rejects(probe, write("bad-ape.mp3", badApe), "Malformed APE tag");

        byte[] junky = new SyntheticMp3().frames(STEREO_44K, 60).raw(noise(3000, 3)).frames(STEREO_44K, 60).bytes();
        Mp3Index resynced = Mp3Index.scan(write("junk.mp3", junky), Mp3Limits.DEFAULT, LIVE);
        equal(resynced.frameCount, 120L, "Junk between frames is skipped without losing frames");
        check(resynced.skippedBytes >= 3000, "Skipped junk is measured");
        byte[] farJunk = new SyntheticMp3().frames(STEREO_44K, 60).raw(noise(10_000, 4)).frames(STEREO_44K, 60).bytes();
        equal(Mp3Index.scan(write("far-junk.mp3", farJunk), new Mp3Limits(1 << 20, 3_600_000, 1 << 20, 4096), LIVE).frameCount,
                60L, "Resynchronization is bounded");
        byte[] truncated = Arrays.copyOf(audio, audio.length - 100);
        equal(Mp3Index.scan(write("truncated.mp3", truncated), Mp3Limits.DEFAULT, LIVE).frameCount, 119L, "A truncated final frame is dropped");
        int mono = SyntheticMp3.header(MPEG1, 0, 9, true, false);
        byte[] switching = new SyntheticMp3().frames(STEREO_44K, 60).frames(mono, 60).bytes();
        equal(Mp3Index.scan(write("switch.mp3", switching), Mp3Limits.DEFAULT, LIVE).frameCount, 60L, "A channel-layout change ends the track");
    }

    private static void streamContract() throws IOException {
        Path file = write("stream.mp3", new SyntheticMp3().frames(STEREO_44K, 100).bytes());
        Mp3Index index = Mp3Index.scan(file, Mp3Limits.DEFAULT, LIVE);
        AtomicLong clock = new AtomicLong(5_000_000);
        Mp3PcmDecoder decoder = new Mp3PcmDecoder(file, index, Mp3Limits.DEFAULT, LIVE);
        decoder.seekToSample(0);
        Mp3PcmStream stream = new Mp3PcmStream(decoder, index.sampleRate(), 0, clock::get);
        equal(stream.getFormat().getChannels(), 2, "Stream channel count");
        check(!stream.getFormat().isBigEndian() && stream.getFormat().getSampleSizeInBits() == 16, "Little-endian 16-bit PCM");
        check(stream.firstReadNanos() == Mp3PcmStream.NOT_READ, "Clock waits for the first read");
        ByteBuffer first = stream.read(1001);
        check(first.isDirect(), "Read buffers are direct for OpenAL");
        equal(first.remaining(), 1000, "Reads are aligned to whole sample frames");
        equal(stream.firstReadNanos(), 5_000_000L, "First read anchors the clock");
        ByteBuffer capped = stream.read(Integer.MAX_VALUE);
        check(capped.remaining() <= Mp3PcmStream.MAX_READ_BYTES, "Read size is bounded");
        while (stream.read(176_400).hasRemaining()) {
            // Drain to EOF.
        }
        check(stream.exhausted() && stream.failure() == null, "Natural end is clean");
        equal(stream.deliveredMillis(), index.durationMillis(), "Delivered PCM covers the whole timeline");
        stream.close();
        stream.close();
        check(!stream.read(4).hasRemaining(), "A closed stream reads as empty");
    }

    private static void boundedPlayback() throws Exception {
        Path file = write("range.mp3", new SyntheticMp3().frames(STEREO_44K, 462).bytes());
        MediaProbe.Format format = new Mp3MediaProbe().inspect(file);
        Harness h = new Harness();
        h.transport.play(1, file, format, 2_000, 4_500);
        h.await(State.PLAYING);
        FakeOutput.FakeHandle handle = h.output.last();
        handle.pump(1);
        h.clock.addAndGet(500_000_000L);
        equal(h.snapshot().positionMillis(), 2_500L, "Range position stays on the source timeline");
        handle.pumpToEnd();
        equal(handle.bytesRead, 4_500L * 44_100 / 1000 * 4 - 2_000L * 44_100 / 1000 * 4, "A range ends at its exact sample");
        LocalAudioTransport.Snapshot ended = h.snapshot();
        check(ended.state() == State.ENDED && ended.positionMillis() == 4_500 && ended.durationMillis() == format.durationMillis(),
                "A drained range is a natural end at its own end");

        h.transport.play(2, file, format, 2_000, 4_500);
        h.await(State.PLAYING);
        h.output.last().pump(3);
        h.clock.addAndGet(60_000_000_000L);
        equal(h.snapshot().positionMillis(), 4_500L, "Position never passes the range");
        h.transport.seek(9_000);
        equal(h.snapshot().positionMillis(), 4_500L, "Seek is bounded by the range");
        h.await(State.PLAYING);
        h.output.last().pumpToEnd();
        equal(h.output.last().bytesRead, 0L, "A seek to the end delivers nothing");
        check(h.snapshot().state() == State.ENDED, "A seek to the end of the range ends");

        h.transport.play(3, file, format, 2_000, 4_500);
        h.await(State.PLAYING);
        h.output.last().pump(1);
        h.transport.pause();
        h.transport.seek(4_000);
        h.transport.resume();
        h.await(State.PLAYING);
        h.output.last().pumpToEnd();
        equal(h.output.last().bytesRead, 4_500L * 44_100 / 1000 * 4 - 4_000L * 44_100 / 1000 * 4, "Seek and resume keep the range's end");
        h.snapshot();

        for (long end : new long[]{format.durationMillis(), format.durationMillis() + 5_000, LocalAudioTransport.NO_END}) {
            h.transport.play(4, file, format, 0, end);
            h.await(State.PLAYING);
            h.output.last().pumpToEnd();
            equal(h.output.last().bytesRead, 462L * 1152 * 4, "An end at or past the track keeps its last samples");
            equal(h.snapshot().positionMillis(), format.durationMillis(), "A full track ends at its duration");
        }
        h.transport.play(5, file, format, 0);
        h.await(State.PLAYING);
        h.output.last().pumpToEnd();
        equal(h.output.last().bytesRead, 462L * 1152 * 4, "A range does not leak into the next request");
        h.transport.close();
        equal(Mp3PcmStream.openCount(), 0, "Ranged streams are closed");
    }

    private static void placeholderResource() throws IOException {
        try (var in = AudioChecks.class.getClassLoader().getResourceAsStream("assets/minigames/sounds.json")) {
            check(in != null, "sounds.json is on the client classpath");
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8).replaceAll("\\s", "");
            check(json.contains("\"" + MinecraftAudioOutput.STREAM_SOUND.getPath() + "\""), "Stream sound event is declared");
            check(json.contains("\"name\":\"" + FabricSoundInstance.EMPTY_SOUND + "\""), "Placeholder uses Fabric's empty sound");
            check(json.contains("\"stream\":true"), "Placeholder is streamed");
        }
    }

    private static void fixtureProbes(Path fixtures) throws IOException {
        Mp3MediaProbe probe = new Mp3MediaProbe();
        MediaProbe.Format cbr = probe.inspect(fixtures.resolve("cbr.mp3"));
        MediaProbe.Format vbr = probe.inspect(fixtures.resolve("vbr.mp3"));
        long started = System.nanoTime();
        MediaProbe.Format longTrack = probe.inspect(fixtures.resolve("long.mp3"));
        long longProbeMs = (System.nanoTime() - started) / 1_000_000;
        MediaProbe.Format silence = probe.inspect(fixtures.resolve("silence.mp3"));
        System.out.println("Probe cbr=" + cbr + " vbr=" + vbr + " long=" + longTrack + " (" + longProbeMs + " ms) silence=" + silence);
        check(cbr.channels() == 1 && cbr.sampleRate() == 44100, "CBR fixture is mono 44.1 kHz");
        check(vbr.channels() == 2 && vbr.sampleRate() == 44100, "VBR fixture is stereo 44.1 kHz");
        check(Math.abs(cbr.durationMillis() - 12_000) <= 100 && Math.abs(vbr.durationMillis() - 12_000) <= 100, "Short fixtures last about 12 s");
        check(Math.abs(longTrack.durationMillis() - 1_800_000) <= 200, "Long fixture lasts about 30 min");
        check(Math.abs(silence.durationMillis() - 2_000) <= 100, "Silence fixture lasts about 2 s");
        rejects(probe, fixtures.resolve("corrupt.mp3"), null);

        byte[] damaged = Files.readAllBytes(fixtures.resolve("vbr.mp3"));
        Random random = new Random(11);
        for (int i = 0; i < 400; i++) damaged[damaged.length / 4 + random.nextInt(damaged.length / 2)] = (byte) random.nextInt();
        Path damagedFile = write("damaged.mp3", damaged);
        try {
            MediaProbe.Format format = probe.inspect(damagedFile);
            Mp3Index index = Mp3Index.scan(damagedFile, Mp3Limits.DEFAULT, LIVE);
            try (Mp3PcmDecoder decoder = new Mp3PcmDecoder(damagedFile, index, Mp3Limits.DEFAULT, LIVE)) {
                decoder.seekToSample(0);
                int length = decodeAll(decoder, format.channels()).length;
                check(length <= index.totalSamples() * format.channels(), "Damaged audio never exceeds its indexed timeline");
            }
            System.out.println("Damaged VBR copy accepted: " + format + ", skipped " + index.skippedBytes + " bytes");
        } catch (Mp3FormatException rejected) {
            System.out.println("Damaged VBR copy rejected: " + rejected.getMessage());
        }
    }

    private static void fixtureMarkersAndSeek(Path fixtures) throws IOException {
        for (String name : new String[] {"cbr.mp3", "vbr.mp3"}) {
            Path file = fixtures.resolve(name);
            Mp3Index index = Mp3Index.scan(file, Mp3Limits.DEFAULT, LIVE);
            try (Mp3PcmDecoder decoder = new Mp3PcmDecoder(file, index, Mp3Limits.DEFAULT, LIVE)) {
                decoder.seekToSample(0);
                short[] all = decodeAll(decoder, index.channels());
                equal(all.length, (int) (index.totalSamples() * index.channels()), name + " sequential decode matches the index");
                int[] expected = {440, 880, 1320};
                for (int i = 0; i < 3; i++) {
                    double hz = frequency(all, index.channels(), index.sampleRate(), 2000 + 4000 * i, 200);
                    check(Math.abs(hz - expected[i]) <= expected[i] * 0.03, name + " marker at " + (2 + 4 * i) + " s is " + hz + " Hz");
                }
                double after = frequency(all, index.channels(), index.sampleRate(), 4100, 200);
                check(Math.abs(after - 880) <= 30, name + " transition is near 4 s");
                for (long ms : new long[] {0, 5000, 4013, 11_900}) {
                    long sample = ms * index.sampleRate() / 1000;
                    decoder.seekToSample(sample);
                    short[] window = read(decoder, index.channels(), index.sampleRate() / 5);
                    int from = (int) (sample * index.channels());
                    short[] reference = Arrays.copyOfRange(all, from, Math.min(all.length, from + window.length));
                    check(Arrays.equals(window, reference), name + " indexed seek to " + ms + " ms is sample-identical");
                }
            }
        }
        Path file = fixtures.resolve("long.mp3");
        Mp3Index index = Mp3Index.scan(file, Mp3Limits.DEFAULT, LIVE);
        long sample = 1_790_000L * index.sampleRate() / 1000;
        try (Mp3PcmDecoder sequential = new Mp3PcmDecoder(file, index, Mp3Limits.DEFAULT, LIVE);
             Mp3PcmDecoder indexed = new Mp3PcmDecoder(file, index, Mp3Limits.DEFAULT, LIVE)) {
            long started = System.nanoTime();
            sequential.seekToSample(0);
            skip(sequential, sample * index.channels());
            long sequentialMs = (System.nanoTime() - started) / 1_000_000;
            short[] reference = read(sequential, index.channels(), index.sampleRate() / 5);
            started = System.nanoTime();
            indexed.seekToSample(sample);
            long seekMicros = (System.nanoTime() - started) / 1000;
            short[] window = read(indexed, index.channels(), index.sampleRate() / 5);
            check(Arrays.equals(window, reference), "Long fixture indexed seek at 29:50 is sample-identical");
            long remaining = skip(sequential, Long.MAX_VALUE) / index.channels() + (sample + index.sampleRate() / 5);
            equal(remaining, index.totalSamples(), "Long fixture sequential decode matches the index");
            double hz = frequency(window, index.channels(), index.sampleRate(), 0, 200);
            check(Math.abs(hz - 660) <= 20, "Long fixture tone at 29:50 is " + hz + " Hz");
            System.out.println("Long seek 29:50: sequential " + sequentialMs + " ms, indexed " + seekMicros + " us, anchors "
                    + index.anchorCount());
        }
        long started = System.nanoTime();
        try (Mp3PcmDecoder decoder = new Mp3PcmDecoder(file, index, Mp3Limits.DEFAULT, LIVE)) {
            decoder.seekToSample(600L * index.sampleRate());
            read(decoder, index.channels(), index.sampleRate() * 10);
        }
        System.out.println("Decode cost: " + (System.nanoTime() - started) / 10_000_000.0 + " ms per second of stereo audio");
    }

    private static void transportLifecycle() throws Exception {
        Path cbr = write("lifecycle-cbr.mp3", new SyntheticMp3().frames(STEREO_44K, 462).bytes());
        int lowerBitrate = SyntheticMp3.header(MPEG1, 0, 8, false, false);
        Path vbr = write("lifecycle-vbr.mp3",
                new SyntheticMp3().frames(STEREO_44K, 232).frames(lowerBitrate, 230).bytes());
        Path longFile = write("lifecycle-long.mp3", new SyntheticMp3().frames(STEREO_44K, 1000).bytes());
        Path corrupt = write("lifecycle-corrupt.mp3", new byte[]{1, 2, 3});
        Mp3MediaProbe probe = new Mp3MediaProbe();
        MediaProbe.Format cbrFormat = probe.inspect(cbr);
        MediaProbe.Format vbrFormat = probe.inspect(vbr);
        MediaProbe.Format longFormat = probe.inspect(longFile);
        Harness h = new Harness();

        h.transport.play(1, vbr, vbrFormat, 0);
        equal(h.snapshot().state(), State.PREPARING, "Play prepares off-thread");
        h.await(State.PLAYING);
        equal(h.output.started.size(), 1, "One output started");
        FakeOutput.FakeHandle handle = h.output.last();
        equal(h.snapshot().positionMillis(), 0L, "Position holds until the output reads");
        handle.pump(4);
        h.clock.addAndGet(1_500_000_000L);
        equal(h.snapshot().positionMillis(), 1500L, "Played position follows the clock");
        h.clock.addAndGet(1_000_000_000L);
        equal(h.snapshot().positionMillis(), 2500L, "Played position keeps progressing");
        h.clock.addAndGet(5_000_000_000L);
        equal(h.snapshot().positionMillis(), 4000L, "Position never passes delivered PCM");

        handle.pump(4);
        h.clock.set(handle.stream instanceof Mp3PcmStream s ? s.firstReadNanos() + 3_000_000_000L : 0);
        h.transport.pause();
        LocalAudioTransport.Snapshot paused = h.snapshot();
        check(paused.state() == State.PAUSED && paused.positionMillis() == 3000, "Pause captures the played position");
        check(handle.stopped && h.output.activeCount() == 0, "Pause releases the output");
        h.clock.addAndGet(10_000_000_000L);
        equal(h.snapshot().positionMillis(), 3000L, "Paused position is frozen");
        h.transport.seek(6000);
        check(h.snapshot().state() == State.PAUSED && h.snapshot().positionMillis() == 6000, "Seek while paused stays paused");
        equal(h.output.started.size(), 1, "Seek while paused starts nothing");
        h.transport.resume();
        h.await(State.PLAYING);
        handle = h.output.last();
        equal(h.output.started.size(), 2, "Resume starts a fresh output");
        ByteBuffer resumed = handle.pump(1);
        check(matchesReference(vbr, 6000, resumed), "Resume begins at the exact captured sample");

        h.transport.setGain(0);
        check(handle.gain == 0 && h.snapshot().state() == State.PLAYING, "Mute keeps the output playing");
        h.clock.addAndGet(700_000_000L);
        equal(h.snapshot().positionMillis(), 6700L, "Muted playback keeps time");
        h.transport.setGain(Float.NaN);
        equal(handle.gain, 0.0F, "Invalid gain is treated as silence");
        h.transport.setGain(3);
        equal(handle.gain, 1.0F, "Gain is clamped to one");
        h.transport.setGain(0.25F);

        h.transport.seek(9000);
        equal(h.snapshot().state(), State.PREPARING, "Seek while playing re-prepares");
        h.await(State.PLAYING);
        FakeOutput.FakeHandle seeked = h.output.last();
        check(handle.stopped && seeked != handle && seeked.gain == 0.25F, "Seek replaces the output and keeps gain");
        check(matchesReference(vbr, 9000, seeked.pump(1)), "Seek output begins at the target sample");
        equal(h.snapshot().generation(), 1L, "Seek keeps the generation");

        h.transport.seek(vbrFormat.durationMillis() - 300);
        h.await(State.PLAYING);
        h.output.last().pumpToEnd();
        LocalAudioTransport.Snapshot ended = h.snapshot();
        check(ended.state() == State.ENDED && ended.positionMillis() == vbrFormat.durationMillis(), "Drained output ends at the duration");
        check(h.snapshot().state() == State.ENDED, "End is stable");
        h.transport.seek(1000);
        check(h.snapshot().state() == State.PAUSED && h.snapshot().positionMillis() == 1000, "Seek after end stages a paused position");

        // Stale generation: generation 1 finishes preparing but is replaced before the client thread attaches it.
        h.transport.play(2, cbr, cbrFormat, 0);
        h.awaitQueued();
        equal(Mp3PcmStream.openCount(), 1, "Prepared stream is held for handoff");
        int startedBefore = h.output.started.size();
        h.transport.play(3, vbr, vbrFormat, 2000);
        equal(Mp3PcmStream.openCount(), 0, "Replacing a request closes its unattached stream");
        h.await(State.PLAYING);
        equal(h.output.started.size(), startedBefore + 1, "Only the live generation reaches the output");
        check(h.snapshot().generation() == 3, "Snapshot reports the live generation");

        h.transport.stop();
        LocalAudioTransport.Snapshot stopped = h.snapshot();
        check(stopped.state() == State.IDLE && h.output.activeCount() == 0, "Stop releases output");
        h.transport.play(4, longFile, longFormat, 17_000);
        h.transport.stop();
        h.drainFor(300);
        check(h.snapshot().state() == State.IDLE && h.output.started.size() == startedBefore + 1, "Stop during preparation starts nothing");
        h.transport.play(5, longFile, longFormat, 17_000);
        h.transport.pause();
        h.drainFor(300);
        check(h.snapshot().state() == State.PAUSED && h.snapshot().positionMillis() == 17_000, "Pause during preparation keeps the start");
        h.transport.resume();
        h.await(State.PLAYING);
        check(matchesReference(longFile, 17_000, h.output.last().pump(1)), "Long resume begins at the requested sample");

        h.transport.play(6, corrupt, vbrFormat, 0);
        h.await(State.FAILED);
        check(h.snapshot().error() != null && h.snapshot().generation() == 6, "Unreadable asset fails its generation");
        var olderImport = new MediaProbe.Format(vbrFormat.durationMillis() + 1000, 44_100, 2);
        h.transport.play(7, vbr, olderImport, vbrFormat.durationMillis() - 300);
        h.await(State.PLAYING);
        h.output.last().pumpToEnd();
        check(h.snapshot().state() == State.ENDED && h.snapshot().positionMillis() == vbrFormat.durationMillis(),
                "A newer duration estimate still plays and ends at the decoded duration");
        h.transport.play(70, vbr, new MediaProbe.Format(vbrFormat.durationMillis(), 48_000, 2), 0);
        h.await(State.FAILED);
        equal(h.snapshot().error(), "Audio file format changed since it was imported", "Format drift is detected");
        h.output.reject = true;
        h.transport.play(8, vbr, vbrFormat, 0);
        h.await(State.FAILED);
        equal(h.snapshot().error(), "Audio output is unavailable", "Output rejection fails cleanly");
        equal(Mp3PcmStream.openCount(), 0, "Rejected stream is closed");
        h.output.reject = false;

        h.transport.play(9, vbr, vbrFormat, 0);
        h.await(State.PLAYING);
        h.output.last().pump(4);
        h.clock.addAndGet(2_000_000_000L);
        // A reload or device loss releases the channel, which closes the stream before the transport notices.
        h.output.last().stream.close();
        h.output.last().lost = true;
        LocalAudioTransport.Snapshot interrupted = h.snapshot();
        check(interrupted.state() == State.PAUSED && interrupted.positionMillis() == 2000 && interrupted.error() != null,
                "Lost output pauses at the captured position with a retry state: " + interrupted);
        h.transport.resume();
        h.await(State.PLAYING);
        check(h.snapshot().error() == null, "Resume clears the interruption");

        int before = h.output.started.size();
        Random random = new Random(5);
        for (int cycle = 0; cycle < 50; cycle++) {
            h.transport.play(100 + cycle, cycle % 2 == 0 ? vbr : longFile, cycle % 2 == 0 ? vbrFormat : longFormat, random.nextInt(10_000));
            if (cycle % 3 == 0) h.await(State.PLAYING);
            h.transport.seek(random.nextInt(11_000));
            if (cycle % 5 == 0) h.await(State.PLAYING);
            if (cycle % 2 == 1) h.transport.stop();
            h.drain();
        }
        h.transport.stop();
        h.drainFor(200);
        check(h.output.activeCount() == 0 && Mp3PcmStream.openCount() == 0, "50 play/seek/stop cycles leak no output or stream");
        System.out.println("Rapid cycles started " + (h.output.started.size() - before) + " outputs");

        h.transport.play(200, longFile, longFormat, 10_000);
        h.transport.close();
        h.drainFor(200);
        check(h.transport.workerTerminated(), "Close stops the preparation worker");
        check(h.output.activeCount() == 0 && Mp3PcmStream.openCount() == 0, "Close releases pending and live output");
        h.transport.close();
        h.transport.play(201, vbr, vbrFormat, 0);
        equal(h.snapshot().state(), State.FAILED, "Play after close fails without output");
        h.transport.resume();
        h.transport.seek(5);
        h.transport.stop();

        Harness late = new Harness();
        late.transport.play(1, vbr, vbrFormat, 0);
        late.awaitQueued();
        late.transport.close();
        late.drain();
        check(late.output.started.isEmpty() && Mp3PcmStream.openCount() == 0, "A completion published after close never attaches");
    }

    private static boolean matchesReference(Path file, long millis, ByteBuffer pcm) throws IOException {
        Mp3Index index = Mp3Index.scan(file, Mp3Limits.DEFAULT, LIVE);
        try (Mp3PcmDecoder decoder = new Mp3PcmDecoder(file, index, Mp3Limits.DEFAULT, LIVE)) {
            decoder.seekToSample(0);
            skip(decoder, millis * index.sampleRate() / 1000 * index.channels());
            short[] reference = new short[pcm.remaining() / 2];
            int read = decoder.read(reference, 0, reference.length);
            if (read != reference.length || read == 0) return false;
            ByteBuffer copy = pcm.duplicate().order(ByteOrder.LITTLE_ENDIAN);
            for (short sample : reference) {
                if (copy.getShort() != sample) return false;
            }
            return true;
        }
    }

    /** Client-thread simulation: a manual publish queue, fake clock and fake output. */
    private static final class Harness {
        final ArrayDeque<Runnable> queue = new ArrayDeque<>();
        final AtomicLong clock = new AtomicLong(1_000_000_000L);
        final FakeOutput output = new FakeOutput();
        final StreamingAudioTransport transport = new StreamingAudioTransport(output, this::publish, clock::get, Mp3Limits.DEFAULT);

        private synchronized void publish(Runnable task) {
            queue.add(task);
        }

        synchronized boolean hasQueued() {
            return !queue.isEmpty();
        }

        void drain() {
            while (true) {
                Runnable task;
                synchronized (this) {
                    task = queue.poll();
                }
                if (task == null) return;
                task.run();
            }
        }

        LocalAudioTransport.Snapshot snapshot() {
            return transport.snapshot();
        }

        void await(State state) throws InterruptedException {
            long deadline = System.nanoTime() + 20_000_000_000L;
            while (System.nanoTime() < deadline) {
                drain();
                if (transport.snapshot().state() == state) return;
                Thread.sleep(1);
            }
            throw new AssertionError("Timed out waiting for " + state + ", was " + transport.snapshot());
        }

        void awaitQueued() throws InterruptedException {
            long deadline = System.nanoTime() + 20_000_000_000L;
            while (!hasQueued()) {
                if (System.nanoTime() > deadline) throw new AssertionError("Preparation did not publish");
                Thread.sleep(1);
            }
        }

        void drainFor(long millis) throws InterruptedException {
            long deadline = System.nanoTime() + millis * 1_000_000;
            while (System.nanoTime() < deadline) {
                drain();
                Thread.sleep(5);
            }
            drain();
        }
    }

    private static short[] decodeAll(Mp3PcmDecoder decoder, int channels) throws IOException {
        short[] all = new short[0];
        short[] chunk = new short[4096 * channels];
        int length = 0;
        int read;
        while ((read = decoder.read(chunk, 0, chunk.length)) > 0) {
            if (length + read > all.length) all = Arrays.copyOf(all, Math.max(all.length * 2, length + read));
            System.arraycopy(chunk, 0, all, length, read);
            length += read;
        }
        return Arrays.copyOf(all, length);
    }

    private static short[] read(Mp3PcmDecoder decoder, int channels, int frames) throws IOException {
        short[] window = new short[frames * channels];
        int length = 0;
        while (length < window.length) {
            int read = decoder.read(window, length, window.length - length);
            if (read <= 0) break;
            length += read;
        }
        return Arrays.copyOf(window, length);
    }

    private static long skip(Mp3PcmDecoder decoder, long samples) throws IOException {
        short[] chunk = new short[8192];
        long skippedSamples = 0;
        while (skippedSamples < samples) {
            int read = decoder.read(chunk, 0, (int) Math.min(chunk.length, samples - skippedSamples));
            if (read <= 0) break;
            skippedSamples += read;
        }
        return skippedSamples;
    }

    /** Rising zero crossings of the first channel over a window, in Hz. */
    private static double frequency(short[] pcm, int channels, int rate, long startMillis, long windowMillis) {
        int from = (int) (startMillis * rate / 1000);
        int to = (int) Math.min(pcm.length / channels, from + windowMillis * rate / 1000);
        int crossings = 0;
        for (int i = from + 1; i < to; i++) {
            if (pcm[(i - 1) * channels] < 0 && pcm[i * channels] >= 0) crossings++;
        }
        return crossings * 1000.0 / ((to - from) * 1000.0 / rate);
    }

    private static boolean allZero(short[] pcm) {
        for (short sample : pcm) {
            if (sample != 0) return false;
        }
        return true;
    }

    private static byte[] noise(int length, long seed) {
        byte[] bytes = new byte[length];
        new Random(seed).nextBytes(bytes);
        for (int i = 0; i < length; i++) {
            if (bytes[i] == (byte) 0xFF) bytes[i] = 0x7F;
        }
        return bytes;
    }

    private static Path write(String name, byte[] bytes) throws IOException {
        return Files.write(temp.resolve(name), bytes);
    }

    private static void rejects(MediaProbe probe, Path file, String message) {
        try {
            probe.inspect(file);
        } catch (Mp3FormatException expected) {
            if (message != null && !message.equals(expected.getMessage())) {
                throw new AssertionError(file.getFileName() + ": expected '" + message + "' but was '" + expected.getMessage() + "'");
            }
            return;
        } catch (IOException other) {
            throw new AssertionError(file.getFileName() + ": unexpected " + other, other);
        }
        throw new AssertionError(file.getFileName() + " was accepted");
    }

    private static void equal(Object actual, Object expected, String description) {
        if (!expected.equals(actual)) throw new AssertionError(description + ": expected " + expected + " but was " + actual);
    }

    private static void check(boolean passed, String description) {
        if (!passed) throw new AssertionError(description);
    }
}
