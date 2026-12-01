package io.github.rnpmat08.minigames.client.music.catalog;

import io.github.rnpmat08.minigames.client.music.MediaProbe;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

public final class CatalogChecks {
    private static final MediaProbe PROBE = file -> {
        try (var stream = Files.newInputStream(file)) {
            if (stream.read() != 85) throw new IOException("Unsupported fixture");
        }
        return new MediaProbe.Format(12_000, 44_100, 2);
    };

    public static void main(String[] args) throws IOException {
        Path temporary = Files.createTempDirectory("minigames-music-checks-");
        try {
            verifyImportAndReferences(temporary.resolve("catalog"));
            verifyRecovery(temporary.resolve("recovery"));
            verifyFailedCommit(temporary.resolve("failed-commit"));
            verifyLostManifests(temporary.resolve("lost-manifests"));
            verifyTrims(temporary.resolve("trims"));
            System.out.println("Music catalog checks passed");
        } finally {
            try (var paths = Files.walk(temporary)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    private static void verifyImportAndReferences(Path root) throws IOException {
        Path external = fixture(root.resolveSibling("Starter Track.mp3"), 1);
        Path second = fixture(root.resolveSibling("Other Track.mp3"), 2);
        Path duplicate = fixture(root.resolveSibling("Same bytes.mp3"), 1);
        Path invalid = Files.write(root.resolveSibling("invalid.mp3"), new byte[]{99});
        MusicCatalog.Song first;
        MusicCatalog.Song other;
        MusicCatalog.Playlist playlist;
        try (var library = MusicCatalog.open(root, PROBE)) {
            expectIo(() -> MusicCatalog.open(root, PROBE));
            expectIo(() -> library.importMp3(invalid));
            first = library.importMp3(external).song();
            check(library.importMp3(duplicate).equals(new MusicCatalog.ImportResult(first,
                    MusicCatalog.ImportStatus.DUPLICATE)), "Duplicate must return original ID and metadata");
            other = library.importMp3(second).song();
            playlist = library.createPlaylist("Mixed");
            library.editPlaylist(playlist.id(), "Weekend", List.of(other.id(), first.id()));
            expectArgument(() -> library.editPlaylist(playlist.id(), "No duplicates", List.of(first.id(), first.id())));
            expectArgument(() -> library.deletePlaylist(MusicCatalog.ALL_SONGS));
            library.editSong(first.id(), new MusicCatalog.Metadata("Éditions", "Artist", "jazz"));
            check(library.snapshot().allSongs().songs().equals(List.of(other.id(), first.id())), "All Songs follows title order");

            Path managed = library.resolveAsset(first.id());
            Files.delete(managed);
            expectIo(() -> library.resolveAsset(first.id()));
            var repair = library.importMp3(duplicate);
            check(repair.status() == MusicCatalog.ImportStatus.REPAIRED && repair.song().id().equals(first.id()),
                    "Repair must retain stable identity");
            check(Files.mismatch(external, library.resolveAsset(first.id())) == -1, "Repair restored original bytes");
        }

        try (var library = MusicCatalog.open(root, PROBE)) {
            var saved = library.snapshot();
            check(saved.songs().getFirst().metadata().title().equals("Éditions"), "UTF-8 metadata persisted");
            check(saved.playlists().equals(List.of(new MusicCatalog.Playlist(playlist.id(), "Weekend",
                    List.of(other.id(), first.id())))), "Playlist identity and order persisted");
            check(library.referenceCount(first.id()) == 1, "Deletion reference count");
            var removedPath = library.resolveAsset(first.id());
            library.deleteSong(first.id());
            check(Files.exists(removedPath), "Active playback may still need the file");
            check(library.snapshot().allSongs().songs().equals(List.of(other.id())), "All Songs removal");
            check(library.snapshot().playlists().getFirst().songs().equals(List.of(other.id())), "Reference removal");
            check(library.collectUnreferencedAssets() == 1 && !Files.exists(removedPath), "Idle cleanup reclaims only removed asset");
            library.deletePlaylist(playlist.id());
            check(Files.exists(library.resolveAsset(other.id())), "Deleting playlist retains its music");
        }
        check(Files.exists(external) && Files.mismatch(external, duplicate) == -1, "Original source files must survive");
    }

    private static void verifyRecovery(Path root) throws IOException {
        var source = fixture(root.resolveSibling("Recovery.mp3"), 3);
        Path current = root.resolve("catalog.properties");
        try (var library = MusicCatalog.open(root, PROBE)) {
            library.importMp3(source);
            library.collectUnreferencedAssets();
        }
        Files.writeString(current, "not a catalog");
        try (var library = MusicCatalog.open(root, PROBE)) {
            check(library.snapshot().recoveryRequired() && library.snapshot().songs().size() == 1,
                    "Corrupt primary must load recovery copy");
            expectIo(() -> library.createPlaylist("Blocked"));
            library.restoreBackup();
            check(!library.snapshot().recoveryRequired(), "Explicit restore unlocks changes");
            library.createPlaylist("Recovered");
            library.collectUnreferencedAssets();
        }
        try (var files = Files.list(root)) {
            check(files.anyMatch(path -> path.getFileName().toString().startsWith("catalog-damaged-")),
                    "Original malformed manifest retained");
        }
        Files.writeString(current, "version=3");
        try (var library = MusicCatalog.open(root, PROBE)) {
            check(library.snapshot().recoveryRequired(), "Future formats leave the backup readable");
            expectIo(library::restoreBackup);
            expectIo(() -> library.createPlaylist("Must not write"));
            check(Files.readString(current).equals("version=3"), "Future manifest must stay intact");
        }
    }

    private static void verifyFailedCommit(Path root) throws IOException {
        var source = fixture(root.resolveSibling("Interrupted.mp3"), 4);
        Path current = root.resolve("catalog.properties");
        Path moved = root.resolve("catalog.test-backup");
        try (var library = MusicCatalog.open(root, PROBE)) {
            var existing = library.createPlaylist("Previously committed");
            Files.move(current, moved);
            Files.createDirectory(current);
            try {
                expectIo(() -> library.importMp3(source));
                check(library.snapshot().songs().isEmpty(), "Failed commit must leave in-memory snapshot unchanged");
                check(library.snapshot().playlists().equals(List.of(existing)), "Existing state must survive failed commit");
            } finally {
                Files.delete(current);
                Files.move(moved, current);
            }
            check(library.collectUnreferencedAssets() == 1, "Incomplete imports leave reclaimable managed copies");
            check(library.importMp3(source).status() == MusicCatalog.ImportStatus.IMPORTED, "Retry after failed commit");
        }
        try (var library = MusicCatalog.open(root, PROBE)) {
            check(library.snapshot().songs().size() == 1, "Successful retry persists");
        }
    }

    private static void verifyTrims(Path root) throws IOException {
        Path source = fixture(root.resolveSibling("Trim one.mp3"), 6);
        Path other = fixture(root.resolveSibling("Trim two.mp3"), 7);
        Path manifest = root.resolve("catalog.properties");
        var range = new MusicCatalog.Range(1_000, 4_500);
        java.util.UUID list;
        MusicCatalog.Song first;
        MusicCatalog.Song second;
        try (var library = MusicCatalog.open(root, PROBE)) {
            first = library.importMp3(source).song();
            second = library.importMp3(other).song();
            list = library.createPlaylist("Excerpts").id();
            library.editPlaylist(list, "Excerpts", List.of(first.id(), second.id()));
            check(Files.readString(manifest).contains("version=1"), "An untrimmed library keeps the original format");
            library.trimEntry(list, first.id(), new MusicCatalog.Range(0, 12_000));
            check(library.snapshot().playlists().getFirst().ranges().isEmpty(), "The whole song is not stored as a trim");
            library.trimEntry(list, second.id(), range);
            var full = library.createPlaylist("Full").id();
            library.editPlaylist(full, "Full", List.of(second.id()));
            check(library.snapshot().playlists().get(1).ranges().isEmpty(), "Each playlist has its own trim");
            check(library.snapshot().allSongs().ranges().isEmpty(), "All Songs stays untrimmed");
            library.trimEntry(full, second.id(), new MusicCatalog.Range(0, 1_000));
            expectArgument(() -> library.trimEntry(list, first.id(), new MusicCatalog.Range(0, 12_001)));
            expectArgument(() -> library.trimEntry(MusicCatalog.ALL_SONGS, first.id(), range));
            expectArgument(() -> library.trimEntry(list, java.util.UUID.randomUUID(), range));
            expectArgument(() -> new MusicCatalog.Range(0, 999));
            expectArgument(() -> new MusicCatalog.Range(-1, 5_000));
            expectArgument(() -> new MusicCatalog.Range(5_000, 1_000));
            expectArgument(() -> new MusicCatalog.Range(Long.MAX_VALUE, Long.MIN_VALUE));
            library.editPlaylist(list, "Reordered", List.of(second.id(), first.id()));
            check(Files.mismatch(other, library.resolveAsset(second.id())) == -1, "Trimming leaves the MP3 bytes alone");
        }
        try (var library = MusicCatalog.open(root, PROBE)) {
            var saved = library.snapshot().playlists().getFirst();
            check(Files.readString(manifest).contains("version=2"), "A trimmed library uses the new format");
            check(saved.songs().equals(List.of(second.id(), first.id())) && saved.ranges().equals(java.util.Map.of(second.id(), range)),
                    "Trims follow their entry through rename, reorder and restart");
        }
        String valid = Files.readString(manifest);
        check(valid.contains("0\\:1000\\:4500"), "Manifest fixture");
        for (String bad : List.of("0\\:1000\\:12001", "0\\:1000\\:1500", "2\\:1000\\:4500", "-1\\:1000\\:4500", "0\\:1000",
                "0\\:1000\\:4500\\:9", "0\\:x\\:4500", "0\\:1000\\:4500,0\\:1000\\:4500")) {
            Files.writeString(manifest, valid.replace("0\\:1000\\:4500", bad));
            try (var library = MusicCatalog.open(root, PROBE)) {
                check(library.snapshot().recoveryRequired(), "Reject damaged trim " + bad);
            }
        }
        Files.writeString(manifest, valid);
        try (var library = MusicCatalog.open(root, PROBE)) {
            library.editPlaylist(list, "Reordered", List.of(first.id()));
            library.editPlaylist(list, "Reordered", List.of(first.id(), second.id()));
            check(library.snapshot().playlists().getFirst().ranges().isEmpty(), "Removing an entry drops its trim");
            library.trimEntry(list, second.id(), range);
            library.trimEntry(list, second.id(), null);
            check(library.snapshot().playlists().getFirst().ranges().isEmpty(), "Reset restores the full song");
            library.trimEntry(list, second.id(), range);
            library.deleteSong(second.id());
            check(library.snapshot().playlists().stream().allMatch(entry -> entry.ranges().isEmpty()), "Deleting a song drops its trims");
            check(Files.readString(manifest).contains("version=1"), "A library without trims returns to the original format");
        }
    }

    private static Path fixture(Path path, int marker) throws IOException {
        return Files.write(path, new byte[]{85, (byte) marker});
    }

    private static void verifyLostManifests(Path root) throws IOException {
        Path source = fixture(root.resolveSibling("Missing catalog.mp3"), 5);
        Path asset;
        try (var library = MusicCatalog.open(root, PROBE)) {
            asset = library.resolveAsset(library.importMp3(source).song().id());
        }
        Files.delete(root.resolve("catalog.properties"));
        Files.delete(root.resolve("catalog.previous.properties"));
        expectIo(() -> MusicCatalog.open(root, PROBE));
        check(Files.mismatch(source, asset) == -1, "Missing manifests must not orphan and erase managed tracks");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void expectIo(IoAction action) throws IOException {
        try {
            action.run();
            throw new AssertionError("Expected I/O rejection");
        } catch (IOException expected) {
            // The preceding operation must fail closed.
        }
    }

    private static void expectArgument(IoAction action) throws IOException {
        try {
            action.run();
            throw new AssertionError("Expected invalid input rejection");
        } catch (IllegalArgumentException expected) {
            // The preceding operation must reject an invalid mutation.
        }
    }

    @FunctionalInterface
    private interface IoAction {
        void run() throws IOException;
    }
}
