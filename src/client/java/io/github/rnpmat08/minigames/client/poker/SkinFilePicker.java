package io.github.rnpmat08.minigames.client.poker;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

/** Client-only native file selection. Actual file validation stays in SkinLibrary. */
public final class SkinFilePicker {
    private static CompletableFuture<Path> pending;
    private static Supplier<Path> selection = SkinFilePicker::openNative;

    private SkinFilePicker() { }

    public static synchronized CompletableFuture<Path> pickPng() {
        if (pending != null && !pending.isDone()) return CompletableFuture.completedFuture(null);
        pending = CompletableFuture.supplyAsync(selection);
        return pending;
    }

    private static Path openNative() {
        try (var stack = MemoryStack.stackPush()) {
            var filters = stack.pointers(stack.UTF8("*.png"));
            String filename = TinyFileDialogs.tinyfd_openFileDialog(
                    "Import Minecraft skin", "", filters, "PNG images", false);
            return filename == null ? null : Path.of(filename);
        }
    }
}
