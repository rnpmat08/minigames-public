package io.github.rnpmat08.minigames.client.music;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

/**
 * Native MP3 selection for the Music Manager, separate from the skin picker. The dialog runs off the client
 * thread; a {@code null} result means the user cancelled. The catalog copies and validates the file, so the
 * selected source is only read.
 */
public final class MusicFilePicker {
    private static CompletableFuture<Path> pending;
    private static Supplier<Path> selection = MusicFilePicker::openNative;

    private MusicFilePicker() { }

    /** Opens one dialog at a time. A second request while one is open completes immediately with null. */
    public static synchronized CompletableFuture<Path> pickMp3() {
        if (pending != null && !pending.isDone()) return CompletableFuture.completedFuture(null);
        pending = CompletableFuture.supplyAsync(selection);
        return pending;
    }

    private static Path openNative() {
        try (var stack = MemoryStack.stackPush()) {
            var filters = stack.pointers(stack.UTF8("*.mp3"));
            String filename = TinyFileDialogs.tinyfd_openFileDialog(
                    "Import MP3 into the Music Manager", "", filters, "MP3 audio", false);
            return filename == null ? null : Path.of(filename);
        }
    }
}
