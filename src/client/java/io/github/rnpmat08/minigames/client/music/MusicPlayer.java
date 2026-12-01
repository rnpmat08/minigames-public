package io.github.rnpmat08.minigames.client.music;

import io.github.rnpmat08.minigames.client.music.LocalAudioTransport.State;
import io.github.rnpmat08.minigames.client.music.MusicPreferences.Repeat;
import io.github.rnpmat08.minigames.client.music.catalog.MusicCatalog;
import io.github.rnpmat08.minigames.client.music.catalog.MusicCatalog.Range;
import io.github.rnpmat08.minigames.client.music.catalog.MusicCatalog.Song;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Client-thread player and catalog view. Screen adapters use stable menu identity for context. */
public final class MusicPlayer implements AutoCloseable {
    public enum Context { NONE, TABLE, MANAGER }

    /** Position and duration are relative to the excerpt being played. */
    public record View(Context context, MusicPreferences preferences, MusicCatalog.Snapshot catalog,
                       Song song, State state, long positionMillis, long durationMillis, boolean loading,
                       boolean canPlay, boolean canNavigate, boolean canSeek, String notice,
                       List<Queued> upNext, boolean fromUpNext) {}

    /** A song waiting in this table session. It plays with its trim, if any, from the playlist it was added from. */
    public record Queued(long id, UUID song, UUID playlist) {}

    @FunctionalInterface
    public interface LibraryEdit<T> {
        T apply(MusicCatalog catalog) throws IOException;
    }

    private record EditResult<T>(T value, MusicCatalog.Snapshot catalog) {}
    public static final int MAX_UP_NEXT = 100;
    /** START plays the anchor itself. */
    private enum Direction { NEXT, PREVIOUS, START }
    private record Navigation(Direction direction, UUID anchor, HashSet<UUID> tried) {
        Navigation(Direction direction, UUID anchor) {
            this(direction, anchor, new HashSet<>());
        }
    }

    private final LocalAudioTransport transport;
    private final MusicLibrary library;
    private final Executor client;
    private final Random random;
    private MusicPreferences preferences = MusicPreferences.DEFAULT;
    private MusicCatalog.Snapshot catalog;
    private Map<UUID, Song> songs = Map.of();
    private boolean loading = true;
    private boolean closed;
    private String libraryNotice;
    private String preferencesNotice;
    private String notice;
    private boolean cleanupNeeded;
    private boolean cleanupInFlight;
    private int cleanupRetryTicks;
    private int preferencesTicks;

    private Object world;
    private Object connection;
    private Object menu;
    private Context context = Context.NONE;
    private MusicQueue queue;
    /** Played before the playlist continues. Kept until the menu closes or changes. */
    private final List<Queued> upNext = new ArrayList<>();
    private long nextQueuedId;
    private Queued fromUpNext;
    private UUID playlistSong;
    private UUID song;
    private State state = State.IDLE;
    private long position;
    private long duration;
    /** The current excerpt on the source timeline, captured when its entry starts. */
    private long rangeStart;
    private long rangeEnd = LocalAudioTransport.NO_END;
    private long revision;
    private long generation;
    private long activeGeneration;
    private boolean trackStarted;
    private boolean resolving;
    private Path stagedAsset;

    MusicPlayer(Path instance, MediaProbe probe, LocalAudioTransport transport, Executor client, Random random) {
        this.transport = transport;
        this.client = client;
        this.random = random;
        library = new MusicLibrary(instance, probe);
        onClient(library.submit(library::open), initial -> {
            loading = false;
            preferences = initial.preferences();
            transport.setGain(preferences.gain());
            libraryNotice = initial.problem();
            if (initial.catalog() != null) {
                publishCatalog(initial.catalog());
                cleanupNeeded = !catalog.recoveryRequired();
            }
        }, () -> {
            loading = false;
            libraryNotice = "Music library could not be opened";
        });
    }

    /** The menu reference remains the same during screen resize and temporary screen changes. */
    public void observe(Object world, Object connection, Object menu, Context next) {
        if (closed) return;
        if (world == null || connection == null || menu == null) next = Context.NONE;
        if (next == Context.NONE) menu = null;
        if (this.world == world && this.connection == connection && this.menu == menu && context == next) return;
        stop();
        upNext.clear();
        this.world = world;
        this.connection = connection;
        this.menu = menu;
        context = next;
    }

    public View view() {
        return new View(context, preferences, catalog, findSong(song), state, position, duration, loading,
                state == State.PAUSED || context == Context.TABLE && (hasSelectedSongs() || !upNext.isEmpty()),
                context == Context.TABLE && queue != null,
                song != null && (state == State.PLAYING || state == State.PAUSED || state == State.PREPARING),
                notice != null ? notice : libraryNotice != null ? libraryNotice : preferencesNotice,
                List.copyOf(upNext), fromUpNext != null);
    }

