package io.github.rnpmat08.minigames.client.music.catalog;

import io.github.rnpmat08.minigames.client.music.MediaProbe;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** One writer owns an instance-local catalog. Call I/O methods on a worker thread. */
public final class MusicCatalog implements AutoCloseable {
    public static final UUID ALL_SONGS = new UUID(0, 0);
    static final int MAX_SONGS = 1000;
    static final int MAX_PLAYLISTS = 100;
    static final int MAX_ENTRIES = 1000;
    static final long MAX_FILE_BYTES = 100L * 1024 * 1024;
    static final long MAX_LIBRARY_BYTES = 4L * 1024 * 1024 * 1024;
    static final long MAX_DURATION_MILLIS = 2 * 60 * 60 * 1000L;
    /** Shortest playable excerpt, so a repeated trim cannot restart the output continuously. */
    public static final long MIN_RANGE_MILLIS = 1000;
    private static final Comparator<Song> SONG_ORDER = Comparator
            .comparing((Song song) -> song.metadata().title(), String.CASE_INSENSITIVE_ORDER)
            .thenComparing(Song::id);

    public record Metadata(String title, String artist, String tags) {
        public Metadata {
            title = text(title, 120, false);
            artist = text(artist, 120, true);
            tags = text(tags, 240, true);
        }
    }

    public record Song(UUID id, String digest, Metadata metadata, MediaProbe.Format format, long bytes) {
        public Song {
            Objects.requireNonNull(id);
            Objects.requireNonNull(metadata);
            Objects.requireNonNull(format);
            if (!validDigest(digest) || bytes <= 0 || bytes > MAX_FILE_BYTES
                    || format.durationMillis() > MAX_DURATION_MILLIS) {
                throw new IllegalArgumentException("Invalid song file information");
            }
        }
    }

    /** A playlist entry's excerpt on the source timeline. The imported file is never changed. */
    public record Range(long startMillis, long endMillis) {
        public Range {
            if (startMillis < 0 || endMillis < startMillis || endMillis - startMillis < MIN_RANGE_MILLIS) {
                throw new IllegalArgumentException("A trim must be at least one second long");
            }
        }

        public long lengthMillis() {
            return endMillis - startMillis;
        }
    }

    /** Entries without a range play in full. */
    public record Playlist(UUID id, String name, List<UUID> songs, Map<UUID, Range> ranges) {
        public Playlist(UUID id, String name, List<UUID> songs) {
            this(id, name, songs, Map.of());
        }

        public Playlist {
            Objects.requireNonNull(id);
            name = text(name, 120, false);
            songs = List.copyOf(songs);
            if (songs.stream().distinct().count() != songs.size()) {
                throw new IllegalArgumentException("A playlist cannot contain the same song twice");
            }
            if (!id.equals(ALL_SONGS) && songs.size() > MAX_ENTRIES) {
                throw new IllegalArgumentException("Playlist has reached its entry limit");
            }
            ranges = Map.copyOf(ranges);
            if (!ranges.isEmpty() && (id.equals(ALL_SONGS) || !new HashSet<>(songs).containsAll(ranges.keySet()))) {
                throw new IllegalArgumentException("A trim needs a custom playlist entry");
            }
        }
    }

    public record Snapshot(List<Song> songs, List<Playlist> playlists, boolean recoveryRequired) {
        public Snapshot {
            songs = List.copyOf(songs);
            playlists = List.copyOf(playlists);
        }

        public Playlist allSongs() {
            return new Playlist(ALL_SONGS, "All Songs", songs.stream().sorted(SONG_ORDER).map(Song::id).toList());
        }
    }

    public enum ImportStatus { IMPORTED, DUPLICATE, REPAIRED }

    public record ImportResult(Song song, ImportStatus status) {}

    private final Path assets;
    private final CatalogManifest manifest;
    private final MediaProbe probe;
    private final FileChannel lockChannel;
    private final FileLock lock;
    private CatalogManifest.Data data;
    private boolean recoveryRequired;
    private boolean closed;
    private IOException recoveryError;

    public static MusicCatalog open(Path root, MediaProbe probe) throws IOException {
        return new MusicCatalog(root, probe);
    }

