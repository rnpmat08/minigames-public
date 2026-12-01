package io.github.rnpmat08.minigames.client.music.catalog;

import io.github.rnpmat08.minigames.client.music.MediaProbe;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Properties;
import java.util.UUID;

final class CatalogManifest {
    private static final int MAX_MANIFEST_BYTES = 12 * 1024 * 1024;
    private static final String VERSION = "1";
    /** Written only when a playlist entry has a trim, so untrimmed libraries stay readable by older builds. */
    private static final String TRIMMED_VERSION = "2";

    record Data(LinkedHashMap<UUID, MusicCatalog.Song> songs,
                LinkedHashMap<UUID, MusicCatalog.Playlist> playlists) {
        Data() {
            this(new LinkedHashMap<>(), new LinkedHashMap<>());
        }

        Data copy() {
            return new Data(new LinkedHashMap<>(songs), new LinkedHashMap<>(playlists));
        }
    }

    static final class UnsupportedVersion extends IOException {
        UnsupportedVersion(String version) {
            super("Unsupported music catalog version: " + version);
        }
    }

    private final Path directory;
    private final Path primary;
    private final Path backup;

    CatalogManifest(Path directory) {
        this.directory = directory;
        primary = directory.resolve("catalog.properties");
        backup = directory.resolve("catalog.previous.properties");
    }

    Data loadPrimary() throws IOException {
        return read(primary);
    }

    boolean isUninitialized() {
        return Files.notExists(primary, LinkOption.NOFOLLOW_LINKS)
                && Files.notExists(backup, LinkOption.NOFOLLOW_LINKS);
    }

    Data initialize() throws IOException {
        var empty = new Data();
        writeAtomically(primary, encode(empty));
        return empty;
    }

    Data loadBackup() throws IOException {
        return read(backup);
    }

    void commit(Data previous, Data next) throws IOException {
        byte[] nextBytes = encode(next);
        writeAtomically(backup, encode(previous));
        writeAtomically(primary, nextBytes);
    }

    void checkpoint(Data current) throws IOException {
        writeAtomically(backup, encode(current));
    }

    void restore(Data recovered) throws IOException {
        if (Files.exists(primary, LinkOption.NOFOLLOW_LINKS)) {
            byte[] original = readBytes(primary);
            Path saved = Files.createTempFile(directory, "catalog-damaged-", ".properties");
            writeFully(saved, original);
        }
        writeAtomically(primary, encode(recovered));
    }

