package io.github.rnpmat08.minigames.client.poker;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Properties;

/** Local, content-keyed names and search tags. */
public final class PokerSkinDetails {
    public static final int NAME_LENGTH = 48, TAG_LENGTH = 120;
    private static final int MAX_BYTES = 512 * 1024;
    private final Path file;
    private Properties values;

    public PokerSkinDetails(Path instance) {
        file = instance.resolve("minigames-poker-skin-details.properties");
        values = new Properties();
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return;
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length <= MAX_BYTES) values.load(new StringReader(new String(bytes, StandardCharsets.UTF_8)));
        } catch (IOException | IllegalArgumentException ignored) {
            values.clear();
        }
    }

    public String name(String key) { return bounded(values.getProperty(key + ".name", ""), NAME_LENGTH); }
    public String tags(String key) { return bounded(values.getProperty(key + ".tags", ""), TAG_LENGTH); }

    public String label(PokerSkinFiles.Skin skin) {
        String name = name(skin.key());
        return name.isEmpty() ? skin.label() : name;
    }

    public String botLabel(PokerSkinFiles.Skin skin) {
        String name = name(skin.key());
        if (!name.isEmpty()) return name;
        String label = skin.label();
        String suffix = " " + skin.key().substring(0, 12);
        if (label.endsWith(suffix)) {
            if (label.startsWith("Local ")) return label.substring(6, label.length() - suffix.length());
            if (label.startsWith("Web ")) return label.substring(4, label.length() - suffix.length());
        }
        return label;
    }

    public boolean matches(PokerSkinFiles.Skin skin, String search) {
        String text = (skin.label() + " " + name(skin.key()) + " " + tags(skin.key())).toLowerCase(Locale.ROOT);
        for (String word : search.strip().toLowerCase(Locale.ROOT).split("[,\\s]+")) {
            if (!text.contains(word)) return false;
        }
        return true;
    }

    public void save(String key, String name, String tags) throws IOException {
        var updated = new Properties();
        updated.putAll(values);
        set(updated, key + ".name", bounded(name, NAME_LENGTH));
        set(updated, key + ".tags", bounded(tags, TAG_LENGTH));
        var text = new StringWriter();
        updated.store(text, null);
        byte[] bytes = text.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES) throw new IOException("Skin details file is full.");
        Path draft = Files.createTempFile(file.getParent(), "poker-details-", ".tmp");
        try {
            Files.write(draft, bytes, LinkOption.NOFOLLOW_LINKS);
            Files.move(draft, file, StandardCopyOption.REPLACE_EXISTING);
            values = updated;
        } finally {
            Files.deleteIfExists(draft);
        }
    }

    private static void set(Properties values, String key, String value) {
        if (value.isEmpty()) values.remove(key);
        else values.setProperty(key, value);
    }

    private static String bounded(String value, int limit) {
        String clean = value.strip();
        return clean.substring(0, Math.min(clean.length(), limit));
    }
}
