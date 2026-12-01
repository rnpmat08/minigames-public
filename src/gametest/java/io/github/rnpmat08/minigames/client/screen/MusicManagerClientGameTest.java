package io.github.rnpmat08.minigames.client.screen;

import io.github.rnpmat08.minigames.block.ModBlocks;
import io.github.rnpmat08.minigames.client.music.ClientMusic;
import io.github.rnpmat08.minigames.client.music.LocalAudioTransport.State;
import io.github.rnpmat08.minigames.client.music.MusicFilePicker;
import io.github.rnpmat08.minigames.client.music.MusicPlayer;
import io.github.rnpmat08.minigames.client.music.TrackTime;
import io.github.rnpmat08.minigames.client.music.catalog.MusicCatalog;
import io.github.rnpmat08.minigames.menu.MusicManagerMenu;
import it.unimi.dsi.fastutil.objects.Object2FloatMap;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.Musics;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/**
 * Drives the real Music Manager screen in a muted client with generated MP3s. The native dialog is replaced by
 * a fixture. Everything the test adds to this instance's music library is removed again.
 */
public final class MusicManagerClientGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        context.runOnClient(client -> {
            client.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
            client.getSoundManager().refreshCategoryVolume(SoundSource.MASTER);
        });
        Path root;
        try {
            root = Files.createTempDirectory("minigames-music-manager-");
        } catch (IOException error) {
            throw new AssertionError("Could not create a disposable fixture directory", error);
        }
        MusicPlayer music = context.computeOnClient(ClientMusic::player);
        context.waitFor(client -> !music.view().loading());
        Set<UUID> songsBefore = ids(music.view().catalog().songs().stream().map(MusicCatalog.Song::id).toList());
        Set<UUID> listsBefore = ids(music.view().catalog().playlists().stream().map(MusicCatalog.Playlist::id).toList());
        try (var world = context.worldBuilder().create()) {
            Path alpha = track(root.resolve("Alpha Song.mp3"), 300);
            Path beta = track(root.resolve("Beta Song.mp3"), 200);
            byte[] alphaBytes = Files.readAllBytes(alpha);
            BlockPos pos = world.getServer().computeOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                var anchor = player.blockPosition().north(2);
                player.level().setBlockAndUpdate(anchor, ModBlocks.MUSIC_MANAGER.defaultBlockState());
                return anchor;
            });
            open(context, world, pos);
            check(context.computeOnClient(client -> ClientMusic.player(client).view().context()) == MusicPlayer.Context.MANAGER,
                    "The manager menu is the exclusive preview context");

            // Native picker: cancel, then import two files, then a duplicate.
            pick(null, () -> click(context, "Import MP3"));
            waitFor(context, screen -> !screen.importPending() && screen.message().getString().equals("Import cancelled."));
            pick(alpha, () -> click(context, "Import MP3"));
            waitFor(context, screen -> !screen.importPending() && screen.selectedSong() != null);
            UUID alphaId = screen(context).selectedSong();
            check(Arrays.equals(Files.readAllBytes(alpha), alphaBytes), "Import must leave the selected file untouched");
            pick(beta, () -> click(context, "Import MP3"));
            waitFor(context, screen -> !screen.importPending() && !alphaId.equals(screen.selectedSong()));
            UUID betaId = screen(context).selectedSong();
            pick(alpha, () -> click(context, "Import MP3"));
            waitFor(context, screen -> !screen.importPending() && screen.message().getString().contains("already in your library"));
            check(alphaId.equals(screen(context).selectedSong()), "A duplicate import selects the existing song");

            // A dialog that completes after the manager closed must not import anything.
            var gate = new CountDownLatch(1);
            Path gamma = track(root.resolve("Gamma Song.mp3"), 150);
            pickWith(() -> {
                await(gate);
                return gamma;
            }, () -> click(context, "Import MP3"));
            int songsDuringPick = context.computeOnClient(client -> music.view().catalog().songs().size());
            context.runOnClient(client -> client.screen.onClose());
            context.waitFor(client -> client.screen == null);
            gate.countDown();
            context.waitTicks(20);
            check(context.computeOnClient(client -> music.view().catalog().songs().size()) == songsDuringPick,
                    "A stale picker completion imported a file into a closed manager");
            open(context, world, pos);

            // Search and keyboard selection.
            setField(context, "Search songs", "beta");
            waitFor(context, screen -> screen.shownSongs().equals(List.of(betaId)));
            setField(context, "Search songs", "");
            context.runOnClient(client -> screen(client).selectSong(alphaId));
            context.getInput().pressKey(GLFW.GLFW_KEY_DOWN);
            waitFor(context, screen -> betaId.equals(screen.selectedSong()));
            context.getInput().pressKey(GLFW.GLFW_KEY_UP);
            waitFor(context, screen -> alphaId.equals(screen.selectedSong()));

            // Editable metadata.
            click(context, "Details");
            setField(context, "Title", "Alpha Edited");
            setField(context, "Artist", "Test Band");
            setField(context, "Tags", "calm, test");
            click(context, "Save details");
            context.waitFor(client -> metadata(music, alphaId).equals(new MusicCatalog.Metadata("Alpha Edited", "Test Band", "calm, test")));
            setField(context, "Title", "   ");
            click(context, "Save details");
            waitFor(context, screen -> screen.message().getString().equals("A song needs a title."));
            setField(context, "Title", "Alpha Edited");

            // Preview uses the exclusive output and stops on request.
            click(context, "Preview");
            context.waitFor(client -> previewing(music, alphaId));
            click(context, "Stop preview");
            context.waitFor(client -> music.view().state() == State.IDLE);

            verifyBackgroundMusicHold(context, music, alphaId);

            // Playlists: create, rename, add, order, remove.
            click(context, "Playlists");
            click(context, "New playlist");
            setField(context, "Playlist name", "Road Trip");
            click(context, "Save name");
            waitFor(context, screen -> playlist(music, screen.selectedPlaylist()) != null
                    && playlist(music, screen.selectedPlaylist()).name().equals("Road Trip"));
            UUID roadTrip = screen(context).selectedPlaylist();
            click(context, "Rename");
            setField(context, "Playlist name", "Road Trip 2");
            click(context, "Save name");
            context.waitFor(client -> playlist(music, roadTrip).name().equals("Road Trip 2"));
            verifyAddSongs(context, music, roadTrip, alphaId, betaId);
            for (UUID song : List.of(alphaId, betaId)) {
                context.runOnClient(client -> screen(client).selectSong(song));
                if (screen(context).view() != MusicManagerScreen.View.DETAILS) click(context, "Details");
                click(context, "Add to list");
                click(context, "Road Trip 2");
                context.waitFor(client -> playlist(music, roadTrip).songs().contains(song));
            }
            click(context, "Add to list");
            check(!button(context, "Road Trip 2").active, "A song already in a playlist cannot be added twice");
            click(context, "Cancel");
            click(context, "Songs");
            waitFor(context, screen -> screen.shownSongs().equals(List.of(alphaId, betaId)));
            context.runOnClient(client -> screen(client).selectSong(betaId));
            click(context, "Move up");
            context.waitFor(client -> playlist(music, roadTrip).songs().equals(List.of(betaId, alphaId)));
            verifyTrims(context, music, roadTrip, betaId);
            context.getInput().pressKey(GLFW.GLFW_KEY_DOWN);
            waitFor(context, screen -> alphaId.equals(screen.selectedSong()));
            click(context, "Remove");
            context.waitFor(client -> playlist(music, roadTrip).songs().equals(List.of(betaId)));
            context.waitTicks(3);
            context.takeScreenshot("music-manager-compact");
            context.runOnClient(client -> client.options.guiScale().set(1));
            context.getInput().resizeWindow(1280, 800);
            context.waitTicks(5);
            context.takeScreenshot("music-manager-wide");
            context.runOnClient(client -> client.options.guiScale().set(0));
            context.getInput().resizeWindow(854, 480);
            context.waitTicks(3);

            // Closing the manager stops a preview; a fresh service reads the same library after a restart.
            context.runOnClient(client -> screen(client).selectSong(alphaId));
            context.getInput().pressKey(GLFW.GLFW_KEY_P);
            context.waitFor(client -> previewing(music, alphaId));
            context.runOnClient(client -> client.screen.onClose());
            context.waitFor(client -> client.screen == null && music.view().state() == State.IDLE);
            context.runOnClient(client -> ClientMusic.close());
            MusicPlayer restarted = context.computeOnClient(ClientMusic::player);
            context.waitFor(client -> !restarted.view().loading());
            check(metadata(restarted, alphaId).title().equals("Alpha Edited"), "Metadata survives a restart");
            check(playlist(restarted, roadTrip).songs().equals(List.of(betaId)), "Playlist order survives a restart");
            check(playlist(restarted, roadTrip).ranges().equals(Map.of(betaId, new MusicCatalog.Range(1_250, 4_000))),
                    "A trim survives its playlist's edits and a restart");

            // Removing the block closes the manager and leaves the library intact.
            open(context, world, pos);
            world.getServer().runOnServer(server -> server.getPlayerList().getPlayers().getFirst().level()
                    .setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()));
            context.waitFor(client -> client.screen == null);
            check(context.computeOnClient(client -> song(restarted, alphaId) != null && song(restarted, betaId) != null),
                    "Breaking the Music Manager must not touch the library");
            world.getServer().runOnServer(server -> server.getPlayerList().getPlayers().getFirst().level()
                    .setBlockAndUpdate(pos, ModBlocks.MUSIC_MANAGER.defaultBlockState()));

            // Song deletion states its scope, keeps the source file and reclaims the managed copy.
            open(context, world, pos);
            Path betaManaged = settle(context, context.computeOnClient(client -> restarted.editLibrary(c -> c.resolveAsset(betaId))));
            context.runOnClient(client -> screen(client).selectSong(betaId));
            click(context, "Details");
            click(context, "Delete song");
            context.waitFor(client -> client.screen instanceof ConfirmScreen);
            String scope = context.computeOnClient(client -> client.screen.getNarrationMessage().getString());
            check(scope.contains("All Songs and 1 custom playlist,"), "Deletion must state its scope: " + scope);
            context.takeScreenshot("music-manager-delete-confirmation");
            context.clickScreenButton("Delete");
            context.waitFor(client -> song(restarted, betaId) == null && playlist(restarted, roadTrip).songs().isEmpty());
            check(Files.exists(beta), "Deleting a song must keep the user's original file");
            context.waitFor(client -> !Files.exists(betaManaged), 200);

            // Playlist deletion keeps its songs.
            waitFor(context, screen -> true);
            context.runOnClient(client -> screen(client).selectPlaylist(roadTrip));
            click(context, "Playlists");
            click(context, "Delete list");
            context.waitFor(client -> client.screen instanceof ConfirmScreen);
            context.clickScreenButton("Delete");
            context.waitFor(client -> playlist(restarted, roadTrip) == null && song(restarted, alphaId) != null);

            // A missing managed copy is reported and cannot be previewed.
            Path alphaManaged = settle(context, context.computeOnClient(client -> restarted.editLibrary(c -> c.resolveAsset(alphaId))));
            context.runOnClient(client -> client.screen.onClose());
            context.waitFor(client -> client.screen == null);
            Files.delete(alphaManaged);
            open(context, world, pos);
            waitFor(context, screen -> screen.unavailableSongs().contains(alphaId));
            context.runOnClient(client -> screen(client).selectSong(alphaId));
            click(context, "Details");
            check(!button(context, "Preview").active, "A missing song cannot be previewed");
            context.takeScreenshot("music-manager-missing-file");
            click(context, "Delete song");
            context.waitFor(client -> client.screen instanceof ConfirmScreen);
            context.clickScreenButton("Delete");
            context.waitFor(client -> song(restarted, alphaId) == null);
            context.runOnClient(client -> client.screen.onClose());
            context.waitFor(client -> client.screen == null);
        } catch (IOException error) {
            throw new AssertionError("Music Manager fixture failed", error);
        } finally {
            cleanUp(context, songsBefore, listsBefore);
            try (var files = Files.walk(root)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            } catch (IOException ignored) {
                // Temporary directory only.
            }
        }
    }

    /** Adds songs from inside an empty playlist by mouse and keyboard, then empties it again. */
    private static void verifyAddSongs(ClientGameTestContext context, MusicPlayer music, UUID list, UUID alpha, UUID beta) {
        click(context, "Songs");
        waitFor(context, screen -> screen.shownSongs().isEmpty());
        click(context, "Add songs…");
        waitFor(context, screen -> screen.shownSongs().equals(List.of(alpha, beta)));
        check(context.computeOnClient(client -> client.screen.getFocused() instanceof EditBox), "Adding songs starts in the search field");
        context.takeScreenshot("music-manager-add-songs");
        setField(context, "Search songs", "beta");
        waitFor(context, screen -> screen.shownSongs().equals(List.of(beta)));
        setField(context, "Search songs", "");
        // Compact layout at 427x240: the list starts 14 right and 68 down, and its second row is Beta.
        context.runOnClient(client -> {
            var event = new MouseButtonEvent(40, 68 + 18, new MouseButtonInfo(GLFW.GLFW_MOUSE_BUTTON_LEFT, 0));
            client.screen.mouseClicked(event, false);
            client.screen.mouseReleased(event);
        });
        context.waitFor(client -> playlist(music, list).songs().equals(List.of(beta)));
        waitFor(context, screen -> screen.shownSongs().equals(List.of(alpha)) && alpha.equals(screen.selectedSong()));
        context.getInput().pressKey(GLFW.GLFW_KEY_ENTER);
        context.waitFor(client -> playlist(music, list).songs().equals(List.of(beta, alpha)));
        waitFor(context, screen -> screen.shownSongs().isEmpty());
        click(context, "Done");
        waitFor(context, screen -> screen.shownSongs().equals(List.of(beta, alpha)));
        click(context, "Add songs…");
        context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
        waitFor(context, screen -> screen.shownSongs().equals(List.of(beta, alpha)));
        for (UUID song : List.of(beta, alpha)) {
            context.runOnClient(client -> screen(client).selectSong(song));
            click(context, "Remove");
            context.waitFor(client -> !playlist(music, list).songs().contains(song));
        }
        click(context, "Playlists");
    }

    /** Trims the selected entry through the real panel. Starts and ends on the Songs view with {@code song} selected. */
    private static void verifyTrims(ClientGameTestContext context, MusicPlayer music, UUID list, UUID song) {
        click(context, "Details");
        click(context, "Trim…");
        long duration = song(music, song).format().durationMillis();
        check(fieldValue(context, "Start").equals("0:00") && fieldValue(context, "End").equals(TrackTime.format(duration)),
                "An untrimmed entry starts from the whole song");
        for (var bad : Map.of("abc", "Use times like 1:05 or 1:05.250.", "9:00", "The end must be " + TrackTime.format(duration) + " or earlier.",
                "0:00.999", "A trim must be at least one second long.").entrySet()) {
            setField(context, "End", bad.getKey());
            click(context, "Save trim");
            waitFor(context, screen -> screen.message().getString().equals(bad.getValue()));
            check(playlist(music, list).ranges().isEmpty(), "Invalid trim was saved: " + bad.getKey());
        }
        setField(context, "Start", "1.25");
        setField(context, "End", "0:04");
        click(context, "Preview trim");
        context.waitFor(client -> previewing(music, song) && music.view().durationMillis() == 2_750);
        check(playlist(music, list).ranges().isEmpty(), "Previewing must not save a trim");
        check(screen(context).message().getString().isEmpty(), "A corrected trim clears the earlier error");
        context.waitFor(client -> music.view().positionMillis() > 100);
        check(context.computeOnClient(client -> music.view().positionMillis() <= 2_750), "Preview time is relative to the trim");
        context.waitFor(client -> music.view().state() == State.ENDED, 200);
        check(context.computeOnClient(client -> music.view().positionMillis() == 2_750), "A trim preview ends at the trim's end");
        click(context, "Preview trim");
        context.waitFor(client -> previewing(music, song));
        click(context, "Stop preview");
        context.waitFor(client -> music.view().state() == State.IDLE);
        context.takeScreenshot("music-manager-trim-compact");
        resize(context, 1, 1280, 800);
        context.takeScreenshot("music-manager-trim-wide");
        // 320x240 is the smallest scaled window Minecraft chooses.
        resize(context, 2, 640, 480);
        check(fieldValue(context, "Start").equals("1.25"), "A resize keeps the trim draft");
        context.takeScreenshot("music-manager-trim-narrow");
        click(context, "Back");
        context.takeScreenshot("music-manager-details-narrow");
        resize(context, 0, 854, 480);
        click(context, "Trim…");
        check(fieldValue(context, "Start").equals("0:00"), "Back discards an unsaved trim");
        setField(context, "Start", "1.25");
        setField(context, "End", "0:04");
        click(context, "Save trim");
        context.waitFor(client -> new MusicCatalog.Range(1_250, 4_000).equals(playlist(music, list).ranges().get(song)));
        click(context, "Trim…");
        check(fieldValue(context, "Start").equals("0:01.250") && fieldValue(context, "End").equals("0:04"), "Trim reopens as saved");
        click(context, "Full song");
        context.waitFor(client -> playlist(music, list).ranges().isEmpty());
        click(context, "Trim…");
        setField(context, "Start", "0:01.250");
        setField(context, "End", "4");
        click(context, "Save trim");
        context.waitFor(client -> !playlist(music, list).ranges().isEmpty());
        context.takeScreenshot("music-manager-trimmed-details");
        click(context, "Trim…");
        context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
        context.waitTicks(2);
        check(context.computeOnClient(client -> client.screen instanceof MusicManagerScreen) && button(context, "Save details") != null,
                "Escape leaves the trim panel without closing the manager");

        // Ordinary previews and All Songs use the whole song.
        click(context, "Preview");
        context.waitFor(client -> previewing(music, song) && music.view().durationMillis() > 4_000);
        click(context, "Stop preview");
        context.runOnClient(client -> screen(client).selectPlaylist(MusicCatalog.ALL_SONGS));
        context.waitTicks(2);
        check(!button(context, "Trim…").active, "All Songs cannot be trimmed");
        context.runOnClient(client -> screen(client).selectPlaylist(list));
        context.waitTicks(2);
        click(context, "Songs");
        context.takeScreenshot("music-manager-trimmed-row");
    }

    private static void resize(ClientGameTestContext context, int scale, int width, int height) {
        context.runOnClient(client -> client.options.guiScale().set(scale));
        context.getInput().resizeWindow(width, height);
        context.waitTicks(5);
    }

    private static String fieldValue(ClientGameTestContext context, String hint) {
        return context.computeOnClient(client -> client.screen.children().stream()
                .filter(child -> child instanceof EditBox field && field.getMessage().getString().equals(hint))
                .map(child -> ((EditBox) child).getValue()).findFirst().orElseThrow());
    }

    /** Minecraft's music stops for a preview, cannot restart under it, and returns to its normal schedule. */
    private static void verifyBackgroundMusicHold(ClientGameTestContext context, MusicPlayer music, UUID song) {
        // A partly faded biome track: its gain applies to the whole Music category.
        context.runOnClient(client -> {
            client.getMusicManager().startPlaying(Musics.GAME);
            setManager(client, "currentGain", 0.25F);
            client.getSoundManager().updateCategoryVolume(SoundSource.MUSIC, 0.25F);
        });
        check(context.computeOnClient(client -> client.getMusicManager().isPlayingMusic(Musics.GAME)), "Background music fixture");
        context.runOnClient(client -> music.preview(song));
        context.waitFor(client -> music.view().state() == State.PLAYING && !client.getMusicManager().isPlayingMusic(Musics.GAME));
        check(context.computeOnClient(MusicManagerClientGameTest::musicGain) == 1.0F, "A biome fade must not quiet an imported song");
        context.runOnClient(client -> client.getMusicManager().startPlaying(Musics.GAME));
        context.waitTicks(2);
        check(context.computeOnClient(client -> previewing(music, song) && !client.getMusicManager().isPlayingMusic(Musics.GAME)),
                "Background music restarted under an imported song");

        context.runOnClient(client -> music.pause());
        context.waitTicks(2);
        check(context.computeOnClient(MusicManagerClientGameTest::musicGain) == 0.25F, "Pausing returns Minecraft's own gain");
        int delay = context.computeOnClient(client -> (int) manager(client, "nextSongDelay"));
        check(delay > 0 && delay < Integer.MAX_VALUE / 2, "Background music must wait its normal delay: " + delay);
        check(context.computeOnClient(client -> manager(client, "currentMusic") == null), "Background music restarted at once");

        // Resuming holds it again, and stopping releases it.
        context.runOnClient(client -> music.play());
        context.waitFor(client -> music.view().state() == State.PLAYING && musicGain(client) == 1.0F);
        int held = context.computeOnClient(client -> (int) manager(client, "nextSongDelay"));
        context.waitTicks(5);
        check(context.computeOnClient(client -> (int) manager(client, "nextSongDelay")) == held, "The wait must not run down while held");
        context.runOnClient(client -> {
            music.stop();
            setManager(client, "currentGain", 1.0F);
        });
        context.waitTicks(2);
        check(context.computeOnClient(MusicManagerClientGameTest::musicGain) == 1.0F, "Stopping restores the Music category");
    }

    private static Object manager(net.minecraft.client.Minecraft client, String name) {
        return field(client.getMusicManager(), name);
    }

    private static void setManager(net.minecraft.client.Minecraft client, String name, Object value) {
        try {
            var field = client.getMusicManager().getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(client.getMusicManager(), value);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static float musicGain(net.minecraft.client.Minecraft client) {
        return ((Object2FloatMap<?>) field(field(client.getSoundManager(), "soundEngine"), "gainBySource")).getFloat(SoundSource.MUSIC);
    }

    private static Object field(Object owner, String name) {
        try {
            var field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(owner);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static void cleanUp(ClientGameTestContext context, Set<UUID> songs, Set<UUID> lists) {
        MusicPlayer music = context.computeOnClient(ClientMusic::player);
        context.waitFor(client -> !music.view().loading());
        var done = context.computeOnClient(client -> music.editLibrary(catalog -> {
            for (var list : catalog.snapshot().playlists()) if (!lists.contains(list.id())) catalog.deletePlaylist(list.id());
            for (var song : catalog.snapshot().songs()) if (!songs.contains(song.id())) catalog.deleteSong(song.id());
            return null;
        }));
        context.waitFor(client -> done.isDone());
    }

    // ---- Fixtures -------------------------------------------------------------------------------------

    /** Silent 44.1 kHz MPEG-1 Layer III frames; the frame count makes each file's bytes distinct. */
    private static Path track(Path file, int frames) throws IOException {
        byte[] frame = new byte[417];
        frame[0] = (byte) 0xff;
        frame[1] = (byte) 0xfb;
        frame[2] = (byte) 0x90;
        try (var stream = Files.newOutputStream(file)) {
            for (int i = 0; i < frames; i++) stream.write(frame);
        }
        return file;
    }

    private static void pick(Path path, Runnable click) {
        pickWith(() -> path, click);
    }

    /** Replaces the native dialog while {@code click} starts a pick, as the skin picker fixture does. */
    private static void pickWith(Supplier<Path> result, Runnable click) {
        try {
            var selection = MusicFilePicker.class.getDeclaredField("selection");
            selection.setAccessible(true);
            Object original = selection.get(null);
            selection.set(null, result);
            try {
                click.run();
            } finally {
                selection.set(null, original);
            }
        } catch (ReflectiveOperationException error) {
            throw new AssertionError("Could not install the MP3 picker fixture", error);
        }
    }

    /** Lets the client tick until a library result is published; the client is paused between test steps. */
    private static <T> T settle(ClientGameTestContext context, java.util.concurrent.CompletableFuture<T> future) {
        context.waitFor(client -> future.isDone());
        return future.join();
    }

    private static void await(CountDownLatch gate) {
        try {
            gate.await();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    // ---- Helpers --------------------------------------------------------------------------------------

    private static void open(ClientGameTestContext context, TestSingleplayerContext world, BlockPos pos) {
        world.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            var level = player.level();
            level.getBlockState(pos).useWithoutItem(level, player,
                    new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
            if (!(player.containerMenu instanceof MusicManagerMenu)) throw new AssertionError("Server did not open the manager");
        });
        context.waitForScreen(MusicManagerScreen.class);
        context.waitTicks(2);
    }

    private static MusicManagerScreen screen(ClientGameTestContext context) {
        return context.computeOnClient(MusicManagerClientGameTest::screen);
    }

    private static MusicManagerScreen screen(net.minecraft.client.Minecraft client) {
        if (client.screen instanceof MusicManagerScreen screen) return screen;
        throw new AssertionError("Music Manager is not open: " + client.screen);
    }

    private static void waitFor(ClientGameTestContext context, Predicate<MusicManagerScreen> condition) {
        context.waitFor(client -> client.screen instanceof MusicManagerScreen screen && condition.test(screen));
    }

    private static void click(ClientGameTestContext context, String text) {
        context.waitTicks(2);
        context.waitFor(client -> findButton(client, text) != null);
        context.clickScreenButton(text);
        context.waitTicks(2);
    }

    private static Button button(ClientGameTestContext context, String text) {
        return context.computeOnClient(client -> findButton(client, text));
    }

    private static Button findButton(net.minecraft.client.Minecraft client, String text) {
        return client.screen == null ? null : client.screen.children().stream()
                .filter(child -> child instanceof Button button && button.visible && button.getMessage().getString().equals(text))
                .map(child -> (Button) child).findFirst().orElse(null);
    }

    private static void setField(ClientGameTestContext context, String hint, String value) {
        context.waitFor(client -> client.screen != null && client.screen.children().stream()
                .anyMatch(child -> child instanceof EditBox field && field.visible && field.getMessage().getString().equals(hint)));
        context.runOnClient(client -> client.screen.children().stream()
                .filter(child -> child instanceof EditBox field && field.visible && field.getMessage().getString().equals(hint))
                .map(child -> (EditBox) child).findFirst().orElseThrow().setValue(value));
    }

    private static boolean previewing(MusicPlayer music, UUID id) {
        var view = music.view();
        return view.song() != null && view.song().id().equals(id)
                && (view.state() == State.PREPARING || view.state() == State.PLAYING);
    }

    private static MusicCatalog.Song song(MusicPlayer music, UUID id) {
        return music.view().catalog().songs().stream().filter(song -> song.id().equals(id)).findFirst().orElse(null);
    }

    private static MusicCatalog.Metadata metadata(MusicPlayer music, UUID id) {
        var song = song(music, id);
        return song == null ? null : song.metadata();
    }

    private static MusicCatalog.Playlist playlist(MusicPlayer music, UUID id) {
        return music.view().catalog().playlists().stream().filter(list -> list.id().equals(id)).findFirst().orElse(null);
    }

    private static Set<UUID> ids(List<UUID> ids) {
        return new HashSet<>(ids);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
