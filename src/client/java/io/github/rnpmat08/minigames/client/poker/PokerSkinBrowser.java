package io.github.rnpmat08.minigames.client.poker;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class PokerSkinBrowser {
    private static final int ENTRY_LIMIT = 2048;
    public record Entry(Path path, boolean folder) {
        public String label() {
            return path.getFileName() == null ? path.toString() : path.getFileName().toString();
        }
    }

    private PokerSkinBrowser() { }

    public static boolean isPng(Path path) {
        return path.getFileName() != null && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png");
    }

    public static List<Entry> entries(Path directory) throws IOException {
        if (directory == null) {
            var roots = new ArrayList<Entry>();
            for (Path root : FileSystems.getDefault().getRootDirectories()) roots.add(new Entry(root, true));
            return List.copyOf(roots);
        }
        try (var paths = Files.list(directory)) {
            return paths.limit(ENTRY_LIMIT).map(path -> new Entry(path, Files.isDirectory(path)))
                    .filter(entry -> entry.folder || isPng(entry.path) && Files.isRegularFile(entry.path))
                    .sorted(Comparator.comparing(Entry::folder).reversed()
                            .thenComparing(Entry::label, String.CASE_INSENSITIVE_ORDER)).toList();
        }
    }
}
