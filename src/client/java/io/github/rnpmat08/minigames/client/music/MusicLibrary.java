package io.github.rnpmat08.minigames.client.music;

import io.github.rnpmat08.minigames.client.music.catalog.MusicCatalog;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Serializes local catalog and preference I/O without holding the client thread. */
final class MusicLibrary {
    record Initial(MusicPreferences preferences, MusicCatalog.Snapshot catalog, String problem) {}

    @FunctionalInterface
    interface Job<T> {
        T run() throws IOException;
    }

    private final Path root;
    private final Path preferencesFile;
    private final MediaProbe probe;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Minigames music library");
        thread.setDaemon(true);
        return thread;
    });
    private MusicCatalog catalog;
    private boolean writablePreferences = true;

    MusicLibrary(Path instance, MediaProbe probe) {
        root = instance.resolve("minigames-music");
        preferencesFile = instance.resolve("minigames-music.properties");
        this.probe = probe;
    }

    Initial open() {
        MusicPreferences preferences = MusicPreferences.DEFAULT;
        String problem = null;
        try {
            preferences = MusicPreferences.read(preferencesFile);
        } catch (IOException unavailable) {
            writablePreferences = false;
            problem = "Music preferences could not be read";
        }
        try {
            catalog = MusicCatalog.open(root, probe);
            return new Initial(preferences, catalog.snapshot(), problem);
        } catch (IOException unavailable) {
            return new Initial(preferences, null, "Music library could not be opened");
        }
    }

    MusicCatalog catalog() throws IOException {
        if (catalog == null) throw new IOException("Music library is unavailable");
        return catalog;
    }

    void save(MusicPreferences preferences) throws IOException {
        catalog();
        if (!writablePreferences) throw new IOException("Unreadable music preferences were preserved");
        preferences.save(preferencesFile);
    }

    <T> CompletableFuture<T> submit(Job<T> job) {
        var result = new CompletableFuture<T>();
        worker.execute(() -> {
            try {
                result.complete(job.run());
            } catch (IOException | RuntimeException failure) {
                result.completeExceptionally(failure);
            }
        });
        return result;
    }

    void close() {
        submit(() -> {
            if (catalog != null) catalog.close();
            return null;
        });
        worker.shutdown();
        try {
            worker.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
