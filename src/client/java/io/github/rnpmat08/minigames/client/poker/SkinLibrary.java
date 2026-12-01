package io.github.rnpmat08.minigames.client.poker;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.rnpmat08.minigames.Minigames;
import io.github.rnpmat08.minigames.game.poker.PokerIdentity;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;

/** Shared client catalog and texture cache. Uses the original directory and content IDs in place. */
public final class SkinLibrary {
    public static List<String> setupNames(String[] names, String[] skins, int bots, PokerSkinDetails details) {
        var labels = new java.util.ArrayList<String>(bots);
        for (int seat = 0; seat < bots; seat++) {
            var skin = find(skins[seat]);
            labels.add(skin != null ? details.botLabel(skin) : skins[seat].isEmpty() ? "Steve" : "");
        }
        return PokerIdentity.setupNames(List.of(names).subList(0, bots), labels);
    }
    public record Appearance(Identifier texture, boolean slim) { }
    public static final Appearance STEVE = new Appearance(
            Identifier.withDefaultNamespace("textures/entity/player/wide/steve.png"), false);

    private static final Set<String> registered = new HashSet<>();
    private static PokerSkinFiles.Catalog catalog = new PokerSkinFiles.Catalog(List.of(), 0, false, false);
    private static CompletableFuture<PokerSkinFiles.Catalog> pending;
    private static CompletableFuture<PokerSkinFiles.Imported> importing;
    private static int refreshTicks;

    private SkinLibrary() { }

    public static void refresh(Minecraft minecraft) {
        if (pending == null) {
            var directory = minecraft.gameDirectory.toPath();
            pending = CompletableFuture.supplyAsync(() -> PokerSkinFiles.scan(directory));
        }
    }

    public static void tick(Minecraft minecraft) {
        if (pending != null && pending.isDone()) {
            var result = pending.join();
            pending = null;
            installCatalog(minecraft, result);
        }
        if (minecraft.level != null && ++refreshTicks >= 200) {
            refreshTicks = 0;
            refresh(minecraft);
        }
    }

    public static CompletableFuture<PokerSkinFiles.Skin> importLink(Minecraft minecraft, String link) {
        if (importing != null) return CompletableFuture.failedFuture(new IOException("A skin import is already running."));
        var directory = minecraft.gameDirectory.toPath();
        return finishImport(minecraft, CompletableFuture.supplyAsync(() -> {
            try {
                return PokerSkinFiles.importPng(directory, PokerSkinLinks.download(link));
            } catch (IOException error) {
                throw new CompletionException(error);
            }
        }));
    }

    public static CompletableFuture<PokerSkinFiles.Skin> importLocal(Minecraft minecraft, Path file) {
        if (importing != null) return CompletableFuture.failedFuture(new IOException("A skin import is already running."));
        Path directory = minecraft.gameDirectory.toPath();
        return finishImport(minecraft, CompletableFuture.supplyAsync(() -> {
            try {
                return PokerSkinFiles.importFile(directory, file);
            } catch (IOException error) {
                throw new CompletionException(error);
            }
        }));
    }

    private static CompletableFuture<PokerSkinFiles.Skin> finishImport(Minecraft minecraft,
            CompletableFuture<PokerSkinFiles.Imported> download) {
        importing = download;
        return download.whenCompleteAsync((result, error) -> {
            if (importing != download) return;
            importing = null;
            if (error != null) return;
            if (pending != null) pending.cancel(false);
            pending = null;
            installCatalog(minecraft, result.catalog());
        }, minecraft::execute).thenApply(PokerSkinFiles.Imported::skin);
    }

    private static void installCatalog(Minecraft minecraft, PokerSkinFiles.Catalog result) {
        var keys = new HashSet<String>();
        for (var entry : result.skins()) keys.add(entry.key());
        registered.removeIf(key -> {
            if (keys.contains(key)) return false;
            minecraft.getTextureManager().release(texture(key));
            return true;
        });
        catalog = result;
    }

    public static CompletableFuture<PokerSkinFiles.Catalog> deleteLocal(Minecraft minecraft, String key) {
        Path directory = minecraft.gameDirectory.toPath();
        return CompletableFuture.supplyAsync(() -> {
            try {
                return PokerSkinFiles.deleteSkin(directory, key);
            } catch (IOException error) {
                throw new CompletionException(error);
            }
        }).whenCompleteAsync((catalog, error) -> {
            if (pending != null) pending.cancel(false);
            pending = null;
            if (error == null) installCatalog(minecraft, catalog);
            else refresh(minecraft);
        }, minecraft::execute);
    }

    public static void release(Minecraft minecraft) {
        if (importing != null) importing.cancel(false);
        importing = null;
        if (pending != null) pending.cancel(false);
        pending = null;
        for (String key : registered) minecraft.getTextureManager().release(texture(key));
        registered.clear();
        catalog = new PokerSkinFiles.Catalog(List.of(), 0, false, false);
    }

    public static boolean loading() { return pending != null; }
    public static boolean importing() { return importing != null; }
    public static PokerSkinFiles.Catalog catalog() { return catalog; }

    public static PokerSkinFiles.Skin find(String key) {
        for (var entry : catalog.skins()) if (entry.key().equals(key)) return entry;
        return null;
    }

    public static Appearance bot(Minecraft minecraft, PokerIdentity identity) {
        return appearance(minecraft, identity.skin(), identity.slim());
    }

    public static Appearance appearance(Minecraft minecraft, String key, boolean slim) {
        if (key.isEmpty()) return STEVE;
        var skin = find(key);
        if (skin == null) return STEVE;
        Identifier texture = texture(skin.key());
        if (!registered.contains(skin.key())) {
            NativeImage image = new NativeImage(64, 64, false);
            for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) image.setPixel(x, y, skin.pixels().getRGB(x, y));
            minecraft.getTextureManager().register(texture, new DynamicTexture(() -> texture.toString(), image));
            registered.add(skin.key());
        }
        return new Appearance(texture, slim && !skin.legacy());
    }

    private static Identifier texture(String key) { return Minigames.id("local_skin/" + key); }

    public static Appearance player(Minecraft minecraft, UUID owner) {
        var connection = minecraft.getConnection();
        if (connection == null) return STEVE;
        var info = connection.getPlayerInfo(owner);
        if (info == null) return STEVE;
        var skin = info.getSkin();
        return new Appearance(skin.body().texturePath(), skin.model() == PlayerModelType.SLIM);
    }

    public static void face(GuiGraphicsExtractor graphics, Appearance skin, int x, int y, int size) {
        PlayerFaceExtractor.extractRenderState(graphics, skin.texture(), x, y, size, true, false, 0xffffffff);
    }
}