    private MusicCatalog(Path root, MediaProbe probe) throws IOException {
        this.probe = Objects.requireNonNull(probe);
        Path directory = root.toAbsolutePath().normalize();
        createDirectory(directory);
        lockChannel = FileChannel.open(directory.resolve("library.lock"), StandardOpenOption.CREATE,
                StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
        try {
            FileLock acquired = lockChannel.tryLock();
            if (acquired == null) throw new IOException("Music library is open in another process");
            lock = acquired;
            assets = directory.resolve("assets");
            createDirectory(assets);
            manifest = new CatalogManifest(directory);
            load();
        } catch (IOException | RuntimeException failure) {
            try {
                lockChannel.close();
            } catch (IOException closeError) {
                failure.addSuppressed(closeError);
            }
            if (failure instanceof OverlappingFileLockException) {
                throw new IOException("Music library is already open", failure);
            }
            throw failure;
        }
    }

    private void load() throws IOException {
        if (manifest.isUninitialized()) {
            try (var files = Files.newDirectoryStream(assets)) {
                for (Path path : files) {
                    if (isAssetName(path.getFileName().toString())) {
                        throw new IOException("Managed music exists but both catalog manifests are missing");
                    }
                }
            }
            data = manifest.initialize();
            return;
        }
        try {
            data = manifest.loadPrimary();
        } catch (IOException unreadable) {
            try {
                data = manifest.loadBackup();
            } catch (IOException backupFailure) {
                unreadable.addSuppressed(backupFailure);
                throw unreadable;
            }
            recoveryRequired = true;
            recoveryError = unreadable;
        }
    }

    public synchronized Snapshot snapshot() {
        return new Snapshot(new ArrayList<>(data.songs().values()),
                new ArrayList<>(data.playlists().values()), recoveryRequired);
    }

    public synchronized void restoreBackup() throws IOException {
        requireOpen();
        if (!recoveryRequired) return;
        if (recoveryError instanceof CatalogManifest.UnsupportedVersion) {
            throw new IOException("Open this library with a compatible mod version", recoveryError);
        }
        manifest.restore(data);
        recoveryRequired = false;
        recoveryError = null;
    }

    public synchronized ImportResult importMp3(Path source) throws IOException {
        requireWritable();
        if (!regular(source)) throw new IOException("Select a readable regular MP3 file");
        Path draft = Files.createTempFile(assets, "import-", ".part");
        try {
            MessageDigest hash = sha256();
            long bytes;
            try (var input = new DigestInputStream(Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS), hash);
                    var output = Files.newOutputStream(draft, LinkOption.NOFOLLOW_LINKS)) {
                byte[] buffer = new byte[64 * 1024];
                bytes = 0;
                for (int read; (read = input.read(buffer)) != -1;) {
                    bytes += read;
                    if (bytes > MAX_FILE_BYTES) throw new IOException("MP3 exceeds the import size limit");
                    output.write(buffer, 0, read);
                }
            }
            if (bytes == 0) throw new IOException("The selected file is empty");
            String digest = HexFormat.of().formatHex(hash.digest());
            Path destination = assetPath(digest);
            Song existing = data.songs().values().stream()
                    .filter(song -> song.digest().equals(digest)).findFirst().orElse(null);
            boolean sameBytes = regular(destination) && Files.size(destination) == bytes
                    && digest.equals(hashFile(destination));
            if (existing != null && sameBytes) {
                return new ImportResult(existing, ImportStatus.DUPLICATE);
            }
            if (existing == null && data.songs().size() >= MAX_SONGS) throw new IOException("Song limit reached");
            MediaProbe.Format format = probe.inspect(draft);
            if (format.durationMillis() > MAX_DURATION_MILLIS) throw new IOException("Track exceeds the duration limit");
            if (!sameBytes) {
                if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS) && !regular(destination)) {
                    throw new IOException("Managed asset path is not a regular file");
                }
                long replacing = regular(destination) ? Files.size(destination) : 0;
                if (managedBytes() - replacing + bytes > MAX_LIBRARY_BYTES) throw new IOException("Music storage limit reached");
                try (var channel = FileChannel.open(draft, StandardOpenOption.WRITE)) {
                    channel.force(true);
                }
                Files.move(draft, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
            if (existing != null) return new ImportResult(existing, ImportStatus.REPAIRED);
            Song added = new Song(UUID.randomUUID(), digest, new Metadata(sourceTitle(source), "", ""), format, bytes);
            var next = data.copy();
            next.songs().put(added.id(), added);
            commit(next);
            return new ImportResult(added, ImportStatus.IMPORTED);
        } finally {
            Files.deleteIfExists(draft);
        }
    }

