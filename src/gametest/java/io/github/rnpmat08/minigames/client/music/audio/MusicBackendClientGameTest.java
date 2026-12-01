package io.github.rnpmat08.minigames.client.music.audio;

import io.github.rnpmat08.minigames.block.ModBlocks;
import io.github.rnpmat08.minigames.client.music.ClientMusic;
import io.github.rnpmat08.minigames.client.music.LocalAudioTransport;
import io.github.rnpmat08.minigames.client.music.LocalAudioTransport.State;
import io.github.rnpmat08.minigames.client.music.MusicPlayer;
import io.github.rnpmat08.minigames.client.music.MusicPreferences.Repeat;
import io.github.rnpmat08.minigames.client.music.catalog.MusicCatalog;
import io.github.rnpmat08.minigames.client.screen.GameTableScreen;
import io.github.rnpmat08.minigames.client.screen.MusicPanelFixture;
import io.github.rnpmat08.minigames.client.screen.RelayScreen;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

public final class MusicBackendClientGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        context.runOnClient(client -> {
            client.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
            client.getSoundManager().refreshCategoryVolume(SoundSource.MASTER);
        });
        try {
            Path root = Files.createTempDirectory("minigames-music-client-");
            try {
                exerciseCatalogPlayback(context, root);
                Path second = root.resolve("second.mp3");
                writeSilentTrack(second, 350);
                exerciseTableLifecycle(context, root.resolve("synthetic.mp3"), second);
            } finally {
                try (var files = Files.walk(root)) {
                    for (Path path : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
                }
            }
        } catch (IOException error) {
            throw new AssertionError("Music fixture or catalog failed", error);
        }
    }

    private static void exerciseTableLifecycle(ClientGameTestContext context, Path fixture, Path second) {
        try (var world = context.worldBuilder().create()) {
            BlockPos pos = world.getServer().computeOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                var anchor = player.blockPosition().north(2);
                player.level().setBlockAndUpdate(anchor, ModBlocks.GAME_TABLE.defaultBlockState());
                return anchor;
            });
            openTable(world, pos);
            context.waitForScreen(GameTableScreen.class);
            MusicPlayer player = context.computeOnClient(ClientMusic::player);
            context.waitFor(client -> !player.view().loading());
            equal(context.computeOnClient(client -> player.view().state()), State.IDLE, "Opening a real table never autoplays");
            var imported = context.computeOnClient(client -> player.editLibrary(catalog -> catalog.importMp3(fixture)));
            context.waitFor(client -> imported.isDone());
            var track = imported.join().song();
            var created = context.computeOnClient(client -> player.editLibrary(catalog -> catalog.createPlaylist("Music GameTest")));
            context.waitFor(client -> created.isDone());
            var playlist = created.join();
            var configured = context.computeOnClient(client -> player.editLibrary(catalog -> {
                var other = catalog.importMp3(second).song();
                catalog.editPlaylist(playlist.id(), playlist.name(), List.of(track.id(), other.id()));
                return other.id();
            }));
            context.waitFor(client -> configured.isDone());
            var other = configured.join();
            context.runOnClient(client -> {
                player.setMuted(true);
                player.setShuffle(false);
                player.setRepeat(Repeat.OFF);
                player.selectPlaylist(MusicCatalog.ALL_SONGS);
                client.options.guiScale().set(2);
            });
            context.getInput().resizeWindow(640, 480);
            context.clickScreenButton("Rock Paper Scissors");
            context.waitFor(client -> client.screen instanceof GameTableScreen game
                    && game.getMenu().isRockPaperScissorsSelected());
            context.clickScreenButton("Music");
            context.waitTicks(2);
            context.getInput().pressKey(GLFW.GLFW_KEY_1);
            context.waitTicks(2);
            equal(context.computeOnClient(client -> ((GameTableScreen) client.screen).getMenu().hasRoundResult()),
                    false, "An open music panel captures RPS shortcuts");
            press(context, "All Songs");
            equal(context.computeOnClient(MusicPanelFixture::rows), List.of("All Songs", "Music GameTest"), "The playlist control lists playlists");
            row(context, 1, -1);
            equal(context.computeOnClient(client -> player.view().preferences().playlistId()), playlist.id(), "Choosing a playlist selects it");
            equal(context.computeOnClient(MusicPanelFixture::rows), List.of("synthetic", "second"), "The list shows the playlist's songs");
            press(context, "Play");
            awaitTrack(context, player, track.id());
            press(context, "Pause");
            context.waitFor(client -> player.view().state() == State.PAUSED);
            context.waitTick();
            context.runOnClient(client -> MusicPanelFixture.press(client, "Seek", 0.6));
            press(context, "Play");
            context.waitFor(client -> player.view().state() == State.PLAYING && player.view().positionMillis() > 4000);
            // The bar draws this position every frame, so it must not show the old one until the next tick.
            context.waitTick();
            long[] seeked = context.computeOnClient(client -> {
                MusicPanelFixture.press(client, "Seek", 0.25);
                return new long[]{player.view().positionMillis(), player.view().durationMillis()};
            });
            if (Math.abs(seeked[0] - seeked[1] / 4) > seeked[1] / 20) {
                throw new AssertionError("Seek bar still shows " + seeked[0] + " of " + seeked[1]);
            }
            context.waitFor(client -> player.view().state() == State.PLAYING);
            press(context, "Next");
            awaitTrack(context, player, other);
            press(context, "Previous");
            awaitTrack(context, player, track.id());

            // Choose a song, queue from the row symbols, and manage Up next.
            row(context, 1, -1);
            awaitTrack(context, player, other);
            row(context, 0, 0);
            row(context, 1, 1);
            equal(upNext(context, player), List.of(other, track.id()), "Row symbols add to the queue and play next");
            equal(context.computeOnClient(client -> player.view().song().id()), other, "Queueing does not interrupt the song");
            context.takeScreenshot("music-panel-songs");
            press(context, "Up next (2)");
            equal(context.computeOnClient(MusicPanelFixture::rows), List.of("second", "synthetic"), "Up next lists songs in order");
            context.takeScreenshot("music-panel-up-next");
            row(context, 0, 0);
            equal(upNext(context, player), List.of(track.id()), "A row symbol removes one queued song");
            press(context, "Next");
            awaitTrack(context, player, track.id());
            equal(context.computeOnClient(client -> player.view().fromUpNext()), true, "Next takes the queued song first");
            press(context, "Songs");
            context.runOnClient(MusicPanelFixture::focusList);
            context.getInput().pressKey(GLFW.GLFW_KEY_END);
            context.getInput().pressKey(GLFW.GLFW_KEY_Q);
            context.waitTick();
            equal(upNext(context, player), List.of(other), "Q queues the selected song");
            context.getInput().pressKey(GLFW.GLFW_KEY_HOME);
            context.getInput().pressKey(GLFW.GLFW_KEY_N);
            context.waitTick();
            equal(upNext(context, player), List.of(track.id(), other), "N plays the selected song next");
            context.getInput().pressKey(GLFW.GLFW_KEY_DOWN);
            context.getInput().pressKey(GLFW.GLFW_KEY_ENTER);
            awaitTrack(context, player, other);
            equal(context.computeOnClient(client -> player.view().fromUpNext()), false, "Enter plays the selected song");
            press(context, "Up next (2)");
            press(context, "Clear");
            equal(upNext(context, player), List.of(), "Clear empties Up next");
            press(context, "Songs");

            press(context, "Shuffle");
            equal(context.computeOnClient(client -> player.view().preferences().shuffle()), true, "Shuffle toggle");
            press(context, "Repeat");
            equal(context.computeOnClient(client -> player.view().preferences().repeat()), Repeat.ALL, "Repeat cycle");
            press(context, "Volume");
            if (context.computeOnClient(client -> Math.abs(player.view().preferences().volume() - 0.5f)) > 0.1f) {
                throw new AssertionError("Volume bar did not move to its midpoint");
            }
            press(context, "Unmute");
            equal(context.computeOnClient(client -> player.view().preferences().muted()), false, "Mute toggle");
            press(context, "Mute");
            equal(context.computeOnClient(client -> player.view().preferences().muted()), true, "Unmute toggle");
            context.takeScreenshot("music-panel-rps-compact");
            context.runOnClient(client -> client.options.guiScale().set(1));
            context.getInput().resizeWindow(960, 600);
            context.waitTicks(3);
            equal(context.computeOnClient(client -> player.view().state()), State.PLAYING, "Resize keeps playback active");
            context.takeScreenshot("music-panel-rps-wide");
            context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
            context.waitTick();
            context.getInput().pressKey(GLFW.GLFW_KEY_1);
            context.waitFor(client -> client.screen instanceof GameTableScreen game && game.getMenu().hasRoundResult());
            context.runOnClient(client -> client.options.guiScale().set(2));
            context.getInput().resizeWindow(640, 480);
            context.waitTicks(3);
            context.takeScreenshot("music-panel-rps-collapsed");
            var table = context.computeOnClient(client -> client.screen);
            context.runOnClient(client -> client.setScreen(new ConfirmScreen(
                    confirmed -> client.setScreen(table), Component.literal("Temporary confirmation"), Component.empty())));
            context.waitTick();
            equal(context.computeOnClient(client -> player.view().state()), State.PLAYING,
                    "A temporary screen preserves the real table context");
            context.runOnClient(client -> {
                client.setScreen(table);
                table.onClose();
            });
            context.waitFor(client -> player.view().context() == MusicPlayer.Context.NONE);
            equal(Mp3PcmStream.openCount(), 0, "Actual menu close releases playback");

            openTable(world, pos);
            context.waitForScreen(GameTableScreen.class);
            equal(context.computeOnClient(client -> player.view().state()), State.IDLE, "Reopen requires explicit Play");
            context.runOnClient(client -> ClientMusic.player(client).play());
            context.waitFor(client -> {
                var playback = player.view();
                if (playback.state() == State.FAILED) throw new AssertionError(playback.notice());
                return playback.state() == State.PLAYING && playback.positionMillis() > 100;
            });
            BlockPos relayPos = world.getServer().computeOnServer(server -> {
                var serverPlayer = server.getPlayerList().getPlayers().getFirst();
                var anchor = serverPlayer.blockPosition().east(2);
                serverPlayer.level().setBlockAndUpdate(anchor, ModBlocks.RELAY_TABLE.defaultBlockState());
                return anchor;
            });
            openTable(world, relayPos);
            context.waitForScreen(RelayScreen.class);
            equal(context.computeOnClient(client -> ClientMusic.player(client).view().state()), State.IDLE,
                    "Switching tables stops the old track without autoplay");
            equal(Mp3PcmStream.openCount(), 0, "Table switch releases the old output");
            context.waitFor(client -> client.screen instanceof RelayScreen screen && screen.getMenu().state() != null);
            context.clickScreenButton("Music");
            press(context, "Play");
            context.waitFor(client -> player.view().state() == State.PLAYING);
            context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
            context.clickScreenButton("Deal cards");
            context.waitFor(client -> client.screen instanceof RelayScreen screen && screen.getMenu().state().game() != null);
            equal(context.computeOnClient(client -> player.view().state()), State.PLAYING,
                    "Dealing Relay cards preserves setup playback");
            context.clickScreenButton("Sit");
            context.waitFor(client -> client.screen instanceof RelayScreen screen && screen.getMenu().state().seated());
            context.runOnClient(client -> client.screen.onClose());
            context.waitFor(client -> player.view().context() == MusicPlayer.Context.NONE);
            equal(world.getServer().computeOnServer(server -> server.getPlayerList().getPlayers().getFirst().isPassenger()),
                    true, "Closing the Relay menu leaves the player seated");
            equal(Mp3PcmStream.openCount(), 0, "Menu close while seated releases audio");
            world.getServer().runOnServer(server -> server.getPlayerList().getPlayers().getFirst().stopRiding());

            openTable(world, pos);
            context.waitForScreen(GameTableScreen.class);
            context.runOnClient(client -> ClientMusic.player(client).play());
            context.waitFor(client -> player.view().state() == State.PLAYING);
            world.getServer().runOnServer(server -> {
                var serverPlayer = server.getPlayerList().getPlayers().getFirst();
                serverPlayer.level().removeBlock(pos, false);
            });
            context.waitFor(client -> player.view().context() == MusicPlayer.Context.NONE);
            equal(Mp3PcmStream.openCount(), 0, "Server invalidation releases playback");
            var deleted = context.computeOnClient(client -> player.editLibrary(catalog -> {
                catalog.deleteSong(track.id());
                catalog.deleteSong(other);
                catalog.deletePlaylist(playlist.id());
                return null;
            }));
            context.waitFor(client -> deleted.isDone());
            deleted.join();
        }
    }

    private static void awaitTrack(ClientGameTestContext context, MusicPlayer player, java.util.UUID song) {
        context.waitFor(client -> player.view().state() == State.PLAYING
                && player.view().song() != null && player.view().song().id().equals(song));
    }

    private static void press(ClientGameTestContext context, String label) {
        context.waitTicks(2);
        context.runOnClient(client -> MusicPanelFixture.press(client, label));
        context.waitTicks(2);
    }

    private static void row(ClientGameTestContext context, int index, int symbol) {
        context.waitTicks(2);
        context.runOnClient(client -> MusicPanelFixture.row(client, index, symbol));
        context.waitTicks(2);
    }

    private static List<java.util.UUID> upNext(ClientGameTestContext context, MusicPlayer player) {
        return context.computeOnClient(client -> player.view().upNext().stream().map(MusicPlayer.Queued::song).toList());
    }

    private static void openTable(TestSingleplayerContext world, BlockPos pos) {
        world.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            var level = player.level();
            level.getBlockState(pos).useWithoutItem(level, player,
                    new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
        });
    }

    private static void exerciseCatalogPlayback(ClientGameTestContext context, Path root) throws IOException {
        Path external = root.resolve("synthetic.mp3");
        writeSilentTrack(external, 300);
        try (var catalog = MusicCatalog.open(root.resolve("library"), LocalAudioBackend.probe())) {
            var song = catalog.importMp3(external).song();
            Path managed = catalog.resolveAsset(song.id());
            LocalAudioTransport sound = context.computeOnClient(LocalAudioBackend::transport);
            try {
                context.runOnClient(client -> {
                    sound.setGain(0);
                    sound.play(1, managed, song.format(), 0);
                });
                awaitProgress(context, sound, 150);
                var paused = context.computeOnClient(client -> {
                    sound.pause();
                    return sound.snapshot();
                });
                context.waitTicks(4);
                equal(context.computeOnClient(client -> sound.snapshot()), paused, "Pause freezes playback");
                equal(paused.state(), State.PAUSED, "Pause releases the sound");
                equal(Mp3PcmStream.openCount(), 0, "Pause closes the stream");

                context.runOnClient(client -> {
                    sound.seek(1200);
                    sound.resume();
                });
                awaitProgress(context, sound, 1350);
                context.runOnClient(client -> client.getSoundManager().reload());
                context.waitFor(client -> sound.snapshot().state() == State.PAUSED);
                equal(Mp3PcmStream.openCount(), 0, "Reload releases the stream");

                long duration = song.format().durationMillis();
                context.runOnClient(client -> {
                    sound.seek(duration - 400);
                    sound.resume();
                });
                context.waitFor(client -> sound.snapshot().state() == State.ENDED, 160);
                var ended = context.computeOnClient(client -> sound.snapshot());
                equal(ended.positionMillis(), duration, "Engine drain completes at the decoded duration");
                equal(Mp3PcmStream.openCount(), 0, "Engine end releases the stream");

                context.runOnClient(client -> {
                    sound.play(2, managed, song.format(), 0);
                    sound.stop();
                    sound.play(3, managed, song.format(), 2000);
                });
                awaitProgress(context, sound, 2150);
                var replacement = context.computeOnClient(client -> sound.snapshot());
                equal(replacement.generation(), 3L, "Only the replacement is current");
                equal(Mp3PcmStream.openCount(), 1, "Only one stream remains open");
                context.runOnClient(client -> sound.stop());
                context.waitTicks(4);
                equal(Mp3PcmStream.openCount(), 0, "Stop releases the replacement");
            } finally {
                context.runOnClient(client -> sound.close());
            }

            catalog.deleteSong(song.id());
            equal(catalog.collectUnreferencedAssets(), 1, "Deleted song reclaims its managed copy after stop");
            if (!Files.isRegularFile(external)) throw new AssertionError("The imported original was removed");
        }
    }

    private static void awaitProgress(ClientGameTestContext context, LocalAudioTransport sound, long target) {
        context.waitFor(client -> {
            var snapshot = sound.snapshot();
            if (snapshot.state() == State.FAILED) throw new AssertionError(snapshot.error());
            return snapshot.state() == State.PLAYING && snapshot.positionMillis() >= target;
        }, 160);
    }

    private static void writeSilentTrack(Path file, int frames) throws IOException {
        // 44.1 kHz MPEG-1 Layer III, 128 kbit/s, stereo. Zero side information encodes silence.
        byte[] frame = new byte[417];
        frame[0] = (byte) 0xff;
        frame[1] = (byte) 0xfb;
        frame[2] = (byte) 0x90;
        try (var stream = Files.newOutputStream(file)) {
            for (int i = 0; i < frames; i++) stream.write(frame);
        }
    }

    private static void equal(Object actual, Object expected, String message) {
        if (!expected.equals(actual)) throw new AssertionError(message + ": " + actual + " vs " + expected);
    }
}
