package io.github.rnpmat08.minigames.client.poker;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** Reads bounded PNGs from a local catalog. No name or path received over the wire is opened. */
public final class PokerSkinFiles {
    static final int MAX_BYTES = 128 * 1024;
    private static final int MAX_ENTRIES = 256;
    private static final int MAX_SKINS = 48;
    private static final byte[] PNG_SIGNATURE = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};
    public static final String FOLDER = "poker-skins";

    public record Skin(String key, String label, boolean legacy, BufferedImage pixels) { }
    public record Catalog(List<Skin> skins, int rejected, boolean limited, boolean unavailable) { }
    public record Imported(Skin skin, Catalog catalog) { }

    private PokerSkinFiles() { }

    public static Catalog scan(Path gameDirectory) {
        var skins = new ArrayList<Skin>();
        var keys = new HashSet<String>();
        int rejected = 0;
        boolean limited = false;
        try {
            Path root = catalogRoot(gameDirectory);
            try (var files = Files.list(root)) {
                var entries = files.limit(MAX_ENTRIES + 1)
                        .sorted(Comparator.comparing(path -> path.getFileName().toString(), String.CASE_INSENSITIVE_ORDER))
                        .toList();
                limited = entries.size() > MAX_ENTRIES;
                for (Path file : entries) {
                    if (!file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png")) continue;
                    if (skins.size() == MAX_SKINS) {
                        limited = true;
                        break;
                    }
                    try {
                        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !file.toRealPath().equals(file)) {
                            throw new IOException("Skin is not a local regular file");
                        }
                        Skin skin = read(file);
                        if (keys.add(skin.key)) skins.add(skin);
                    } catch (IOException | RuntimeException invalid) {
                        rejected++;
                    }
                }
            }
        } catch (IOException | RuntimeException inaccessible) {
            return new Catalog(List.of(), 0, false, true);
        }
        return new Catalog(List.copyOf(skins), rejected, limited, false);
    }

    private static Path catalogRoot(Path gameDirectory) throws IOException {
        Path directory = gameDirectory.toRealPath().resolve(FOLDER);
        try {
            Files.createDirectory(directory);
        } catch (FileAlreadyExistsException exists) {
            // A local directory is expected after the first catalog access.
        }
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS) || !directory.toRealPath().equals(directory)) {
            throw new IOException("Skin folder is unavailable.");
        }
        return directory;
    }

    private static Skin read(Path file) throws IOException {
        byte[] bytes;
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            bytes = input.readNBytes(MAX_BYTES + 1);
        }
        String label = file.getFileName().toString();
        return decode(bytes, label.substring(0, label.length() - 4));
    }

    static Skin decode(byte[] bytes, String label) throws IOException {
        if (bytes.length > MAX_BYTES || !completePng(bytes)) {
            throw new IOException("Expected a valid PNG of at most 128 KiB.");
        }
        var reader = ImageIO.getImageReadersByFormatName("png").next();
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            reader.setInput(input, true, true);
            int height = reader.getHeight(0);
            if (reader.getWidth(0) != 64 || height != 32 && height != 64) throw new IOException("Use a 64×64 or 64×32 skin PNG.");
            var pixels = convert(reader.read(0), height == 32);
            return new Skin(digest(bytes), label, height == 32, pixels);
        } finally {
            reader.dispose();
        }
    }

    static Imported importPng(Path gameDirectory, PokerSkinLinks.Download download) throws IOException {
        return store(gameDirectory, download.skin(), download.bytes(), "Web ");
    }

    static Imported importFile(Path gameDirectory, Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Choose a local skin PNG file.");
        byte[] bytes;
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            bytes = input.readNBytes(MAX_BYTES + 1);
        }
        String label = file.getFileName().toString().replaceFirst("(?i)\\.png$", "")
                .replaceAll("[^\\p{L}\\p{N} _-]", " ").strip();
        if (label.isEmpty()) label = "Local skin";
        label = label.substring(0, Math.min(48, label.length())).stripTrailing();
        return store(gameDirectory, decode(bytes, label), bytes, "Local ");
    }

    static Catalog deleteSkin(Path gameDirectory, String key) throws IOException {
        Path root = catalogRoot(gameDirectory);
        try (var paths = Files.list(root)) {
            for (Path path : paths.limit(MAX_ENTRIES + 1).toList()) {
                if (!PokerSkinBrowser.isPng(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                        || !path.toRealPath().equals(path)) continue;
                Skin skin;
                try {
                    skin = read(path);
                } catch (IOException | RuntimeException invalid) {
                    continue;
                }
                if (skin.key().equals(key)) Files.deleteIfExists(path);
            }
        }
        return scan(gameDirectory);
    }

    private static Imported store(Path gameDirectory, Skin selected, byte[] bytes, String prefix) throws IOException {
        var existing = scan(gameDirectory);
        for (Skin skin : existing.skins()) {
            if (skin.key().equals(selected.key())) return new Imported(skin, existing);
        }
        if (existing.unavailable()) throw new IOException("Skin folder is unavailable.");
        if (existing.limited() || existing.skins().size() >= MAX_SKINS) {
            throw new IOException("Skin library is full. Remove a PNG from poker-skins and try again.");
        }
        Path root = catalogRoot(gameDirectory);
        String name = prefix + selected.label() + " " + selected.key().substring(0, 12);
        Path target = root.resolve(name + ".png");
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("A file with this imported skin name already exists.");
        }
        // Catalog scans only see the completed PNG. The generated name contains no URL or path.
        Path draft = Files.createTempFile(root, "skin-import-", ".tmp");
        try {
            Files.write(draft, bytes, LinkOption.NOFOLLOW_LINKS);
            Files.move(draft, target);
        } finally {
            Files.deleteIfExists(draft);
        }
        var updated = scan(gameDirectory);
        for (Skin skin : updated.skins()) {
            if (skin.key().equals(selected.key())) return new Imported(skin, updated);
        }
        throw new IOException("The imported skin could not be added to the library.");
    }

    private static boolean completePng(byte[] bytes) {
        if (!hasPngHeader(bytes)) return false;
        var input = ByteBuffer.wrap(bytes);
        input.position(PNG_SIGNATURE.length);
        var crc = new CRC32();
        while (input.remaining() >= 12) {
            int length = input.getInt();
            if (length < 0 || length > input.remaining() - 8) return false;
            int offset = input.position();
            int type = input.getInt();
            crc.reset();
            crc.update(bytes, offset, length + 4);
            input.position(input.position() + length);
            if ((int) crc.getValue() != input.getInt()) return false;
            if (type == 0x49454e44) return length == 0 && !input.hasRemaining(); // IEND
        }
        return false;
    }

    static boolean hasPngHeader(byte[] bytes) {
        return bytes.length >= PNG_SIGNATURE.length
                && java.util.Arrays.equals(bytes, 0, PNG_SIGNATURE.length, PNG_SIGNATURE, 0, PNG_SIGNATURE.length);
    }

    private static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static BufferedImage convert(BufferedImage source, boolean legacy) {
        var skin = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        skin.setRGB(0, 0, 64, source.getHeight(), source.getRGB(0, 0, 64, source.getHeight(), null, 0, 64), 0, 64);
        if (legacy) {
            mirrorLimb(skin, 0, 16, 16, 48);
            mirrorLimb(skin, 40, 16, 32, 48);
            boolean opaqueHat = true;
            for (int y = 0; y < 16; y++) for (int x = 32; x < 64; x++) {
                if ((skin.getRGB(x, y) >>> 24) < 128) opaqueHat = false;
            }
            if (opaqueHat) skin.setRGB(32, 0, 32, 16, new int[32 * 16], 0, 32);
        }
        opaque(skin, 0, 0, 32, 16);
        opaque(skin, 0, 16, 64, 32);
        opaque(skin, 16, 48, 48, 64);
        return skin;
    }

    private static void mirrorLimb(BufferedImage skin, int x, int y, int left, int top) {
        for (int face = 0; face < 2; face++) mirror(skin, x + 4 + face * 4, y, left + 4 + face * 4, top, 4);
        int[] sides = {2, 1, 0, 3};
        for (int side = 0; side < sides.length; side++) {
            mirror(skin, x + sides[side] * 4, y + 4, left + side * 4, top + 4, 12);
        }
    }

    private static void mirror(BufferedImage skin, int x, int y, int left, int top, int height) {
        for (int row = 0; row < height; row++) for (int col = 0; col < 4; col++) {
            skin.setRGB(left + col, top + row, skin.getRGB(x + 3 - col, y + row));
        }
    }

    private static void opaque(BufferedImage skin, int x0, int y0, int x1, int y1) {
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
            skin.setRGB(x, y, skin.getRGB(x, y) | 0xff000000);
        }
    }
}
