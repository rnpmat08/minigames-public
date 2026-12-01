package io.github.rnpmat08.minigames.client.poker;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.imageio.ImageIO;

public final class PokerSkinLinkChecks {
    private PokerSkinLinkChecks() { }

    public static void verify() throws IOException {
        for (String invalid : List.of("http://example.com/skin.png", "https://user@example.com/skin.png",
                "file:///skin.png", "https://example.com:8443/skin.png", "https://localhost/skin.png")) {
            if (PokerSkinLinks.validLink(invalid)) throw new AssertionError("Accepted invalid skin link " + invalid);
        }
        for (String privateAddress : List.of("127.0.0.1", "10.2.3.4", "169.254.169.254", "100.64.0.1", "198.18.0.2", "::1", "fd00::1")) {
            if (PokerSkinLinks.publicAddress(InetAddress.getByName(privateAddress))) throw new AssertionError("Allowed " + privateAddress);
        }
        byte[] skin = png(64, 64);
        byte[] preview = png(128, 128);
        URI page = URI.create("https://gallery.example/skin/a");
        URI download = URI.create("https://gallery.example/download/a?x=1&y=2");
        URI image = URI.create("https://cdn.example/raw/a.png");
        byte[] html = """
                <meta content="https://cdn.example/raw/a.png" property="og:image">
                <meta name="twitter:image" content="file:///invalid.png">
                <a download href="/download/a?x=1&amp;y=2">Download</a>
                """.getBytes(StandardCharsets.UTF_8);
        var requests = new ArrayList<URI>();
        var imported = PokerSkinLinks.download(page.toString(), (url, pageAllowed) -> {
            requests.add(url);
            if (page.equals(url) && pageAllowed) return new PokerSkinLinks.Response(page, "text/html", html);
            if (download.equals(url) && !pageAllowed) return new PokerSkinLinks.Response(url, "image/png", preview);
            if (image.equals(url) && !pageAllowed) return new PokerSkinLinks.Response(url, "image/png", skin);
            throw new AssertionError("Unexpected download " + url);
        });
        if (!requests.equals(List.of(page, download, image))) throw new AssertionError("Links need priority and PNG validation");

        URI namemcImage = URI.create("https://s.namemc.com/i/63455d7069b397c2.png");
        var nameMc = PokerSkinLinks.download("https://fr.namemc.com/skin/63455D7069B397C2#x", (url, pageAllowed) -> {
            if (pageAllowed || !namemcImage.equals(url)) throw new AssertionError("Wrong NameMC skin URL");
            return new PokerSkinLinks.Response(url, "image/png", skin);
        });
        var direct = PokerSkinLinks.download(image.toString(),
                (url, pageAllowed) -> new PokerSkinLinks.Response(url, "application/octet-stream", skin));
        if (!imported.skin().key().equals(direct.skin().key()) || !nameMc.skin().key().equals(direct.skin().key())) {
            throw new AssertionError("Equivalent links should identify the same skin");
        }
        try {
            PokerSkinLinks.download(image.toString(), (url, pageAllowed) -> new PokerSkinLinks.Response(url, "image/png", preview));
            throw new AssertionError("Accepted an oversized preview image");
        } catch (IOException expected) {
            // A rendered thumbnail must not be stored as a skin.
        }

        var game = Files.createTempDirectory("minigames-skin-link-check");
        try {
            var first = PokerSkinFiles.importPng(game, imported);
            var second = PokerSkinFiles.importPng(game, nameMc);
            if (!first.skin().key().equals(second.skin().key()) || second.catalog().skins().size() != 1
                    || !PokerSkinFiles.scan(game).skins().getFirst().key().equals(direct.skin().key())) {
                throw new AssertionError("Imported skin should survive reload and deduplicate by content");
            }
            var local = game.resolve("My long local filename.png");
            Files.write(local, png(64, 32));
            var picked = PokerSkinFiles.importFile(game, local);
            if (!picked.skin().legacy() || picked.catalog().skins().size() != 2) {
                throw new AssertionError("A PNG selected outside the library should be validated and imported");
            }
            var details = new PokerSkinDetails(game);
            details.save(picked.skin().key(), "Purple Ranger", "forest, night");
            var reopened = new PokerSkinDetails(game);
            if (!reopened.label(picked.skin()).equals("Purple Ranger")
                    || !reopened.matches(picked.skin(), "PURPLE night")
                    || !reopened.matches(picked.skin(), "local forest")
                    || reopened.matches(picked.skin(), "forest absent")) {
                throw new AssertionError("Saved names and tags should be searchable after reopening");
            }
            Files.copy(local, game.resolve(PokerSkinFiles.FOLDER).resolve("duplicate.png"));
            var afterDelete = PokerSkinFiles.deleteSkin(game, picked.skin().key());
            if (!Files.isRegularFile(local) || afterDelete.skins().size() != 1
                    || !afterDelete.skins().getFirst().key().equals(first.skin().key())
                    || Files.exists(game.resolve(PokerSkinFiles.FOLDER).resolve("duplicate.png"))) {
                throw new AssertionError("Deleting a skin should only remove matching copies from the library");
            }
        } finally {
            try (var paths = Files.walk(game)) {
                for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static byte[] png(int width, int height) throws IOException {
        var output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB), "png", output);
        return output.toByteArray();
    }
}