    public synchronized void editSong(UUID songId, Metadata metadata) throws IOException {
        requireWritable();
        Song song = requireSong(songId);
        if (song.metadata().equals(metadata)) return;
        var next = data.copy();
        next.songs().put(songId, new Song(songId, song.digest(), metadata, song.format(), song.bytes()));
        commit(next);
    }

    /** Counts affected custom playlists. The permanent All Songs view is derived automatically. */
    public synchronized int referenceCount(UUID songId) {
        requireSong(songId);
        return (int) data.playlists().values().stream().filter(list -> list.songs().contains(songId)).count();
    }

    /** Removes the catalog entry atomically. Collect the asset only after its player lease has ended. */
    public synchronized void deleteSong(UUID songId) throws IOException {
        requireWritable();
        requireSong(songId);
        var next = data.copy();
        next.songs().remove(songId);
        next.playlists().replaceAll((id, list) -> list.songs().contains(songId)
                ? withSongs(list, list.name(), list.songs().stream().filter(song -> !song.equals(songId)).toList())
                : list);
        commit(next);
    }

    public synchronized Playlist createPlaylist(String name) throws IOException {
        requireWritable();
        if (data.playlists().size() >= MAX_PLAYLISTS) throw new IOException("Playlist limit reached");
        var next = data.copy();
        var playlist = new Playlist(UUID.randomUUID(), name, List.of());
        next.playlists().put(playlist.id(), playlist);
        commit(next);
        return playlist;
    }

    /** Replaces a custom playlist's label and ordered entries in one commit. Remaining entries keep their trims. */
    public synchronized void editPlaylist(UUID id, String name, List<UUID> songs) throws IOException {
        requireWritable();
        Playlist old = requirePlaylist(id);
        var updated = withSongs(old, name, songs);
        updated.songs().forEach(this::requireSong);
        if (old.equals(updated)) return;
        var next = data.copy();
        next.playlists().put(id, updated);
        commit(next);
    }

    /** Sets one entry's excerpt. Null, or the whole song, removes the trim. */
    public synchronized void trimEntry(UUID playlistId, UUID songId, Range range) throws IOException {
        requireWritable();
        Playlist old = requirePlaylist(playlistId);
        Song song = requireSong(songId);
        if (!old.songs().contains(songId)) throw new IllegalArgumentException("That song is not in this playlist");
        var ranges = new HashMap<>(old.ranges());
        if (range == null || range.startMillis() == 0 && range.endMillis() == song.format().durationMillis()) {
            ranges.remove(songId);
        } else {
            requireWithin(song, range);
            ranges.put(songId, range);
        }
        var updated = new Playlist(playlistId, old.name(), old.songs(), ranges);
        if (old.equals(updated)) return;
        var next = data.copy();
        next.playlists().put(playlistId, updated);
        commit(next);
    }

    static void requireWithin(Song song, Range range) {
        if (range.endMillis() > song.format().durationMillis()) {
            throw new IllegalArgumentException("A trim must end within the song");
        }
    }

    private static Playlist withSongs(Playlist old, String name, List<UUID> songs) {
        var ranges = new HashMap<>(old.ranges());
        ranges.keySet().retainAll(new HashSet<>(songs));
        return new Playlist(old.id(), name, songs, ranges);
    }

    public synchronized void deletePlaylist(UUID id) throws IOException {
        requireWritable();
        requirePlaylist(id);
        var next = data.copy();
        next.playlists().remove(id);
        commit(next);
    }

    public synchronized Path resolveAsset(UUID songId) throws IOException {
        requireOpen();
        Song song = requireSong(songId);
        Path path = assetPath(song.digest());
        if (!regular(path) || !Files.isReadable(path) || Files.size(path) != song.bytes()) {
            throw new IOException("Music file is missing, changed, or inaccessible");
        }
        return path;
    }