    private static Data read(Path path) throws IOException {
        Properties values = new Properties();
        try {
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(readBytes(path))).toString();
            values.load(new StringReader(text));
            String version = required(values, "version");
            if (!VERSION.equals(version) && !TRIMMED_VERSION.equals(version)) throw new UnsupportedVersion(version);
            return decode(values, TRIMMED_VERSION.equals(version));
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Malformed music catalog", invalid);
        }
    }

    private static byte[] readBytes(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Music catalog file missing or unreadable: " + path.getFileName());
        }
        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = input.readNBytes(MAX_MANIFEST_BYTES + 1);
            if (bytes.length > MAX_MANIFEST_BYTES) throw new IOException("Music catalog exceeds the size limit");
            return bytes;
        }
    }

    private static Data decode(Properties values, boolean trimmed) {
        var result = new Data();
        var digests = new HashSet<String>();
        long totalBytes = 0;
        int songCount = count(values, "songs", MusicCatalog.MAX_SONGS);
        for (int i = 0; i < songCount; i++) {
            String prefix = "song." + i + ".";
            UUID id = UUID.fromString(required(values, prefix + "id"));
            var metadata = new MusicCatalog.Metadata(required(values, prefix + "title"),
                    required(values, prefix + "artist"), required(values, prefix + "tags"));
            var format = new MediaProbe.Format(Long.parseLong(required(values, prefix + "duration")),
                    Integer.parseInt(required(values, prefix + "rate")),
                    Integer.parseInt(required(values, prefix + "channels")));
            var song = new MusicCatalog.Song(id, required(values, prefix + "digest"),
                    metadata, format, Long.parseLong(required(values, prefix + "bytes")));
            if (result.songs().putIfAbsent(id, song) != null || !digests.add(song.digest())) {
                throw new IllegalArgumentException("Duplicate song identity");
            }
            totalBytes += song.bytes();
            if (totalBytes > MusicCatalog.MAX_LIBRARY_BYTES) throw new IllegalArgumentException("Storage limit exceeded");
        }
        int playlistCount = count(values, "playlists", MusicCatalog.MAX_PLAYLISTS);
        for (int i = 0; i < playlistCount; i++) {
            String prefix = "playlist." + i + ".";
            UUID id = UUID.fromString(required(values, prefix + "id"));
            if (id.equals(MusicCatalog.ALL_SONGS)) throw new IllegalArgumentException("Reserved playlist id");
            String entries = required(values, prefix + "entries");
            var songIds = new ArrayList<UUID>();
            if (!entries.isEmpty()) {
                for (String entry : entries.split(",", MusicCatalog.MAX_ENTRIES + 1)) {
                    UUID songId = UUID.fromString(entry);
                    if (!result.songs().containsKey(songId)) throw new IllegalArgumentException("Dangling playlist entry");
                    songIds.add(songId);
                }
            }
            var ranges = new HashMap<UUID, MusicCatalog.Range>();
            String saved = trimmed ? values.getProperty(prefix + "ranges", "") : "";
            if (!saved.isEmpty()) {
                for (String entry : saved.split(",", MusicCatalog.MAX_ENTRIES + 1)) {
                    String[] parts = entry.split(":", 4);
                    int index = Integer.parseInt(parts[0]);
                    if (parts.length != 3 || index < 0 || index >= songIds.size()) {
                        throw new IllegalArgumentException("Invalid trim entry");
                    }
                    var range = new MusicCatalog.Range(Long.parseLong(parts[1]), Long.parseLong(parts[2]));
                    MusicCatalog.requireWithin(result.songs().get(songIds.get(index)), range);
                    if (ranges.putIfAbsent(songIds.get(index), range) != null) {
                        throw new IllegalArgumentException("Duplicate trim entry");
                    }
                }
            }
            var playlist = new MusicCatalog.Playlist(id, required(values, prefix + "name"), songIds, ranges);
            if (result.playlists().putIfAbsent(id, playlist) != null) {
                throw new IllegalArgumentException("Duplicate playlist identity");
            }
        }
        return result;
    }

    private static byte[] encode(Data data) throws IOException {
        var values = new Properties();
        boolean trimmed = data.playlists().values().stream().anyMatch(playlist -> !playlist.ranges().isEmpty());
        values.setProperty("version", trimmed ? TRIMMED_VERSION : VERSION);
        values.setProperty("songs", Integer.toString(data.songs().size()));
        values.setProperty("playlists", Integer.toString(data.playlists().size()));
        int index = 0;
        for (var song : data.songs().values()) {
            String prefix = "song." + index++ + ".";
            values.setProperty(prefix + "id", song.id().toString());
            values.setProperty(prefix + "digest", song.digest());
            values.setProperty(prefix + "title", song.metadata().title());
            values.setProperty(prefix + "artist", song.metadata().artist());
            values.setProperty(prefix + "tags", song.metadata().tags());
            values.setProperty(prefix + "duration", Long.toString(song.format().durationMillis()));
            values.setProperty(prefix + "rate", Integer.toString(song.format().sampleRate()));
            values.setProperty(prefix + "channels", Integer.toString(song.format().channels()));
            values.setProperty(prefix + "bytes", Long.toString(song.bytes()));
        }
        index = 0;
        for (var playlist : data.playlists().values()) {
            String prefix = "playlist." + index++ + ".";
            values.setProperty(prefix + "id", playlist.id().toString());
            values.setProperty(prefix + "name", playlist.name());
            values.setProperty(prefix + "entries", playlist.songs().stream().map(UUID::toString)
                    .collect(java.util.stream.Collectors.joining(",")));
            if (!playlist.ranges().isEmpty()) {
                var ranges = new ArrayList<String>();
                for (int entry = 0; entry < playlist.songs().size(); entry++) {
                    var range = playlist.ranges().get(playlist.songs().get(entry));
                    if (range != null) ranges.add(entry + ":" + range.startMillis() + ":" + range.endMillis());
                }
                values.setProperty(prefix + "ranges", String.join(",", ranges));
            }
        }
        var writer = new StringWriter();
        values.store(writer, null);
        byte[] bytes = writer.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_MANIFEST_BYTES) throw new IOException("Music catalog exceeds the size limit");
        return bytes;
    }

    private void writeAtomically(Path destination, byte[] contents) throws IOException {
        Path draft = Files.createTempFile(directory, "catalog-", ".tmp");
        try {
            writeFully(draft, contents);
            // A file system without atomic replacement leaves the previous library readable.
            Files.move(draft, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(draft);
        }
    }

    private static void writeFully(Path path, byte[] bytes) throws IOException {
        try (var channel = FileChannel.open(path, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
            var buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) channel.write(buffer);
            channel.force(true);
        }
    }

    private static String required(Properties values, String key) {
        String value = values.getProperty(key);
        if (value == null) throw new IllegalArgumentException("Missing catalog property: " + key);
        return value;
    }

    private static int count(Properties values, String key, int maximum) {
        int count = Integer.parseInt(required(values, key));
        if (count < 0 || count > maximum) throw new IllegalArgumentException("Catalog count exceeds limit: " + key);
        return count;
    }
}