    /** Runs one catalog operation on the library worker and publishes the committed result on the client. */
    public <T> CompletableFuture<T> editLibrary(LibraryEdit<T> edit) {
        if (closed) return CompletableFuture.failedFuture(new IllegalStateException("Music player is closed"));
        var result = new CompletableFuture<T>();
        library.submit(() -> {
            var current = library.catalog();
            T value = edit.apply(current);
            return new EditResult<>(value, current.snapshot());
        }).whenCompleteAsync((edited, failure) -> {
            if (failure != null) result.completeExceptionally(failure);
            else if (closed) result.cancel(false);
            else {
                publishCatalog(edited.catalog());
                result.complete(edited.value());
            }
        }, client);
        return result;
    }

    public void selectPlaylist(UUID playlist) {
        if (closed || loading || playlist.equals(preferences.playlistId()) || !hasPlaylist(playlist)) return;
        stop();
        changePreferences(new MusicPreferences(preferences.volume(), preferences.muted(),
                preferences.shuffle(), preferences.repeat(), playlist));
    }

    public void setVolume(float volume) {
        if (!Float.isFinite(volume)) return;
        changePreferences(new MusicPreferences(Math.clamp(volume, 0, 1), preferences.muted(),
                preferences.shuffle(), preferences.repeat(), preferences.playlistId()));
    }

    public void setMuted(boolean muted) {
        changePreferences(new MusicPreferences(preferences.volume(), muted,
                preferences.shuffle(), preferences.repeat(), preferences.playlistId()));
    }

    public void setShuffle(boolean shuffle) {
        changePreferences(new MusicPreferences(preferences.volume(), preferences.muted(),
                shuffle, preferences.repeat(), preferences.playlistId()));
        if (queue != null) {
            queue.setShuffled(preferences.shuffle(), fromUpNext != null ? playlistSong : trackStarted ? song : null);
        }
    }

    public void setRepeat(Repeat repeat) {
        changePreferences(new MusicPreferences(preferences.volume(), preferences.muted(),
                preferences.shuffle(), repeat, preferences.playlistId()));
    }

    /** Starts the selected playlist explicitly, or resumes a paused track. */
    public void play() {
        if (closed || loading || context == Context.NONE) return;
        if (state == State.PAUSED) {
            state = State.PREPARING;
            notice = null;
            if (stagedAsset != null) startStaged();
            else if (activeGeneration != 0) transport.resume();
            return;
        }
        if (context != Context.TABLE || state == State.PLAYING || state == State.PREPARING) return;
        stop();
        var tracks = playlistSongs(preferences.playlistId());
        if (tracks.isEmpty() && upNext.isEmpty()) {
            notice = "No songs in this playlist";
            return;
        }
        queue = new MusicQueue(tracks, preferences.shuffle(), random);
        advance();
    }

    /** Starts the selected playlist at one of its songs. Songs waiting in Up next stay there. */
    public void play(UUID id) {
        if (closed || loading || context != Context.TABLE) return;
        var tracks = playlistSongs(preferences.playlistId());
        if (!tracks.contains(id)) return;
        stop();
        queue = new MusicQueue(tracks, preferences.shuffle(), random);
        navigate(new Navigation(Direction.START, id));
    }

    /** Adds a song to the front or back of Up next. Returns false when it cannot be added. */
    public boolean enqueue(UUID id, boolean first) {
        if (closed || loading || context != Context.TABLE || findSong(id) == null || upNext.size() >= MAX_UP_NEXT) return false;
        upNext.add(first ? 0 : upNext.size(), new Queued(++nextQueuedId, id, preferences.playlistId()));
        return true;
    }

    public void removeQueued(long id) {
        upNext.removeIf(entry -> entry.id() == id);
    }

    public void clearUpNext() {
        upNext.clear();
    }

    public void preview(UUID id) {
        preview(id, null);
    }

    /** Previews an excerpt, which need not be saved. Null plays the whole song. */
    public void preview(UUID id, Range range) {
        if (closed || loading || context != Context.MANAGER || findSong(id) == null) return;
        stop();
        resolve(id, null, range, null);
    }

    public void pause() {
        if (state != State.PLAYING && state != State.PREPARING) return;
        if (activeGeneration != 0) {
            transport.pause();
            var current = transport.snapshot();
            if (current.generation() == activeGeneration) position = relative(current.positionMillis());
        }
        state = State.PAUSED;
    }