    /**
     * Reclaims abandoned imports and removed assets. Call when playback and import are idle.
     * Refresh the recovery copy before removing any of its old assets.
     */
    public synchronized int collectUnreferencedAssets() throws IOException {
        requireWritable();
        manifest.checkpoint(data);
        var referenced = data.songs().values().stream().map(Song::digest).collect(
                java.util.stream.Collectors.toUnmodifiableSet());
        int removed = 0;
        try (var paths = Files.newDirectoryStream(assets)) {
            for (Path path : paths) {
                if (!regular(path)) continue;
                String name = path.getFileName().toString();
                boolean abandonedDraft = name.matches("import-[0-9]+\\.part");
                boolean unreferencedAsset = isAssetName(name) && !referenced.contains(name.substring(0, 64));
                if ((abandonedDraft || unreferencedAsset) && Files.deleteIfExists(path)) removed++;
            }
        }
        return removed;
    }

    private void commit(CatalogManifest.Data next) throws IOException {
        manifest.commit(data, next);
        data = next;
    }

    private long managedBytes() throws IOException {
        long size = 0;
        try (var paths = Files.newDirectoryStream(assets)) {
            for (Path path : paths) {
                if (isAssetName(path.getFileName().toString()) && regular(path)) {
                    size += Math.min(MAX_LIBRARY_BYTES, Files.size(path));
                    if (size >= 2 * MAX_LIBRARY_BYTES) return size;
                }
            }
        }
        return size;
    }

    private Path assetPath(String digest) {
        return assets.resolve(digest + ".mp3");
    }

    private Song requireSong(UUID id) {
        Song song = data.songs().get(id);
        if (song == null) throw new IllegalArgumentException("Unknown song");
        return song;
    }

    private Playlist requirePlaylist(UUID id) {
        if (ALL_SONGS.equals(id)) throw new IllegalArgumentException("All Songs is maintained automatically");
        Playlist playlist = data.playlists().get(id);
        if (playlist == null) throw new IllegalArgumentException("Unknown playlist");
        return playlist;
    }

    private void requireOpen() throws IOException {
        if (closed || !lock.isValid()) throw new IOException("Music library is closed");
    }

    private void requireWritable() throws IOException {
        requireOpen();
        if (recoveryRequired) throw new IOException("Recover the music library before making changes", recoveryError);
    }

    @Override
    public synchronized void close() throws IOException {
        if (!closed) {
            closed = true;
            lockChannel.close();
        }
    }

    private static void createDirectory(Path path) throws IOException {
        try {
            Files.createDirectory(path);
        } catch (FileAlreadyExistsException alreadyExists) {
            if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) throw alreadyExists;
        }
        if (!path.toRealPath().equals(path.getParent().toRealPath().resolve(path.getFileName()))) {
            throw new IOException("Music library directory redirects outside the managed location");
        }
    }

    private static boolean regular(Path path) {
        return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS);
    }

    static boolean validDigest(String digest) {
        return digest != null && digest.matches("[a-f0-9]{64}");
    }

    private static boolean isAssetName(String name) {
        return name.length() == 68 && name.endsWith(".mp3") && validDigest(name.substring(0, 64));
    }

    private static String hashFile(Path path) throws IOException {
        MessageDigest hash = sha256();
        try (var input = new DigestInputStream(Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS), hash)) {
            input.transferTo(java.io.OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(hash.digest());
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    private static String sourceTitle(Path path) {
        String title = path.getFileName().toString();
        if (title.toLowerCase(Locale.ROOT).endsWith(".mp3")) title = title.substring(0, title.length() - 4);
        title = title.codePoints().filter(code -> !Character.isISOControl(code)).limit(120)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString().strip();
        return title.isEmpty() ? "Untitled" : title;
    }

    private static String text(String input, int limit, boolean optional) {
        String value = Objects.requireNonNull(input).strip();
        if ((!optional && value.isEmpty()) || value.codePointCount(0, value.length()) > limit
                || value.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid catalog text");
        }
        return value;
    }
}
