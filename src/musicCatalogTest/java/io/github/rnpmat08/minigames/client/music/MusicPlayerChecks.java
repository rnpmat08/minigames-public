package io.github.rnpmat08.minigames.client.music;

import io.github.rnpmat08.minigames.client.music.LocalAudioTransport.State;
import io.github.rnpmat08.minigames.client.music.MusicPlayer.Context;
import io.github.rnpmat08.minigames.client.music.MusicPreferences.Repeat;
import io.github.rnpmat08.minigames.client.music.catalog.MusicCatalog;
import io.github.rnpmat08.minigames.client.music.catalog.MusicCatalog.Playlist;
import io.github.rnpmat08.minigames.client.music.catalog.MusicCatalog.Song;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

public final class MusicPlayerChecks {
    public static void main(String[] args) throws Exception {
        Path temp = Files.createTempDirectory("minigames-player-checks-");
        try {
            ordered(temp.resolve("ordered"));
            shuffle(temp.resolve("shuffle"));
            lifecycle(temp.resolve("lifecycle"));
            deletionAndPreferences(temp.resolve("preferences"));
            trims(temp.resolve("trims"));
            seekAndOrder(temp.resolve("seek"));
            choosing(temp.resolve("choosing"));
            upNext(temp.resolve("up-next"));
            timestamps();
            System.out.println("Music player checks passed");
        } finally {
            try (var files = Files.walk(temp)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    private static void ordered(Path root) throws Exception {
        try (var h = new Harness(root)) {
            h.table();
            equal(h.player.view().state(), State.IDLE, "No autoplay on open");
            h.player.selectPlaylist(h.playlist.id());
            equal(h.audio.plays, 0, "Selection is explicit");
            h.player.play();
            h.playing(h.a);
            h.player.next();
            h.playing(h.b);
            h.audio.advance(3200);
            h.player.tick();
            h.player.previous();
            h.playing(h.b);
            equal(h.audio.sample.positionMillis(), 0L, "Previous restarts an established ordered track");
            h.player.previous();
            h.playing(h.a);

            h.edit(catalog -> {
                catalog.editPlaylist(h.playlist.id(), "Edited", List.of(h.c.id(), h.a.id(), h.b.id()));
                return null;
            });
            h.player.setRepeat(Repeat.ONE);
            h.end();
            h.playing(h.a);
            h.player.next();
            h.playing(h.b);
            h.player.setRepeat(Repeat.OFF);
            h.end();
            h.playing(h.c);
            h.end();
            equal(h.player.view().state(), State.ENDED, "Off ends after the captured queue");
            h.player.play();
            h.playing(h.c);
            h.player.setRepeat(Repeat.ALL);
            h.player.previous();
            h.playing(h.b);
            h.end();
            h.playing(h.c);

            h.player.stop();
            h.player.setRepeat(Repeat.OFF);
            h.player.play();
            h.playing(h.c);
            h.player.next();
            h.playing(h.a);
            h.edit(catalog -> {
                catalog.editPlaylist(h.playlist.id(), "Removed current entry", List.of(h.c.id(), h.b.id()));
                return null;
            });
            h.end();
            h.playing(h.b);
        }
    }

    private static void shuffle(Path root) throws Exception {
        try (var h = new Harness(root)) {
            h.table();
            h.player.setShuffle(true);
            h.player.setRepeat(Repeat.ALL);
            h.player.play();
            h.awaitPlaying();
            UUID first = h.player.view().song().id();
            h.end();
            h.awaitPlaying();
            UUID second = h.player.view().song().id();
            h.end();
            h.awaitPlaying();
            UUID third = h.player.view().song().id();
            equal(new HashSet<>(List.of(first, second, third)).size(), 3, "Shuffle visits each entry once");
            h.player.previous();
            h.awaitPlaying();
            equal(h.player.view().song().id(), second, "Shuffle Previous follows actual history");
            h.player.next();
            h.awaitPlaying();
            equal(h.player.view().song().id(), third, "Next follows forward listening history");
            h.end();
            h.awaitPlaying();
            check(!h.player.view().song().id().equals(third), "Repeat All starts a fresh shuffle cycle");
            h.player.stop();

            h.player.setRepeat(Repeat.OFF);
            h.player.play();
            h.awaitPlaying();
            UUID heard = h.player.view().song().id();
            h.audio.rejectNext = true;
            h.player.next();
            h.await(() -> h.player.view().state() == State.FAILED);
            h.player.next();
            h.awaitPlaying();
            h.player.previous();
            h.awaitPlaying();
            equal(h.player.view().song().id(), heard, "Failed output is excluded from listening history");
            h.player.stop();

            Files.delete(h.asset(h.a));
            h.player.selectPlaylist(h.playlist.id());
            h.player.setShuffle(false);
            h.player.play();
            h.playing(h.b);
            check(h.player.view().notice() != null, "Skipped missing files are visible");
            h.player.stop();
            Files.delete(h.asset(h.b));
            Files.delete(h.asset(h.c));
            int plays = h.audio.plays;
            h.player.setShuffle(true);
            h.player.setRepeat(Repeat.ALL);
            h.player.play();
            h.await(() -> h.player.view().state() == State.ENDED);
            equal(h.audio.plays, plays, "All-missing Repeat All terminates without output");
            check(h.player.view().notice() != null, "All-missing queue reports a notice");
        }
    }

    private static void lifecycle(Path root) throws Exception {
        try (var h = new Harness(root)) {
            h.table();
            h.player.play();
            h.player.seek(1000);
            h.player.seek(2200);
            h.player.pause();
            h.untilCallbacksRun();
            equal(h.audio.plays, 0, "Pause during asset resolution does not start a stream");
            h.player.play();
            h.playing(h.a);
            equal(h.audio.sample.positionMillis(), 2200L, "Latest seek survives asynchronous resolution");
            long original = h.audio.sample.generation();
            h.table();
            equal(h.audio.sample.generation(), original, "Same menu preserves playback");

            h.player.next();
            h.audio.delayed = new LocalAudioTransport.Snapshot(original, State.ENDED, 10_000, 10_000, null);
            h.player.tick();
            h.playing(h.b);
            h.audio.delayed = new LocalAudioTransport.Snapshot(original, State.ENDED, 10_000, 10_000, null);
            h.player.tick();
            equal(h.player.view().song().id(), h.b.id(), "Obsolete EOF cannot advance a replacement");

            h.player.observe(h.world, h.connection, new Object(), Context.TABLE);
            equal(h.player.view().state(), State.IDLE, "New menu requires explicit Play");
            h.player.play();
            h.player.observe(new Object(), h.connection, h.table, Context.TABLE);
            h.untilCallbacksRun();
            equal(h.player.view().state(), State.IDLE, "Level change invalidates an in-flight track");
            h.player.play();
            h.playing(h.a);
            h.player.observe(h.world, h.connection, new Object(), Context.MANAGER);
            equal(h.audio.sample.state(), State.IDLE, "Manager retires table output");
            h.player.preview(h.c.id());
            h.playing(h.c);
            int plays = h.audio.plays;
            h.end();
            equal(h.audio.plays, plays, "Preview EOF never advances a playlist");
            h.player.preview(h.b.id());
            h.playing(h.b);
            h.player.observe(null, null, null, Context.NONE);
            equal(h.audio.sample.state(), State.IDLE, "Disconnect stops preview");
            equal(h.player.view().catalog().songs().size(), 3, "Catalog survives disconnect");
        }
    }

    private static void deletionAndPreferences(Path root) throws Exception {
        UUID deletedPlaylist;
        try (var h = new Harness(root)) {
            h.table();
            h.player.selectPlaylist(h.playlist.id());
            h.player.play();
            h.playing(h.a);
            Path asset = h.asset(h.a);
            h.edit(catalog -> {
                catalog.editSong(h.a.id(), new MusicCatalog.Metadata("Renamed", "", ""));
                return null;
            });
            equal(h.player.view().song().metadata().title(), "Renamed", "Metadata updates live");
            h.edit(catalog -> {
                catalog.deleteSong(h.a.id());
                return null;
            });
            equal(h.audio.sample.state(), State.IDLE, "Deletion stops active audio");
            h.await(() -> Files.notExists(asset));
            check(Files.isRegularFile(root.resolve("Alpha.mp3")), "Deletion preserves the source");
            h.player.play();
            h.playing(h.b);
            h.edit(catalog -> {
                catalog.deletePlaylist(h.playlist.id());
                return null;
            });
            equal(h.player.view().state(), State.IDLE, "Deleting the active playlist stops playback");
            equal(h.player.view().preferences().playlistId(), MusicCatalog.ALL_SONGS, "Deleted playlist falls back to All Songs");
            Playlist replacement = h.edit(catalog -> catalog.createPlaylist("Saved"));
            deletedPlaylist = replacement.id();
            h.player.selectPlaylist(deletedPlaylist);
            h.player.setVolume(0.3f);
            h.player.setMuted(true);
            h.player.setShuffle(true);
            h.player.setRepeat(Repeat.ALL);
            equal(h.audio.gain, 0f, "Mute applies zero gain");
        }
        try (var catalog = MusicCatalog.open(root.resolve("minigames-music"), Harness.PROBE)) {
            catalog.deletePlaylist(deletedPlaylist);
        }
        try (var h = new Harness(root, false)) {
            var saved = h.player.view().preferences();
            equal(saved, new MusicPreferences(0.3f, true, true, Repeat.ALL, MusicCatalog.ALL_SONGS),
                    "Preferences survive shutdown and a missing playlist restores All Songs");
            h.player.setMuted(false);
            equal(h.audio.gain, 0.3f, "Unmuting restores the saved volume");
        }
    }

    private static void trims(Path root) throws Exception {
        var range = new MusicCatalog.Range(2_000, 5_500);
        try (var h = new Harness(root)) {
            h.edit(catalog -> {
                catalog.trimEntry(h.playlist.id(), h.a.id(), range);
                return null;
            });
            h.table();
            h.player.play();
            h.playing(h.a);
            equal(h.audio.end, LocalAudioTransport.NO_END, "All Songs always plays the whole song");
            equal(h.player.view().durationMillis(), 10_000L, "All Songs shows the whole duration");

            h.player.selectPlaylist(h.playlist.id());
            h.player.play();
            h.player.seek(700);
            h.player.pause();
            h.untilCallbacksRun();
            equal(h.player.view().durationMillis(), 3_500L, "Duration is the excerpt's before playback starts");
            h.player.play();
            h.playing(h.a);
            equal(h.audio.sample.positionMillis(), 2_700L, "An early seek maps to source time");
            equal(h.audio.end, 5_500L, "Transport receives the excerpt's end");
            equal(h.player.view().positionMillis(), 700L, "Position is relative to the excerpt");
            equal(h.player.view().durationMillis(), 3_500L, "Playing duration is the excerpt's");
            h.player.seek(60_000);
            equal(h.audio.sample.positionMillis(), 5_500L, "A long seek stops at the excerpt's end");
            equal(h.player.view().positionMillis(), 3_500L, "A seek shows its excerpt position before the next tick");
            h.player.seek(-5);
            equal(h.audio.sample.positionMillis(), 2_000L, "A negative seek stops at the excerpt's start");
            h.player.pause();
            h.player.seek(1_000);
            h.player.tick();
            equal(h.player.view().positionMillis(), 1_000L, "Seek while paused stays relative");
            h.player.play();
            h.player.tick();

            // An edit applies when the entry next starts, and Repeat One restarts at the excerpt.
            h.edit(catalog -> {
                catalog.trimEntry(h.playlist.id(), h.a.id(), new MusicCatalog.Range(4_000, 9_000));
                return null;
            });
            equal(h.player.view().durationMillis(), 3_500L, "An edit leaves the playing excerpt alone");
            h.player.setRepeat(Repeat.ONE);
            h.end();
            h.playing(h.a);
            check(h.audio.sample.positionMillis() == 4_000 && h.audio.end == 9_000 && h.player.view().positionMillis() == 0,
                    "Repeat One starts the edited excerpt");
            h.player.setRepeat(Repeat.OFF);
            h.end();
            h.playing(h.b);
            check(h.audio.end == LocalAudioTransport.NO_END && h.audio.sample.positionMillis() == 0,
                    "The next untrimmed entry plays in full");
            h.player.previous();
            h.playing(h.a);
            h.audio.advance(2_500);
            h.player.tick();
            h.player.previous();
            h.playing(h.a);
            equal(h.player.view().positionMillis(), 0L, "Previous measures time inside the excerpt");

            Path asset = h.asset(h.a);
            byte[] bytes = Files.readAllBytes(asset);
            Files.delete(asset);
            h.player.stop();
            h.player.play();
            h.playing(h.b);
            check(h.audio.end == LocalAudioTransport.NO_END, "A skipped trimmed entry does not leak its range");
            h.player.stop();
            Files.write(asset, bytes);
            h.player.setShuffle(true);
            h.player.setRepeat(Repeat.ALL);
            h.player.play();
            for (int i = 0; i < 6; i++) {
                h.awaitPlaying();
                boolean trimmed = h.player.view().song().id().equals(h.a.id());
                equal(h.audio.end, trimmed ? 9_000L : LocalAudioTransport.NO_END, "Shuffle applies each entry's own range");
                h.end();
            }

            h.player.observe(h.world, h.connection, new Object(), Context.MANAGER);
            h.player.preview(h.a.id(), range);
            h.playing(h.a);
            check(h.audio.sample.positionMillis() == 2_000 && h.audio.end == 5_500, "Preview plays an unsaved excerpt");
            h.end();
            equal(h.player.view().state(), State.ENDED, "An excerpt preview ends");
            h.player.preview(h.a.id());
            h.playing(h.a);
            check(h.audio.sample.positionMillis() == 0 && h.audio.end == LocalAudioTransport.NO_END,
                    "An ordinary preview plays the whole song");
        }
    }

    private static void seekAndOrder(Path root) throws Exception {
        try (var h = new Harness(root)) {
            h.table();
            h.player.play();
            for (Song expected : List.of(h.a, h.b, h.c)) {
                h.playing(expected);
                h.end();
            }
            equal(h.player.view().state(), State.ENDED, "All Songs plays in title order with Shuffle off");
            h.player.play();
            h.playing(h.a);
            for (long target : new long[]{7_000, 1_500}) {
                h.player.seek(target);
                equal(h.player.view().positionMillis(), target, "A playing seek shows its target before the next tick");
                h.player.tick();
                equal(h.player.view().positionMillis(), target, "The next tick keeps the target");
            }
            h.player.pause();
            h.player.seek(4_000);
            equal(h.player.view().positionMillis(), 4_000L, "A paused seek shows its target before the next tick");
        }
    }

    private static void choosing(Path root) throws Exception {
        try (var h = new Harness(root)) {
            h.table();
            h.player.play(h.b.id());
            h.playing(h.b);
            h.end();
            h.playing(h.c);
            h.player.play(h.a.id());
            h.playing(h.a);
            h.player.next();
            h.playing(h.b);
            h.player.previous();
            h.playing(h.a);
            h.player.pause();
            h.player.play(h.c.id());
            h.playing(h.c);
            h.end();
            equal(h.player.view().state(), State.ENDED, "A chosen last song ends the playlist");
            h.player.play(h.b.id());
            h.playing(h.b);

            var range = new MusicCatalog.Range(1_000, 3_000);
            h.edit(catalog -> {
                catalog.editPlaylist(h.playlist.id(), "Two", List.of(h.c.id(), h.a.id()));
                catalog.trimEntry(h.playlist.id(), h.a.id(), range);
                return null;
            });
            h.player.selectPlaylist(h.playlist.id());
            h.player.play(h.b.id());
            equal(h.player.view().state(), State.IDLE, "Only the selected playlist's songs can be chosen");
            h.player.play(h.a.id());
            h.playing(h.a);
            check(h.audio.sample.positionMillis() == 1_000 && h.audio.end == 3_000, "A chosen song keeps its trim");

            h.player.selectPlaylist(MusicCatalog.ALL_SONGS);
            h.player.setShuffle(true);
            h.player.setRepeat(Repeat.OFF);
            h.player.play(h.b.id());
            h.playing(h.b);
            var heard = new HashSet<UUID>(List.of(h.b.id()));
            for (int i = 0; i < 2; i++) {
                h.end();
                h.awaitPlaying();
                heard.add(h.player.view().song().id());
            }
            equal(heard.size(), 3, "Shuffle starts at the chosen song, then visits the rest once");
            h.end();
            equal(h.player.view().state(), State.ENDED, "Shuffle ends after each song");

            h.player.setShuffle(false);
            Files.delete(h.asset(h.b));
            h.player.play(h.b.id());
            h.playing(h.c);
            check(h.player.view().notice() != null, "A chosen missing file moves on visibly");
            h.player.observe(h.world, h.connection, new Object(), Context.MANAGER);
            h.player.play(h.a.id());
            equal(h.player.view().state(), State.IDLE, "The manager cannot start a table session");
        }
    }

    private static void upNext(Path root) throws Exception {
        try (var h = new Harness(root)) {
            h.table();
            var range = new MusicCatalog.Range(2_000, 4_000);
            h.edit(catalog -> {
                catalog.trimEntry(h.playlist.id(), h.c.id(), range);
                return null;
            });
            h.player.play();
            h.playing(h.a);
            check(h.player.enqueue(h.c.id(), false) && h.player.enqueue(h.a.id(), false) && h.player.enqueue(h.b.id(), true),
                    "Songs can be queued while playing");
            equal(queued(h), List.of(h.b.id(), h.c.id(), h.a.id()), "Play next goes first, Add to queue goes last");
            check(!h.player.enqueue(UUID.randomUUID(), false), "Unknown songs cannot be queued");
            h.end();
            h.playing(h.b);
            check(h.player.view().fromUpNext() && queued(h).equals(List.of(h.c.id(), h.a.id())), "A queued song leaves the list as it starts");
            h.player.next();
            h.playing(h.c);
            equal(h.audio.end, LocalAudioTransport.NO_END, "A song queued from All Songs plays in full");
            h.player.previous();
            h.playing(h.a);
            check(!h.player.view().fromUpNext(), "Previous returns to the playlist song");
            h.player.next();
            h.playing(h.a);
            check(h.player.view().fromUpNext(), "The same song can be queued and in the playlist");
            h.end();
            h.playing(h.b);
            check(!h.player.view().fromUpNext(), "The playlist resumes after its own last song");
            h.end();
            h.playing(h.c);
            h.player.enqueue(h.a.id(), false);
            h.end();
            h.playing(h.a);
            h.audio.advance(4_000);
            h.player.tick();
            h.player.previous();
            h.playing(h.a);
            check(h.player.view().fromUpNext() && h.player.view().positionMillis() == 0, "Previous first restarts a queued song");
            h.end();
            equal(h.player.view().state(), State.ENDED, "Off still ends after the queue and playlist");

            // The queue alone can start playback, keeps its trim and survives a playlist change.
            h.player.selectPlaylist(h.playlist.id());
            h.player.enqueue(h.c.id(), false);
            h.player.selectPlaylist(MusicCatalog.ALL_SONGS);
            equal(queued(h), List.of(h.c.id()), "Changing playlist keeps Up next");
            h.player.play();
            h.playing(h.c);
            check(h.audio.sample.positionMillis() == 2_000 && h.audio.end == 4_000, "A queued song keeps its playlist's trim");
            h.player.previous();
            h.playing(h.c);
            check(h.player.view().fromUpNext(), "Previous restarts a queued song when nothing came before it");
            h.player.setRepeat(Repeat.ONE);
            h.end();
            h.playing(h.c);
            equal(h.audio.end, 4_000L, "Repeat One repeats a queued song with its trim");
            h.player.setRepeat(Repeat.OFF);
            h.end();
            h.playing(h.a);

            h.player.enqueue(h.b.id(), false);
            h.player.play(h.c.id());
            h.playing(h.c);
            equal(queued(h), List.of(h.b.id()), "Choosing a song keeps Up next");
            h.player.setShuffle(true);
            h.end();
            h.playing(h.b);
            h.player.setShuffle(false);
            h.end();
            equal(h.player.view().state(), State.ENDED, "Shuffle changes during a queued song keep the playlist position");

            // Missing, deleted, removed and cleared entries.
            h.player.play();
            h.playing(h.a);
            Files.delete(h.asset(h.b));
            h.player.enqueue(h.b.id(), false);
            h.player.enqueue(h.c.id(), false);
            h.player.next();
            h.playing(h.c);
            check(h.player.view().notice() != null && queued(h).isEmpty(), "A missing queued file is skipped visibly");
            h.player.enqueue(h.b.id(), false);
            h.player.enqueue(h.a.id(), false);
            h.edit(catalog -> {
                catalog.deleteSong(h.b.id());
                return null;
            });
            equal(queued(h), List.of(h.a.id()), "Deleting a song removes it from Up next");
            h.player.enqueue(h.a.id(), false);
            long first = h.player.view().upNext().getFirst().id();
            h.player.removeQueued(first);
            check(h.player.view().upNext().size() == 1 && h.player.view().upNext().getFirst().id() != first, "Remove takes one occurrence");
            h.player.clearUpNext();
            check(queued(h).isEmpty(), "Clear empties Up next");
            for (int i = 0; i < MusicPlayer.MAX_UP_NEXT; i++) check(h.player.enqueue(h.a.id(), false), "Queue up to the limit");
            check(!h.player.enqueue(h.a.id(), true) && h.player.view().upNext().size() == MusicPlayer.MAX_UP_NEXT, "The queue is bounded");
            h.table();
            equal(h.player.view().upNext().size(), MusicPlayer.MAX_UP_NEXT, "The same menu keeps Up next");
            h.player.observe(h.world, h.connection, new Object(), Context.TABLE);
            check(queued(h).isEmpty(), "A new menu starts with an empty queue");
            h.player.observe(h.world, h.connection, new Object(), Context.MANAGER);
            check(!h.player.enqueue(h.a.id(), false), "Only a table session has a queue");
        }
    }

    private static List<UUID> queued(Harness h) {
        return h.player.view().upNext().stream().map(MusicPlayer.Queued::song).toList();
    }

    private static void timestamps() {
        for (var entry : java.util.Map.of("0", 0L, "65", 65_000L, "1:05", 65_000L, "1:05.25", 65_250L, " 0:00.007 ", 7L,
                "1:02:03", 3_723_000L, "90:00", 5_400_000L).entrySet()) {
            equal(TrackTime.parse(entry.getKey()).orElse(-1), entry.getValue(), "Parse " + entry.getKey());
        }
        for (String text : List.of("", "abc", "-1", "1:60", "1:60:00", "1:", ":5", "1.2345", "1,5", "1:2:3:4", "٣", "999999")) {
            check(TrackTime.parse(text).isEmpty(), "Reject " + text);
        }
        for (long millis : new long[]{0, 7, 1_000, 65_250, 3_600_000, 7_199_999}) {
            equal(TrackTime.parse(TrackTime.format(millis)).orElse(-1), millis, "Round trip " + millis);
        }
    }

    private static final class Harness implements AutoCloseable {
        static final MediaProbe PROBE = path -> new MediaProbe.Format(10_000, 44_100, 2);
        private final BlockingQueue<Runnable> callbacks = new LinkedBlockingQueue<>();
        final Path root;
        final Object world = new Object();
        final Object connection = new Object();
        final Object table = new Object();
        final FakeTransport audio = new FakeTransport();
        final MusicPlayer player;
        Song a;
        Song b;
        Song c;
        Playlist playlist;

        Harness(Path root) throws Exception {
            this(root, true);
        }

        Harness(Path root, boolean populate) throws Exception {
            this.root = Files.createDirectories(root);
            player = new MusicPlayer(root, PROBE, audio, callbacks::add, new Random(3));
            await(() -> !player.view().loading());
            if (!populate) return;
            a = importSong("Alpha", 1);
            b = importSong("Beta", 2);
            c = importSong("Gamma", 3);
            playlist = edit(catalog -> catalog.createPlaylist("Library order"));
            edit(catalog -> {
                catalog.editPlaylist(playlist.id(), playlist.name(), List.of(a.id(), b.id(), c.id()));
                return null;
            });
        }

        Song importSong(String name, int value) throws Exception {
            Path file = Files.write(root.resolve(name + ".mp3"), new byte[]{(byte) value});
            return edit(catalog -> catalog.importMp3(file).song());
        }

        Path asset(Song song) throws Exception {
            return edit(catalog -> catalog.resolveAsset(song.id()));
        }

        void table() {
            player.observe(world, connection, table, Context.TABLE);
        }

        void end() {
            audio.sample = new LocalAudioTransport.Snapshot(audio.sample.generation(), State.ENDED, 10_000, 10_000, null);
            player.tick();
        }

        <T> T edit(MusicPlayer.LibraryEdit<T> work) throws Exception {
            CompletableFuture<T> result = player.editLibrary(work);
            await(result::isDone);
            return result.join();
        }

        void untilCallbacksRun() throws Exception {
            // A catalog-worker operation queued after a resolve gives a deterministic callback barrier.
            edit(MusicCatalog::snapshot);
        }

        void playing(Song song) throws Exception {
            awaitPlaying();
            equal(player.view().song().id(), song.id(), "Current song");
        }

        void awaitPlaying() throws Exception {
            await(() -> player.view().state() == State.PLAYING);
        }

        void await(BooleanSupplier ready) throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
            while (!ready.getAsBoolean() && System.nanoTime() < deadline) {
                Runnable callback = callbacks.poll(10, TimeUnit.MILLISECONDS);
                if (callback != null) callback.run();
                player.tick();
            }
            check(ready.getAsBoolean(), "Expected state reached: " + player.view());
        }

        @Override
        public void close() {
            player.close();
            check(audio.closed, "Shutdown closes output");
        }
    }

    private static final class FakeTransport implements LocalAudioTransport {
        Snapshot sample = new Snapshot(0, State.IDLE, 0, 0, null);
        Snapshot delayed;
        int plays;
        long end;
        float gain;
        boolean closed;
        boolean rejectNext;

        @Override
        public void play(long generation, Path asset, MediaProbe.Format format, long position, long end) {
            check(!closed && sample.state() == State.IDLE, "A new stream never overlaps the old stream");
            plays++;
            this.end = end;
            if (rejectNext) {
                rejectNext = false;
                sample = new Snapshot(generation, State.FAILED, 0, format.durationMillis(), "Test output rejected");
                return;
            }
            sample = new Snapshot(generation, State.PLAYING, position, format.durationMillis(), null);
        }

        void advance(long delta) {
            seek(sample.positionMillis() + delta);
        }

        @Override
        public void seek(long position) {
            sample = new Snapshot(sample.generation(), sample.state(), position, sample.durationMillis(), null);
        }

        @Override
        public void pause() {
            state(State.PAUSED);
        }

        @Override
        public void resume() {
            state(State.PLAYING);
        }

        private void state(State state) {
            sample = new Snapshot(sample.generation(), state, sample.positionMillis(), sample.durationMillis(), null);
        }

        @Override
        public void setGain(float gain) {
            this.gain = gain;
        }

        @Override
        public Snapshot snapshot() {
            Snapshot published = delayed == null ? sample : delayed;
            delayed = null;
            return published;
        }

        @Override
        public void stop() {
            sample = new Snapshot(sample.generation(), State.IDLE, 0, 0, null);
        }

        @Override
        public void close() {
            stop();
            closed = true;
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void equal(Object actual, Object expected, String message) {
        check(expected.equals(actual), message + ": " + actual + " vs " + expected);
    }
}