    public void seek(long positionMillis) {
        Song current = findSong(song);
        if (current == null || state == State.IDLE || state == State.ENDED || state == State.FAILED) return;
        long target = Math.clamp(positionMillis, 0, duration);
        if (activeGeneration != 0) transport.seek(rangeStart + target);
        // Frames drawn before the next tick already show the target.
        position = target;
    }

    public void next() {
        if (context == Context.TABLE && queue != null) advance();
    }

    public void previous() {
        if (context != Context.TABLE || queue == null || song == null) return;
        boolean restart = !preferences.shuffle() && position >= 3000;
        if (fromUpNext != null) {
            // Previous from a queued song returns to the playlist song it followed.
            if (restart || !queue.contains(playlistSong)) startQueued(fromUpNext);
            else navigate(new Navigation(Direction.START, playlistSong));
            return;
        }
        navigate(new Navigation(restart ? Direction.START : Direction.PREVIOUS, song));
    }

    public void stop() {
        retireOutput();
        queue = null;
        fromUpNext = null;
        playlistSong = null;
        song = null;
        trackStarted = false;
        position = 0;
        duration = 0;
        rangeStart = 0;
        rangeEnd = LocalAudioTransport.NO_END;
        state = State.IDLE;
        notice = null;
    }

    /** Poll once per client tick. Only the current transport generation may advance the queue. */
    public void tick() {
        if (closed) return;
        if (preferencesTicks > 0 && --preferencesTicks == 0) savePreferences();
        if (cleanupRetryTicks > 0) cleanupRetryTicks--;
        if (activeGeneration != 0) {
            var current = transport.snapshot();
            if (current.generation() == activeGeneration) observeTransport(current);
        }
        collectIfIdle();
    }

    private void observeTransport(LocalAudioTransport.Snapshot current) {
        state = current.state();
        position = relative(current.positionMillis());
        duration = relative(Math.min(current.durationMillis(), rangeEnd));
        if (current.error() != null) notice = current.error();
        if (!trackStarted && state == State.PLAYING) {
            trackStarted = true;
            if (queue != null && fromUpNext == null) queue.played(song);
        }
        if (state == State.FAILED) retireOutput();
        if (state != State.ENDED) return;
        retireOutput();
        if (queue == null) return;
        if (preferences.repeat() != Repeat.ONE) advance();
        else if (fromUpNext != null) startQueued(fromUpNext);
        else navigate(new Navigation(Direction.START, song));
    }

    /** Plays the next queued song, or continues the playlist from where it was left. */
    private void advance() {
        if (!upNext.isEmpty()) {
            startQueued(upNext.removeFirst());
            return;
        }
        fromUpNext = null;
        navigate(new Navigation(Direction.NEXT, playlistSong));
    }

    private void startQueued(Queued entry) {
        resolve(entry.song(), null, entryRange(entry.playlist(), entry.song()), entry);
    }

    private void navigate(Navigation navigation) {
        UUID candidate = null;
        if (navigation.direction() == Direction.START && navigation.tried().isEmpty()
                && queue.contains(navigation.anchor())) {
            candidate = navigation.anchor();
        }
        if (candidate == null) {
            if (navigation.direction() == Direction.PREVIOUS) {
                candidate = queue.previous(navigation.anchor(), preferences.repeat(), navigation.tried());
                if (candidate == null && navigation.tried().isEmpty() && queue.contains(navigation.anchor())) {
                    candidate = navigation.anchor();
                }
            } else {
                candidate = queue.next(navigation.anchor(), preferences.repeat(), navigation.tried());
            }
        }
        if (candidate != null && navigation.tried().add(candidate)) {
            resolve(candidate, navigation, entryRange(preferences.playlistId(), candidate), null);
        } else {
            retireOutput();
            state = State.ENDED;
            if (!navigation.tried().isEmpty()) {
                playlistSong = null;
                song = null;
                position = 0;
                duration = 0;
                notice = "No available tracks in this direction";
            }
        }
    }

    private void resolve(UUID id, Navigation navigation, Range range, Queued queued) {
        retireOutput();
        fromUpNext = queued;
        if (navigation != null) playlistSong = id;
        song = id;
        trackStarted = false;
        position = 0;
        rangeStart = range == null ? 0 : range.startMillis();
        rangeEnd = range == null ? LocalAudioTransport.NO_END : range.endMillis();
        duration = range == null ? findSong(id).format().durationMillis() : range.lengthMillis();
        state = State.PREPARING;
        if (navigation == null || navigation.tried().size() == 1) notice = null;
        resolving = true;
        long requested = revision;
        onClient(library.submit(() -> library.catalog().resolveAsset(id)), path -> {
            if (revision != requested) return;
            resolving = false;
            stagedAsset = path;
            if (state != State.PAUSED) startStaged();
        }, () -> {
            if (revision != requested) return;
            resolving = false;
            notice = "Skipped an unavailable music file";
            if (state != State.PAUSED && queued != null) {
                advance();
                if (notice == null) notice = "Skipped an unavailable music file";
            } else if (navigation != null && state != State.PAUSED) navigate(navigation);
            else state = State.FAILED;
        });
    }

