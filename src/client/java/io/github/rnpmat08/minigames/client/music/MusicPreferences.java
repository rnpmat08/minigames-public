package io.github.rnpmat08.minigames.client.music;

import io.github.rnpmat08.minigames.client.music.catalog.MusicCatalog;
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
import java.util.Objects;
import java.util.Properties;
import java.util.UUID;

public record MusicPreferences(float volume, boolean muted, boolean shuffle, Repeat repeat, UUID playlistId) {
    public enum Repeat { OFF, ALL, ONE }

    static final MusicPreferences DEFAULT = new MusicPreferences(1, false, false, Repeat.OFF, MusicCatalog.ALL_SONGS);
    private static final int MAX_BYTES = 4096;

    public MusicPreferences {
        if (!Float.isFinite(volume) || volume < 0 || volume > 1) throw new IllegalArgumentException("Invalid music volume");
        Objects.requireNonNull(repeat);
        Objects.requireNonNull(playlistId);
    }

    float gain() {
        return muted ? 0 : volume;
    }

    static MusicPreferences read(Path file) throws IOException {
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return DEFAULT;
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw new IOException("Music preferences exceed the size limit");
            var values = new Properties();
            values.load(new StringReader(new String(bytes, StandardCharsets.UTF_8)));
            return new MusicPreferences(Float.parseFloat(values.getProperty("volume", "1")),
                    Boolean.parseBoolean(values.getProperty("muted", "false")),
                    Boolean.parseBoolean(values.getProperty("shuffle", "false")),
                    Repeat.valueOf(values.getProperty("repeat", "OFF")),
                    UUID.fromString(values.getProperty("playlist", MusicCatalog.ALL_SONGS.toString())));
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Music preferences are invalid", invalid);
        }
    }

    void save(Path file) throws IOException {
        var values = new Properties();
        values.setProperty("volume", Float.toString(volume));
        values.setProperty("muted", Boolean.toString(muted));
        values.setProperty("shuffle", Boolean.toString(shuffle));
        values.setProperty("repeat", repeat.name());
        values.setProperty("playlist", playlistId.toString());
        var text = new StringWriter();
        values.store(text, null);
        Path draft = Files.createTempFile(file.getParent(), "minigames-music-", ".tmp");
        try {
            try (var output = FileChannel.open(draft, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                var bytes = ByteBuffer.wrap(text.toString().getBytes(StandardCharsets.UTF_8));
                while (bytes.hasRemaining()) output.write(bytes);
                output.force(true);
            }
            Files.move(draft, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(draft);
        }
    }
}