    private void startStaged() {
        Song current = findSong(song);
        if (current == null) {
            stop();
            return;
        }
        activeGeneration = ++generation;
        transport.play(activeGeneration, stagedAsset, current.format(), rangeStart + position, rangeEnd);
        stagedAsset = null;
    }

    private void retireOutput() {
        revision++;
        activeGeneration = 0;
        resolving = false;
        stagedAsset = null;
        transport.stop();
    }

    private void publishCatalog(MusicCatalog.Snapshot updated) {
        var oldSongs = songs;
        songs = updated.songs().stream().collect(Collectors.toUnmodifiableMap(Song::id, Function.identity()));
        cleanupNeeded |= oldSongs.keySet().stream().anyMatch(id -> !songs.containsKey(id))
                || catalog != null && catalog.recoveryRequired() && !updated.recoveryRequired();
        catalog = updated;
        if (!hasPlaylist(preferences.playlistId())) selectPlaylist(MusicCatalog.ALL_SONGS);
        upNext.removeIf(entry -> !songs.containsKey(entry.song()));
        if (song != null && !songs.containsKey(song)) stop();
        if (queue != null) {
            var availableIds = new HashSet<>(songs.keySet());
            availableIds.retainAll(playlistSongs(preferences.playlistId()));
            queue.retain(availableIds);
        }
    }

    private boolean hasPlaylist(UUID id) {
        return MusicCatalog.ALL_SONGS.equals(id)
                || catalog != null && catalog.playlists().stream().anyMatch(playlist -> playlist.id().equals(id));
    }

    private List<UUID> playlistSongs(UUID id) {
        if (catalog == null) return List.of();
        if (MusicCatalog.ALL_SONGS.equals(id)) return catalog.allSongs().songs();
        return catalog.playlists().stream().filter(playlist -> playlist.id().equals(id)).findFirst()
                .map(MusicCatalog.Playlist::songs).orElseGet(List::of);
    }

    /** A trim edit applies the next time its entry starts. */
    private Range entryRange(UUID playlist, UUID id) {
        return catalog.playlists().stream().filter(list -> list.id().equals(playlist)).findFirst()
                .map(list -> list.ranges().get(id)).orElse(null);
    }

    private long relative(long sourceMillis) {
        return Math.max(0, sourceMillis - rangeStart);
    }

    private boolean hasSelectedSongs() {
        UUID id = preferences.playlistId();
        return MusicCatalog.ALL_SONGS.equals(id) ? !songs.isEmpty() : !playlistSongs(id).isEmpty();
    }

    private Song findSong(UUID id) {
        return id == null ? null : songs.get(id);
    }

    private void changePreferences(MusicPreferences updated) {
        if (closed || loading || preferences.equals(updated)) return;
        if (preferences.gain() != updated.gain()) transport.setGain(updated.gain());
        preferences = updated;
        preferencesTicks = 20;
    }

    private void savePreferences() {
        MusicPreferences saving = preferences;
        onClient(library.submit(() -> {
            library.save(saving);
            return null;
        }), ignored -> preferencesNotice = null, () -> preferencesNotice = "Music preferences could not be saved");
    }

    private void collectIfIdle() {
        if (!cleanupNeeded || cleanupInFlight || cleanupRetryTicks > 0 || catalog == null || catalog.recoveryRequired()
                || resolving || activeGeneration != 0 || stagedAsset != null) return;
        cleanupNeeded = false;
        cleanupInFlight = true;
        onClient(library.submit(() -> library.catalog().collectUnreferencedAssets()), ignored -> cleanupInFlight = false,
                () -> {
                    cleanupInFlight = false;
                    cleanupNeeded = true;
                    cleanupRetryTicks = 40;
                });
    }

    private <T> void onClient(CompletableFuture<T> result, Consumer<T> success, Runnable failed) {
        result.whenCompleteAsync((value, error) -> {
            if (closed) return;
            if (error == null) success.accept(value);
            else failed.run();
        }, client);
    }

    @Override
    public void close() {
        if (closed) return;
        stop();
        transport.close();
        if (preferencesTicks > 0) savePreferences();
        collectIfIdle();
        closed = true;
        world = connection = menu = null;
        context = Context.NONE;
        library.close();
    }
}
