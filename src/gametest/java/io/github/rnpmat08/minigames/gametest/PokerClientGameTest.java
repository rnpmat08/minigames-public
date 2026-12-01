package io.github.rnpmat08.minigames.gametest;

import io.github.rnpmat08.minigames.block.ModBlocks;
import io.github.rnpmat08.minigames.client.screen.PokerScreen;
import io.github.rnpmat08.minigames.client.screen.PokerUi;
import io.github.rnpmat08.minigames.client.poker.SkinLibrary;
import io.github.rnpmat08.minigames.client.poker.PokerSkinFiles;
import io.github.rnpmat08.minigames.client.poker.PokerDialogue;
import io.github.rnpmat08.minigames.client.poker.PokerAvatarPoseChecks;
import io.github.rnpmat08.minigames.game.poker.Holdem;
import io.github.rnpmat08.minigames.game.poker.PokerIdentity;
import io.github.rnpmat08.minigames.game.poker.PokerRemarks;
import io.github.rnpmat08.minigames.menu.PokerMenu;
import io.github.rnpmat08.minigames.menu.PokerPresentation;
import io.github.rnpmat08.minigames.menu.PokerGuiFixtures;
import io.github.rnpmat08.minigames.menu.PokerGuiFixtures.Scenario;
import io.github.rnpmat08.minigames.client.screen.GameTableScreen;
import java.util.function.Predicate;
import java.util.function.IntPredicate;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.UUID;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

public final class PokerClientGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        context.runOnClient(client -> client.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0));
        if (Boolean.getBoolean("minigames.verifySharedSkinRestart")) return;
        context.runOnClient(client -> PokerAvatarPoseChecks.verify());
        try (var singleplayer = context.worldBuilder().create()) {
            singleplayer.getClientLevel().waitForChunksRender();
            BlockPos anchor = singleplayer.getServer().computeOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                var level = player.level();
                var pos = player.blockPosition().north(2).above();
                var block = ModBlocks.POKER_TABLE;
                var state = block.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.NORTH);
                level.setBlockAndUpdate(pos, state);
                block.setPlacedBy(level, pos, state, player, new ItemStack(block.asItem()));
                return pos;
            });

            verifyLocalRecovery(context, singleplayer, anchor);
            openTable(singleplayer, anchor);
            context.waitForScreen(PokerScreen.class);
            context.waitFor(client -> !SkinLibrary.loading() && SkinLibrary.catalog().skins().isEmpty());
            context.runOnClient(client -> client.screen.children().stream()
                    .filter(child -> child instanceof EditBox edit && edit.visible
                            && edit.getMessage().getString().equals("Bot 1 name"))
                    .map(child -> (EditBox) child).findFirst().orElseThrow().setValue("Default Rival"));
            click(context, "Steve");
            click(context, "Start game");
            waitForMenu(context, menu -> hasBot(menu, new PokerIdentity("Default Rival", "", false)));
            verifyEndGameConfirmation(context, singleplayer);
            waitForMenu(context, menu -> menu.value(PokerMenu.COUNT) == 0);
            waitForButton(context, "Steve");
            context.runOnClient(client -> client.screen.children().stream()
                    .filter(child -> child instanceof EditBox edit && edit.visible
                            && edit.getMessage().getString().equals("Bot 1 name"))
                    .map(child -> (EditBox) child).findFirst().orElseThrow().setValue(""));
            var skins = installLocalSkins(context);
            verifyCompactSetup(context);
            verifySkinLinkPanel(context);
            verifyLocalFilePicker(context);
            verifyBotSetup(context, skins.getFirst());
            click(context, "Start game");
            waitForMenu(context, menu -> menu.value(PokerMenu.COUNT) == 2 && menu.value(PokerMenu.POT) == 30
                    && menu.value(PokerMenu.SEATS) == 990 && menu.value(PokerMenu.HOLE) > 0);
            waitForMenu(context, menu -> hasBot(menu, skins.getFirst()));
            context.waitTicks(3);
            assertPixels(context.takeScreenshot("poker-custom-bot-live"), PokerClientGameTest::magenta, 35);
            int firstCard = context.computeOnClient(client -> ((PokerScreen) client.screen).getMenu().value(PokerMenu.HOLE));
            verifyDialogue(context, singleplayer);

            verifyWagerDraft(context);
            click(context, "i");
            waitForButton(context, "Back to table");
            assertButton(context, "Call", false, false);
            context.takeScreenshot("poker-help");
            click(context, "v");
            context.takeScreenshot("poker-help-scrolled");
            click(context, "Back to table");

            click(context, "Equity: off");
            waitForButton(context, "Equity: on");
            context.waitTicks(10);
            context.takeScreenshot("poker-heads-up-equity");
            click(context, "Equity: on");
            waitForButton(context, "Equity: off");

            click(context, "Close");
            context.waitFor(client -> client.screen == null);
            // This test opens the far half directly on the server. Wait for the real close packet
            // first, as a normal right-click would follow that packet on the same connection.
            for (int ticks = 0; hasOpenServerMenu(singleplayer); ticks++) {
                if (ticks == 40) throw new AssertionError("Server did not close the first poker menu");
                context.waitTick();
            }
            openTable(singleplayer, anchor.north());
            waitForMenu(context, menu -> menu.value(PokerMenu.POT) == 30 && menu.value(PokerMenu.HOLE) == firstCard);
            waitForMenu(context, menu -> hasBot(menu, skins.getFirst()));

            click(context, "Fold");
            try {
                waitForMenu(context, menu -> menu.value(PokerMenu.PHASE) == Holdem.Phase.COMPLETE.ordinal()
                        && menu.value(PokerMenu.POT) == 0 && menu.value(PokerMenu.SEATS) == 990);
            } catch (AssertionError error) {
                String client = context.computeOnClient(game -> game.screen instanceof PokerScreen screen
                        ? menuState(screen.getMenu()) : String.valueOf(game.screen));
                String server = singleplayer.getServer().computeOnServer(game ->
                        game.getPlayerList().getPlayers().getFirst().containerMenu instanceof PokerMenu poker
                                ? menuState(poker) : "No poker menu");
                throw new AssertionError("Fold did not settle. Client " + client + ", server " + server, error);
            }
            click(context, "Next hand");
            waitForMenu(context, menu -> menu.value(PokerMenu.HAND) == 2 && menu.value(PokerMenu.DEALER) == 1);
            waitForMenu(context, menu -> hasBot(menu, skins.getFirst()));
            playToSettlement(context);
            confirmEndGame(context);
            waitForMenu(context, menu -> menu.value(PokerMenu.COUNT) == 0);

            // Exercise a confirmed raise through the real widgets and server, separately from the fold flow.
            click(context, "Start game");
            waitForMenu(context, menu -> menu.value(PokerMenu.COUNT) == 2 && menu.value(PokerMenu.POT) == 30);
            int revision = context.computeOnClient(client -> ((PokerScreen) client.screen).getMenu().value(PokerMenu.REVISION));
            click(context, "Raise...");
            enterAmount(context, "20");
            click(context, "Confirm");
            waitForMenu(context, menu -> menu.value(PokerMenu.REVISION) != revision);
            waitForMenu(context, menu -> menu.value(PokerMenu.POT) + menu.value(PokerMenu.SEATS)
                    + menu.value(PokerMenu.SEATS + PokerMenu.SEAT_SIZE) == 2_000);
            confirmEndGame(context);
            waitForMenu(context, menu -> menu.value(PokerMenu.COUNT) == 0);
            verifyFixtures(context, singleplayer, anchor);
            verifyWorldScenes(context, singleplayer, anchor, skins);
            verifyRockPaperScissors(context, singleplayer, anchor);
        }
    }

    private static void verifyLocalRecovery(ClientGameTestContext context, TestSingleplayerContext singleplayer,
                                            BlockPos anchor) {
        var oldOwner = new UUID(0, 1);
        var bot = new PokerIdentity("Saved Bot", "", false);
        var saved = singleplayer.getServer().computeOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            return PokerGuiFixtures.installScene(player.level(), anchor, oldOwner, List.of(bot));
        });
        openTable(singleplayer, anchor.north());
        waitForMenu(context, menu -> menu.value(PokerMenu.COUNT) == PokerMenu.RECOVERABLE);
        waitForMenu(context, menu -> menu.value(PokerMenu.HOLE) == 0);
        waitForButton(context, "Resume saved game");
        context.takeScreenshot("poker-resume-private-world");
        singleplayer.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            PokerGuiFixtures.verifySavedScene(player.level(), anchor, oldOwner, saved);
        });

        click(context, "Resume saved game");
        waitForMenu(context, menu -> menu.value(PokerMenu.COUNT) == 2 && menu.value(PokerMenu.POT) == 30
                && menu.value(PokerMenu.HOLE) > 0 && hasBot(menu, bot));
        singleplayer.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            PokerGuiFixtures.verifySavedScene(player.level(), anchor, player.getUUID(), saved);
        });
        closeMenu(context, singleplayer);
        openTable(singleplayer, anchor);
        waitForMenu(context, menu -> menu.value(PokerMenu.COUNT) == 2 && hasBot(menu, bot));
        confirmEndGame(context);
        waitForMenu(context, menu -> menu.value(PokerMenu.COUNT) == 0);
        closeMenu(context, singleplayer);
    }

    private static boolean hasBot(PokerMenu menu, PokerIdentity bot) {
        return menu.presentation() != null && menu.presentation().bots().equals(List.of(bot));
    }

    private static List<PokerIdentity> installLocalSkins(ClientGameTestContext context) {
        var game = context.computeOnClient(client -> client.gameDirectory.toPath());
        var folder = game.resolve(PokerSkinFiles.FOLDER);
        try {
            Files.createDirectories(folder);
            writeSkin(folder.resolve("00-gametest-magenta.png"), 0xfff818ee);
            writeSkin(folder.resolve("01-gametest-lime.png"), 0xff88f817);
            writeSkin(folder.resolve("02-gametest-teal.png"), 0xff12f8e6);
            for (int i = 0; i < 5; i++) writeSkin(folder.resolve("zz-library-" + i + ".png"), 0xff101011 + i);
        } catch (IOException exception) {
            throw new AssertionError("Could not create disposable local skin fixtures", exception);
        }
        context.runOnClient(SkinLibrary::refresh);
        context.waitFor(client -> SkinLibrary.catalog().skins().size() == 8);
        return context.computeOnClient(client -> SkinLibrary.catalog().skins().stream().filter(s -> s.label().contains("gametest"))
                .map(s -> new PokerIdentity(s.label().contains("magenta") ? "River Quinn" : s.label().contains("lime") ? "Moss" : "Blue",
                        s.key(), s.label().contains("magenta"))).toList());
    }

    private static void writeSkin(Path path, int color) throws IOException {
        var image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) image.setRGB(x, y, color);
        ImageIO.write(image, "png", path.toFile());
    }

    private static void verifyBotSetup(ClientGameTestContext context, PokerIdentity expected) {
        setBotName(context, "Illegal!");
        assertButton(context, "Start game", true, false);
        setBotName(context, expected.name());
        assertButton(context, "Import PNG...", true, true);
        click(context, "Choose skin...");
        click(context, "v");
        click(context, "^");
        enterAmount(context, "gametest-magenta");
        click(context, "Edit skin details");
        context.runOnClient(client -> {
            var fields = client.screen.children().stream().filter(child -> child instanceof EditBox box && box.visible)
                    .map(EditBox.class::cast).toList();
            fields.get(0).setValue("Magenta avatar");
            fields.get(1).setValue("bold, evening");
        });
        click(context, "Save details");
        enterAmount(context, "evening");
        assertButton(context, "> Magenta avatar", true, true);
        assertWidgetBounds(context);
        context.takeScreenshot("poker-skin-library-search");
        click(context, "> Magenta avatar");
        click(context, "Classic");
        assertButton(context, "Slim", true, true);
        assertPixels(context.takeScreenshot("poker-custom-bot-setup"), PokerClientGameTest::magenta, 70);
        click(context, "Steve");
        if (countPixels(context.takeScreenshot("poker-default-bot-setup"), PokerClientGameTest::magenta) > 20) {
            throw new AssertionError("The setup portrait did not revert from the imported skin");
        }
        click(context, "Choose skin...");
        enterAmount(context, "magenta avatar");
        click(context, "Magenta avatar");
        click(context, "Classic");
    }

    private static void verifyLocalFilePicker(ClientGameTestContext context) {
        Path file = context.computeOnClient(client -> client.gameDirectory.toPath().resolve("png-import-test/picked-file.png"));
        try {
            Files.createDirectories(file.getParent());
            writeSkin(file, 0xff7664cb);
        } catch (IOException error) {
            throw new AssertionError("Could not create the PNG picker fixture", error);
        }
        var invalid = file.resolveSibling("invalid-skin.png");
        try {
            Files.writeString(invalid, "Not a PNG");
        } catch (IOException error) {
            throw new AssertionError("Could not write the invalid skin fixture", error);
        }
        int catalogSize = context.computeOnClient(client -> SkinLibrary.catalog().skins().size());
        for (var rejected : List.of(invalid, file.resolveSibling("missing-skin.png"))) {
            io.github.rnpmat08.minigames.client.poker.SkinPickerFixture.select(rejected, () -> click(context, "Import PNG..."));
            waitForButton(context, "Import PNG...");
            int after = context.computeOnClient(client -> SkinLibrary.catalog().skins().size());
            if (after != catalogSize) throw new AssertionError("Rejected picker path changed the shared skin catalog");
        }
        io.github.rnpmat08.minigames.client.poker.SkinPickerFixture.select(file, () -> click(context, "Import PNG..."));
        context.waitFor(client -> SkinLibrary.catalog().skins().stream().anyMatch(skin -> skin.label().startsWith("Local picked-file")));
        var imported = context.computeOnClient(client -> SkinLibrary.catalog().skins().stream()
                .filter(skin -> skin.label().startsWith("Local picked-file")).findFirst().orElseThrow());
        enterAmount(context, "picked-file");
        click(context, "> " + imported.label());
        click(context, "Start game");
        waitForMenu(context, menu -> hasBot(menu, new PokerIdentity("picked-file", imported.key(), false)));
        confirmEndGame(context);
        waitForMenu(context, menu -> menu.value(PokerMenu.COUNT) == 0);
        waitForButton(context, "Steve");
        click(context, "Steve");
        click(context, "Choose skin...");
        enterAmount(context, "picked-file");
        click(context, "Delete skin");
        click(context, "Cancel");
        if (context.computeOnClient(client -> SkinLibrary.find(imported.key())) == null) {
            throw new AssertionError("Cancelling deletion removed the skin");
        }
        click(context, "Delete skin");
        context.takeScreenshot("poker-delete-skin-confirmation");
        click(context, "Delete PNG");
        context.waitFor(client -> SkinLibrary.find(imported.key()) == null);
        if (!Files.isRegularFile(file)) throw new AssertionError("The original PNG was removed outside the library");
        click(context, "Back to setup");
    }

    private static void verifySkinLinkPanel(ClientGameTestContext context) {
        context.getInput().resizeWindow(640, 480);
        click(context, "Bots: 1");
        click(context, "Skin link...");
        assertButton(context, "Import skin", true, false);
        context.getInput().typeChars("file:///test.png");
        assertAmount(context, "file:///test.png");
        assertButton(context, "Import skin", true, false);
        enterAmount(context, "https://namemc.com/skin/63455d7069b397c2");
        assertButton(context, "Import skin", true, true);
        click(context, "Bot 1");
        assertButton(context, "Bot 2", true, true);
        assertWidgetBounds(context);
        context.takeScreenshot("poker-skin-link-compact");
        click(context, "Back to setup");
        click(context, "Bots: 2");
        click(context, "Bots: 3");
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(4);
    }

    private static void verifyCompactSetup(ClientGameTestContext context) {
        context.runOnClient(client -> client.options.guiScale().set(2));
        context.getInput().resizeWindow(640, 480);
        click(context, "Bots: 1");
        click(context, "Bots: 2");
        assertWidgetBounds(context);
        long fields = context.computeOnClient(client -> client.screen.children().stream()
                .filter(child -> child instanceof EditBox field && field.visible).count());
        if (fields != 4) throw new AssertionError("Three-bot setup must show all three editable names and the chip field");
        context.takeScreenshot("poker-three-bot-setup-compact");
        click(context, "Bots: 3");
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(4);
    }

    private static void setBotName(ClientGameTestContext context, String name) {
        context.runOnClient(client -> client.screen.children().stream().filter(child -> child instanceof EditBox field && field.visible)
                .map(child -> (EditBox) child).skip(1).findFirst().orElseThrow().setValue(name));
    }

    private static void verifyDialogue(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        if (context.computeOnClient(PokerDialogue::enabled)) click(context, "Dialogue: on");
        assertButton(context, "Log", false, false);
        click(context, "Dialogue: off");
        singleplayer.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            var menu = (PokerMenu) player.containerMenu;
            var older = new PokerRemarks.Line(999, 1, 1, PokerRemarks.Event.CALL, 1);
            var latest = new PokerRemarks.Line(1000, 2, 1, PokerRemarks.Event.RAISE, 1);
            var bots = List.of(new PokerIdentity("River Quinn", "", false));
            ServerPlayNetworking.send(player, new PokerPresentation.MenuState(menu.containerId,
                    menu.value(PokerMenu.REVISION), bots, List.of(older, latest)));
        });
        context.waitTicks(8);
        assertPixels(context.takeScreenshot("poker-dialogue-unread"), pixel -> pixel == 0xffc52935, 20);
        click(context, "Log");
        waitForButton(context, "Back to table");
        context.waitTicks(42);
        context.takeScreenshot("poker-bot-dialogue-log");
        int scale = context.computeOnClient(client -> client.options.guiScale().get());
        context.runOnClient(client -> client.options.guiScale().set(1));
        context.getInput().resizeWindow(960, 600);
        context.waitTicks(5);
        assertButton(context, "Raise...", true, true);
        context.takeScreenshot("poker-bot-dialogue-docked");
        click(context, "Hide log");
        context.runOnClient(client -> client.options.guiScale().set(scale));
        context.getInput().resizeWindow(854, 480);
        waitForButton(context, "Raise...");
        var read = context.takeScreenshot("poker-dialogue-read");
        if (countPixels(read, pixel -> pixel == 0xffc52935) != 0) throw new AssertionError("Unread badge should clear after opening the log");
        click(context, "Dialogue: on");
        assertButton(context, "Log", false, false);
        context.runOnClient(client -> {
            try {
                if (!Files.readString(client.gameDirectory.toPath().resolve("minigames-poker-dialogue.txt")).strip().equals("off")) {
                    throw new AssertionError("Dialogue preference did not persist");
                }
            } catch (IOException exception) {
                throw new AssertionError("Could not read the saved dialogue preference", exception);
            }
        });
    }

    private static void verifyWorldScenes(ClientGameTestContext context, TestSingleplayerContext singleplayer,
                                          BlockPos original, List<PokerIdentity> bots) {
        closeMenu(context, singleplayer);
        BlockPos anchor = original.above(12);
        singleplayer.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            var level = player.level();
            for (BlockPos floor : BlockPos.betweenClosed(anchor.offset(-6, -1, -6), anchor.offset(7, -1, 7))) {
                level.setBlockAndUpdate(floor, Blocks.SMOOTH_STONE.defaultBlockState());
            }
            level.setBlockAndUpdate(anchor.offset(4, 2, 5), Blocks.SMOOTH_STONE.defaultBlockState());
            player.connection.teleport(anchor.getX() + 4.5, anchor.getY() + 3, anchor.getZ() + 5.5, 141.3f, 32);
        });
        context.waitTicks(20);
        context.getInput().resizeWindow(960, 720);
        context.waitTicks(5);
        var empty = context.takeScreenshot("poker-scene-empty-area");
        IntPredicate[] colors = {PokerClientGameTest::magenta, PokerClientGameTest::lime, PokerClientGameTest::teal};
        int[] background = java.util.Arrays.stream(colors).mapToInt(color -> countPixels(empty, color)).toArray();
        Direction[] directions = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
        int[] botCounts = {3, 1, 2, 3};
        for (int i = 0; i < directions.length; i++) {
            Direction facing = directions[i];
            int count = botCounts[i];
            singleplayer.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                var level = player.level();
                var block = ModBlocks.POKER_TABLE;
                var state = block.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, facing);
                level.setBlockAndUpdate(anchor, state);
                block.setPlacedBy(level, anchor, state, player, new ItemStack(block.asItem()));
                PokerGuiFixtures.installScene(level, anchor, player.getUUID(), bots.subList(0, count));
            });
            context.waitTicks(15);
            Path screenshot = context.takeScreenshot("poker-scene-" + facing.getName() + "-" + (count + 1) + "-seats");
            for (int seat = 0; seat < colors.length; seat++) {
                int pixels = countPixels(screenshot, colors[seat]) - background[seat];
                if (seat < count ? pixels < 60 : pixels > 25) {
                    throw new AssertionError("Unexpected avatar pixels for seat " + (seat + 1) + " facing " + facing + ": " + pixels);
                }
            }
            if (facing == Direction.WEST) {
                context.runOnClient(client -> {
                    try {
                        Files.delete(client.gameDirectory.toPath().resolve(PokerSkinFiles.FOLDER).resolve("00-gametest-magenta.png"));
                    } catch (IOException exception) {
                        throw new AssertionError("Could not remove the disposable skin fixture", exception);
                    }
                    SkinLibrary.refresh(client);
                });
                context.waitFor(client -> SkinLibrary.find(bots.getFirst().skin()) == null);
                context.waitTicks(3);
                var fallback = context.takeScreenshot("poker-scene-missing-skin-fallback");
                int importedPixels = countPixels(screenshot, colors[0]) - background[0];
                int fallbackPixels = countPixels(fallback, colors[0]) - background[0];
                if (!context.computeOnClient(client -> SkinLibrary.bot(client, bots.getFirst()).equals(SkinLibrary.STEVE))
                        || fallbackPixels * 4 > importedPixels
                        || countPixels(fallback, colors[1]) < background[1] + 60) {
                    throw new AssertionError("Expected Steve fallback and other skins retained; imported pixels "
                            + importedPixels + ", remaining similar pixels " + fallbackPixels);
                }
            }
            if (i == 0) {
                openTable(singleplayer, anchor.relative(facing));
                waitForMenu(context, menu -> menu.value(PokerMenu.COUNT) == 4);
                confirmEndGame(context);
                waitForMenu(context, menu -> menu.value(PokerMenu.COUNT) == 0);
                closeMenu(context, singleplayer);
                context.waitTicks(14);
                if (countPixels(context.takeScreenshot("poker-scene-after-end"), colors[0]) > background[0] + 25) {
                    throw new AssertionError("The ended session left an avatar at its table");
                }
            }
            singleplayer.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                player.level().removeBlock(anchor.relative(facing), false);
            });
            context.waitTicks(15);
            if (countPixels(context.takeScreenshot("poker-scene-removed-" + facing.getName()), colors[0]) > background[0] + 25) {
                throw new AssertionError("The removed table left an avatar");
            }
        }
        singleplayer.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            player.connection.teleport(original.getX() + 0.5, original.getY() - 1, original.getZ() + 2.5, 180, 0);
        });
        context.waitTicks(8);
    }

    private static boolean magenta(int pixel) { return red(pixel) > 90 && blue(pixel) > 85 && green(pixel) < 75; }
    private static boolean lime(int pixel) { return green(pixel) > 105 && red(pixel) > 43 && blue(pixel) < 45; }
    private static boolean teal(int pixel) { return green(pixel) > 95 && blue(pixel) > 85 && red(pixel) < 55; }
    private static int red(int pixel) { return pixel >>> 16 & 255; }
    private static int green(int pixel) { return pixel >>> 8 & 255; }
    private static int blue(int pixel) { return pixel & 255; }

    private static void assertPixels(Path path, IntPredicate matches, int minimum) {
        int pixels = countPixels(path, matches);
        if (pixels < minimum) throw new AssertionError("Expected skin pixels in " + path + ", found " + pixels);
    }

    private static int countPixels(Path path, IntPredicate matches) {
        try {
            var image = ImageIO.read(path.toFile());
            int count = 0;
            for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) {
                if (matches.test(image.getRGB(x, y))) count++;
            }
            return count;
        } catch (IOException exception) {
            throw new AssertionError("Could not read screenshot " + path, exception);
        }
    }

    private static void verifyFixtures(ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos anchor) {
        installFixture(context, singleplayer, anchor, Scenario.FOUR_SEATS);
        waitForMenu(context, menu -> menu.value(PokerMenu.COUNT) == 4 && menu.value(PokerMenu.ACTOR) == 0);
        context.runOnClient(client -> client.options.guiScale().set(1));
        context.getInput().resizeWindow(1280, 800);
        context.waitTicks(3);
        assertWidgetBounds(context);
        assertHeroCardsRendered(context, "poker-four-seats-large");
        click(context, "Music");
        context.takeScreenshot("music-panel-poker-wide");
        context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
        context.waitForScreen(PokerScreen.class);
        context.runOnClient(client -> client.options.guiScale().set(2));
        context.getInput().resizeWindow(640, 480);
        context.waitTicks(3);
        assertWidgetBounds(context);
        assertHeroCardsRendered(context, "poker-four-seats-small");
        context.runOnClient(client -> client.screen.keyPressed(new KeyEvent(GLFW.GLFW_KEY_PAGE_DOWN, 0, 0)));
        assertHeroCardsRendered(context, "poker-four-seats-scroll-ignored");
        click(context, "Raise...");
        enterAmount(context, "40");
        click(context, "Music");
        context.takeScreenshot("music-panel-poker-compact-wager");
        context.getInput().pressKey(GLFW.GLFW_KEY_E);
        context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
        context.waitForScreen(PokerScreen.class);
        assertAmount(context, "40");
        context.runOnClient(client -> {
            if (!(client.screen.getFocused() instanceof EditBox)) throw new AssertionError("Music did not restore wager focus");
        });
        assertButton(context, "End game", false, false);
        context.takeScreenshot("poker-raise-small");
        // Simulate a delayed, accepted action arriving while a draft is open. It must be discarded.
        int revision = context.computeOnClient(client -> ((PokerScreen) client.screen).getMenu().value(PokerMenu.REVISION));
        singleplayer.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            var menu = (PokerMenu) player.containerMenu;
            menu.clickMenuButton(player, menu.command(PokerMenu.ACTION + Holdem.Action.CALL.ordinal(), 0));
            menu.broadcastChanges();
        });
        waitForMenu(context, menu -> menu.value(PokerMenu.REVISION) != revision);
        context.waitTicks(3);
        assertButton(context, "Confirm", false, false);
        context.runOnClient(client -> {
            boolean draftVisible = client.screen.children().stream().anyMatch(child -> child instanceof EditBox field && field.visible);
            if (draftVisible) throw new AssertionError("Stale wager was retained");
        });
        // The call lets every bot act within one command; each seat now shows its latest public action.
        waitForMenu(context, menu -> PokerMenu.decodeAction(menu.value(PokerMenu.SEATS + PokerMenu.SEAT_ACTION)) == Holdem.Action.CALL
                && PokerMenu.decodeAction(menu.value(PokerMenu.SEATS + PokerMenu.SEAT_SIZE + PokerMenu.SEAT_ACTION)) != null);
        context.takeScreenshot("poker-action-labels-small");
        context.runOnClient(client -> client.options.guiScale().set(1));
        context.getInput().resizeWindow(1280, 800);
        context.waitTicks(3);
        assertWidgetBounds(context);
        context.takeScreenshot("poker-action-labels-large");
        context.runOnClient(client -> client.options.guiScale().set(2));
        context.getInput().resizeWindow(640, 480);
        context.waitTicks(3);

        installFixture(context, singleplayer, anchor, Scenario.THREE_SEATS);
        waitForMenu(context, menu -> menu.value(PokerMenu.COUNT) == 3 && menu.value(PokerMenu.ACTOR) == 0);
        context.waitTicks(3);
        assertWidgetBounds(context);
        context.takeScreenshot("poker-three-seats-small");

        installFixture(context, singleplayer, anchor, Scenario.SHORT_ALL_IN);
        waitForMenu(context, menu -> menu.value(PokerMenu.MAX) == 25 && menu.value(PokerMenu.MIN) == 40);
        click(context, "Raise...");
        enterAmount(context, "4");
        assertButton(context, "Confirm", true, false);
        enterAmount(context, "5");
        assertButton(context, "Confirm", true, true);
        click(context, "Raise To");
        assertAmount(context, "25");
        click(context, "Raise By");
        assertAmount(context, "5");
        context.takeScreenshot("poker-short-all-in");
        click(context, "Confirm");
        waitForMenu(context, menu -> menu.value(PokerMenu.PHASE) == Holdem.Phase.COMPLETE.ordinal()
                && menu.value(PokerMenu.SEATS) + menu.value(PokerMenu.SEATS + PokerMenu.SEAT_SIZE) == 200);

        installFixture(context, singleplayer, anchor, Scenario.NO_REOPEN);
        waitForMenu(context, menu -> menu.value(PokerMenu.ACTOR) == 0 && menu.value(PokerMenu.RAISE) == 0);
        context.waitTicks(3);
        assertButton(context, "Raise...", true, false);
        assertButton(context, "All-in", true, false);
        assertButton(context, "Call", true, true);
        context.takeScreenshot("poker-short-raise-no-reopen");

        installFixture(context, singleplayer, anchor, Scenario.FOUR_SHOWDOWN);
        waitForMenu(context, menu -> menu.value(PokerMenu.COUNT) == 4 && menu.value(PokerMenu.PHASE) == Holdem.Phase.COMPLETE.ordinal());
        context.waitTicks(3);
        assertHeroCardsRendered(context, "poker-showdown-small");
        context.runOnClient(client -> client.screen.keyPressed(new KeyEvent(GLFW.GLFW_KEY_PAGE_DOWN, 0, 0)));
        assertHeroCardsRendered(context, "poker-showdown-scroll-ignored");
        context.runOnClient(client -> client.screen.mouseScrolled(160, 100, 0, -20));
        context.waitTicks(2);
        assertHeroCardsRendered(context, "poker-showdown-wheel-ignored");
        context.runOnClient(client -> client.options.guiScale().set(1));
        context.getInput().resizeWindow(1280, 800);
        context.waitTicks(3);
        assertWidgetBounds(context);
        assertHeroCardsRendered(context, "poker-showdown-large");
        context.runOnClient(client -> client.screen.keyPressed(new KeyEvent(GLFW.GLFW_KEY_PAGE_DOWN, 0, 0)));
        context.waitTicks(2);
        assertHeroCardsRendered(context, "poker-showdown-large-scroll-ignored");
        context.getInput().resizeWindow(960, 720);
        context.runOnClient(client -> client.options.guiScale().set(3));
        context.waitTicks(3);
        assertWidgetBounds(context);
        assertHeroCardsRendered(context, "poker-showdown-scale-three");
        context.runOnClient(client -> client.options.guiScale().set(2));
        context.getInput().resizeWindow(854, 480);
        installFixture(context, singleplayer, anchor, Scenario.OPEN_BET);
        waitForMenu(context, menu -> menu.value(PokerMenu.BET) == 0 && menu.value(PokerMenu.ACTOR) == 0);
        click(context, "Bet...");
        enterAmount(context, "20");
        click(context, "Raise To");
        assertAmount(context, "20");
        context.takeScreenshot("poker-opening-bet-preview");
        click(context, "Confirm");
        waitForMenu(context, menu -> menu.value(PokerMenu.REVISION) > 0);
        waitForMenu(context, menu -> menu.value(PokerMenu.POT) + menu.value(PokerMenu.SEATS)
                + menu.value(PokerMenu.SEATS + PokerMenu.SEAT_SIZE) == 2_000);
        for (var scenario : new Scenario[] {Scenario.TWO_SHOWDOWN, Scenario.THREE_SHOWDOWN, Scenario.SPLIT_SHOWDOWN, Scenario.SIDE_POT_SHOWDOWN}) {
            installFixture(context, singleplayer, anchor, scenario);
            waitForMenu(context, menu -> menu.value(PokerMenu.PHASE) == Holdem.Phase.COMPLETE.ordinal());
            context.runOnClient(client -> client.options.guiScale().set(2));
            context.getInput().resizeWindow(640, 480);
            context.waitTicks(3);
            assertHeroCardsRendered(context, "poker-" + scenario.name().toLowerCase() + "-all-visible");
            if (scenario == Scenario.SPLIT_SHOWDOWN) {
                waitForMenu(context, menu -> {
                    for (int i = 0; i < 4; i++) if (menu.value(PokerMenu.SEATS + i * PokerMenu.SEAT_SIZE + 3) != 1_000_000) return false;
                    return true;
                });
            }
            if (scenario == Scenario.SIDE_POT_SHOWDOWN) {
                waitForMenu(context, menu -> {
                    int awards = 0, refunds = 0, stacks = 0;
                    for (int i = 0; i < 4; i++) {
                        int field = PokerMenu.SEATS + i * PokerMenu.SEAT_SIZE;
                        awards += menu.value(field + 3); refunds += menu.value(field + 4); stacks += menu.value(field);
                    }
                    return awards == 3_000_000 && refunds == 1_000_000 && stacks == 4_000_000;
                });
            }
        }
        context.runOnClient(client -> client.options.guiScale().set(2));
        context.getInput().resizeWindow(854, 480);
    }

    private static void installFixture(ClientGameTestContext context, TestSingleplayerContext singleplayer,
            BlockPos anchor, Scenario scenario) {
        closeMenu(context, singleplayer);
        singleplayer.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            PokerGuiFixtures.install(player.level(), anchor, player.getUUID(), scenario);
        });
        openTable(singleplayer, anchor);
        context.waitForScreen(PokerScreen.class);
    }

    private static void closeMenu(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        context.runOnClient(client -> {
            if (client.screen != null) client.screen.onClose();
        });
        context.waitFor(client -> client.screen == null);
        for (int ticks = 0; hasOpenServerMenu(singleplayer); ticks++) {
            if (ticks == 40) throw new AssertionError("Server did not close the menu");
            context.waitTick();
        }
    }

    private static void assertWidgetBounds(ClientGameTestContext context) {
        context.runOnClient(client -> {
            var screen = client.screen;
            var widgets = screen.children().stream().filter(child -> child instanceof AbstractWidget widget && widget.visible)
                    .map(child -> (AbstractWidget) child).toList();
            for (var widget : widgets) {
                if (widget.getX() < 0 || widget.getY() < 0 || widget.getRight() > screen.width || widget.getBottom() > screen.height)
                    throw new AssertionError("Clipped widget: " + widget.getMessage().getString());
                for (var other : widgets) {
                    if (widget != other && widget.getX() < other.getRight() && widget.getRight() > other.getX()
                            && widget.getY() < other.getBottom() && widget.getBottom() > other.getY())
                        throw new AssertionError("Overlapping widgets: " + widget.getMessage() + ", " + other.getMessage());
                }
            }
        });
    }

    private static void assertHeroCardsRendered(ClientGameTestContext context, String name) {
        context.waitTicks(5);
        assertWidgetBounds(context);
        assertButton(context, "v", false, false);
        assertButton(context, "^", false, false);
        int[][] regions = context.computeOnClient(client -> {
            var screen = (PokerScreen) client.screen;
            var menu = screen.getMenu();
            var layout = PokerUi.layout(screen.width, screen.height);
            var table = new PokerUi.Table(layout);
            int left = (screen.width - layout.width()) / 2, top = (screen.height - layout.height()) / 2;
            var result = new java.util.ArrayList<int[]>();
            result.add(new int[] {screen.width, screen.height});
            for (int seat = 0; seat < menu.value(PokerMenu.COUNT); seat++) {
                var cards = table.cards(seat, menu.value(PokerMenu.COUNT));
                int field = seat == 0 ? PokerMenu.HOLE : PokerMenu.SEATS + seat * PokerMenu.SEAT_SIZE + 5;
                int cardWidth = PokerUi.cardWidth(cards.height());
                for (int i = 0; i < 2; i++) result.add(new int[] {left + cards.x() + (cardWidth + PokerUi.CARD_GAP) * i, top + cards.y(),
                        cardWidth, cards.height(), menu.value(field + i)});
            }
            var board = table.board();
            int boardCardWidth = PokerUi.cardWidth(board.height());
            for (int i = 0; i < 5; i++) result.add(new int[] {left + board.x() + (boardCardWidth + PokerUi.CARD_GAP) * i, top + board.y(),
                    boardCardWidth, board.height(), menu.value(PokerMenu.BOARD + i)});
            return result.toArray(int[][]::new);
        });
        context.getInput().setCursorPos(0, 0);
        var path = context.takeScreenshot(name);
        try {
            var image = ImageIO.read(path.toFile());
            double sx = (double) image.getWidth() / regions[0][0], sy = (double) image.getHeight() / regions[0][1];
            for (int regionIndex = 1; regionIndex < regions.length; regionIndex++) {
                var region = regions[regionIndex];
                int cream = 0, ink = 0, area = 0;
                for (int y = (int) (region[1] * sy); y < (region[1] + region[3]) * sy; y++) {
                    for (int x = (int) (region[0] * sx); x < (region[0] + region[2]) * sx; x++) {
                        int pixel = image.getRGB(x, y);
                        if (pixel == 0xfff5f1e4) cream++;
                        if (pixel == 0xffa62432 || pixel == 0xff202427) ink++;
                        area++;
                    }
                }
                if (region[4] > 0 && (cream < area / 2 || ink < 8 * sx * sy))
                    throw new AssertionError("Visible card " + regionIndex + " missing or covered in " + name + ": face=" + cream + ", ink=" + ink);
                if (region[4] == 0 && cream > area / 4)
                    throw new AssertionError("Hidden card unexpectedly has a face in " + name);
            }
        } catch (IOException exception) { throw new AssertionError("Cannot inspect " + path, exception); }
    }
    private static void verifyRockPaperScissors(ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos anchor) {
        closeMenu(context, singleplayer);
        BlockPos pos = anchor.east(2);
        singleplayer.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            player.level().setBlockAndUpdate(pos, ModBlocks.GAME_TABLE.defaultBlockState());
        });
        openTable(singleplayer, pos);
        context.waitForScreen(GameTableScreen.class);
        context.clickScreenButton("Rock Paper Scissors");
        context.waitFor(client -> client.screen instanceof GameTableScreen screen && screen.getMenu().isRockPaperScissorsSelected());
        context.waitTicks(2);
        context.getInput().pressKey(GLFW.GLFW_KEY_1);
        context.waitFor(client -> ((GameTableScreen) client.screen).getMenu().hasRoundResult());
        context.clickScreenButton("Next round");
        context.waitFor(client -> !((GameTableScreen) client.screen).getMenu().hasRoundResult());
        context.waitTicks(2);
        context.getInput().pressKey(GLFW.GLFW_KEY_KP_3);
        context.waitFor(client -> ((GameTableScreen) client.screen).getMenu().hasRoundResult());
        context.takeScreenshot("rock-paper-scissors-regression");
        // Finish the first-to-three match with alternating number-row and keypad keys.
        int[] keys = {GLFW.GLFW_KEY_2, GLFW.GLFW_KEY_KP_1, GLFW.GLFW_KEY_3, GLFW.GLFW_KEY_KP_2};
        for (int round = 0; !context.computeOnClient(client -> ((GameTableScreen) client.screen).getMenu().isMatchOver()); round++) {
            if (round == 100) throw new AssertionError("RPS match did not finish in 100 rounds");
            context.clickScreenButton("Next round");
            context.waitFor(client -> !((GameTableScreen) client.screen).getMenu().hasRoundResult());
            context.waitTicks(2);
            context.getInput().pressKey(keys[round % keys.length]);
            context.waitFor(client -> ((GameTableScreen) client.screen).getMenu().hasRoundResult());
        }
        context.waitTicks(2);
        context.takeScreenshot("rock-paper-scissors-match-result");
        context.clickScreenButton("New match");
        context.waitFor(client -> {
            var menu = ((GameTableScreen) client.screen).getMenu();
            return !menu.hasRoundResult() && menu.getWins() + menu.getLosses() + menu.getDraws() == 0;
        });
        context.waitTicks(2);
        context.getInput().pressKey(GLFW.GLFW_KEY_KP_1);
        context.waitFor(client -> ((GameTableScreen) client.screen).getMenu().hasRoundResult());
        context.clickScreenButton("How to play");
        context.takeScreenshot("rock-paper-scissors-rules");
        context.clickScreenButton("Back");
        context.clickScreenButton("Quit game");
        context.waitFor(client -> !((GameTableScreen) client.screen).getMenu().isRockPaperScissorsSelected());
        context.waitTicks(2);
        context.clickScreenButton("Close");
        context.waitFor(client -> client.screen == null);
        // Let the close packet settle before the fixture's world teardown. Returning to an
        // idle menu also avoids entering Fabric's disconnect barrier during a screen transition.
        for (int ticks = 0; singleplayer.getServer().computeOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            return player.containerMenu != player.inventoryMenu;
        }); ticks++) {
            if (ticks == 40) throw new AssertionError("RPS close packet did not settle");
            context.waitTick();
        }
        context.waitTicks(3);
        openTable(singleplayer, pos);
        context.waitForScreen(GameTableScreen.class);
        context.waitTicks(2);
    }

    private static void verifyWagerDraft(ClientGameTestContext context) {
        int revision = context.computeOnClient(client -> ((PokerScreen) client.screen).getMenu().value(PokerMenu.REVISION));
        click(context, "Raise...");
        assertButton(context, "> Raise By", true, false);
        assertAmount(context, "20");
        context.getInput().typeChars("25");
        assertAmount(context, "25");
        assertButton(context, "Confirm", true, true);
        clickSlider(context, true);
        assertAmount(context, "980");
        clickSlider(context, false);
        assertAmount(context, "20");
        click(context, "Raise To");
        assertAmount(context, "40");
        context.takeScreenshot("poker-raise-to-preview");
        click(context, "Raise By");
        assertAmount(context, "20");
        context.getInput().pressKey(GLFW.GLFW_KEY_E);
        context.waitForScreen(PokerScreen.class);
        enterAmount(context, "19");
        assertButton(context, "Confirm", true, false);
        enterAmount(context, "1001");
        assertButton(context, "Confirm", true, false);
        enterAmount(context, "oops");
        assertButton(context, "Confirm", true, false);
        enterAmount(context, "40");
        assertButton(context, "Confirm", true, true);
        context.takeScreenshot("poker-raise-confirmation");
        context.runOnClient(client -> client.screen.keyPressed(new KeyEvent(GLFW.GLFW_KEY_ENTER, 0, 0)));
        context.waitTicks(2);
        waitForMenu(context, menu -> menu.value(PokerMenu.REVISION) == revision && menu.value(PokerMenu.POT) == 30);
        click(context, "Cancel");
        waitForButton(context, "Raise...");
        waitForMenu(context, menu -> menu.value(PokerMenu.REVISION) == revision && menu.value(PokerMenu.POT) == 30);
        click(context, "Raise...");
        enterAmount(context, "40");
        context.runOnClient(client -> client.screen.keyPressed(new KeyEvent(GLFW.GLFW_KEY_ESCAPE, 0, 0)));
        waitForButton(context, "Raise...");
        click(context, "Raise...");
        enterAmount(context, "40");
        click(context, "i");
        click(context, "Back to table");
        assertButton(context, "Confirm", false, false);
        waitForMenu(context, menu -> menu.value(PokerMenu.REVISION) == revision && menu.value(PokerMenu.POT) == 30);
    }

    private static void enterAmount(ClientGameTestContext context, String amount) {
        context.runOnClient(client -> {
            EditBox field = client.screen.children().stream().filter(child -> child instanceof EditBox edit && edit.visible)
                    .map(child -> (EditBox) child).findFirst().orElseThrow();
            field.setValue(amount);
            client.screen.setFocused(field);
        });
    }

    private static void clickSlider(ClientGameTestContext context, boolean maximum) {
        context.runOnClient(client -> {
            var slider = client.screen.children().stream().filter(child -> child instanceof AbstractSliderButton widget && widget.visible)
                    .map(AbstractSliderButton.class::cast).findFirst().orElseThrow();
            int x = maximum ? slider.getRight() - 1 : slider.getX() + 1;
            var event = new MouseButtonEvent(x, slider.getY() + 8, new MouseButtonInfo(GLFW.GLFW_MOUSE_BUTTON_LEFT, 0));
            if (!client.screen.mouseClicked(event, false)) throw new AssertionError("Slider click not handled");
            client.screen.mouseReleased(event);
        });
    }

    private static void assertAmount(ClientGameTestContext context, String amount) {
        context.runOnClient(client -> {
            var field = client.screen.children().stream().filter(child -> child instanceof EditBox edit && edit.visible)
                    .map(child -> (EditBox) child).findFirst().orElseThrow();
            if (!field.getValue().equals(amount)) throw new AssertionError("Mode conversion: expected " + amount + ", got " + field.getValue());
        });
    }

    private static void assertButton(ClientGameTestContext context, String label, boolean visible, boolean active) {
        boolean correct = context.computeOnClient(client -> client.screen.children().stream()
                .anyMatch(child -> child instanceof Button button && button.getMessage().getString().equals(label)
                        && button.visible == visible && (!visible || button.active == active)));
        if (!correct) throw new AssertionError("Unexpected button state: " + label);
    }

    private static void playToSettlement(ClientGameTestContext context) {
        for (int turn = 0; turn < 12; turn++) {
            var menu = context.computeOnClient(client -> ((PokerScreen) client.screen).getMenu());
            int phase = context.computeOnClient(client -> menu.value(PokerMenu.PHASE));
            if (phase == Holdem.Phase.COMPLETE.ordinal()) {
                waitForMenu(context, settled -> settled.value(PokerMenu.POT) == 0
                        && settled.value(PokerMenu.SEATS) + settled.value(PokerMenu.SEATS + PokerMenu.SEAT_SIZE) == 2_000);
                return;
            }
            int revision = context.computeOnClient(client -> menu.value(PokerMenu.REVISION));
            String action = context.computeOnClient(client -> menu.value(PokerMenu.CALL) > 0 ? "Call" : "Check");
            click(context, action);
            waitForMenu(context, updated -> updated.value(PokerMenu.REVISION) != revision);
        }
        throw new AssertionError("Heads-up hand did not settle in 12 actions");
    }

    private static String menuState(PokerMenu menu) {
        return "id=" + menu.containerId + ", revision=" + menu.value(PokerMenu.REVISION)
                + ", phase=" + menu.value(PokerMenu.PHASE) + ", pot=" + menu.value(PokerMenu.POT)
                + ", stack=" + menu.value(PokerMenu.SEATS) + ", error=" + menu.value(PokerMenu.ERROR);
    }

    private static boolean hasOpenServerMenu(TestSingleplayerContext singleplayer) {
        return singleplayer.getServer().computeOnServer(game ->
                game.getPlayerList().getPlayers().getFirst().containerMenu instanceof PokerMenu);
    }

    private static void openTable(TestSingleplayerContext singleplayer, BlockPos pos) {
        singleplayer.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            var level = player.level();
            var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
            level.getBlockState(pos).useWithoutItem(level, player, hit);
        });
    }

    private static void waitForMenu(ClientGameTestContext context, Predicate<PokerMenu> condition) {
        context.waitFor(client -> client.screen instanceof PokerScreen screen && condition.test(screen.getMenu()));
    }

    private static void verifyEndGameConfirmation(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        context.runOnClient(client -> client.options.guiScale().set(2));
        context.getInput().resizeWindow(640, 480);
        var screen = context.computeOnClient(client -> (PokerScreen) client.screen);
        int revision = context.computeOnClient(client -> screen.getMenu().value(PokerMenu.REVISION));

        click(context, "End game");
        context.waitForScreen(ConfirmScreen.class);
        assertWidgetBounds(context);
        context.takeScreenshot("poker-end-game-confirmation-compact");
        clickVisibleButton(context, "Cancel");
        context.waitFor(client -> client.screen == screen);
        waitForMenu(context, menu -> menu.value(PokerMenu.COUNT) > 0 && menu.value(PokerMenu.REVISION) == revision);

        click(context, "End game");
        context.waitForScreen(ConfirmScreen.class);
        context.runOnClient(client -> client.screen.keyPressed(new KeyEvent(GLFW.GLFW_KEY_ESCAPE, 0, 0)));
        context.waitFor(client -> client.screen == screen);
        waitForMenu(context, menu -> menu.value(PokerMenu.COUNT) > 0 && menu.value(PokerMenu.REVISION) == revision);

        click(context, "End game");
        context.waitForScreen(ConfirmScreen.class);
        singleplayer.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            var menu = (PokerMenu) player.containerMenu;
            if (!menu.clickMenuButton(player, menu.command(PokerMenu.ACTION + Holdem.Action.FOLD.ordinal(), 0))) {
                throw new AssertionError("Could not advance the server revision while End game was open");
            }
            menu.broadcastChanges();
        });
        context.waitFor(client -> client.screen == screen);
        waitForMenu(context, menu -> menu.value(PokerMenu.COUNT) > 0 && menu.value(PokerMenu.REVISION) != revision);

        int currentRevision = context.computeOnClient(client -> screen.getMenu().value(PokerMenu.REVISION));
        click(context, "End game");
        context.waitForScreen(ConfirmScreen.class);
        context.runOnClient(client -> {
            var dialog = client.screen;
            var click = buttonClick(dialog, "End game");
            if (!dialog.mouseClicked(click, false)) throw new AssertionError("Confirm click was ignored");
            dialog.mouseReleased(click);
            dialog.mouseClicked(click, true);
            if (client.screen != screen) throw new AssertionError("Repeated Confirm left the Poker screen");
        });
        waitForMenu(context, menu -> menu.value(PokerMenu.COUNT) == 0);
        context.waitTicks(3);
        context.runOnClient(client -> {
            var menu = screen.getMenu();
            if (menu.value(PokerMenu.REVISION) != ((currentRevision + 1) & 0xffff)
                    || menu.value(PokerMenu.ERROR) != PokerMenu.Rejection.NONE.ordinal()) {
                throw new AssertionError("Repeated Confirm sent another End game command");
            }
        });
        context.getInput().resizeWindow(854, 480);
    }

    private static void confirmEndGame(ClientGameTestContext context) {
        click(context, "End game");
        context.waitForScreen(ConfirmScreen.class);
        clickVisibleButton(context, "End game");
        context.waitForScreen(PokerScreen.class);
    }

    private static void click(ClientGameTestContext context, String label) {
        // The client applies menu data before the screen's next container tick updates its controls.
        context.waitTicks(2);
        waitForButton(context, label);
        clickVisibleButton(context, label);
    }

    private static void clickVisibleButton(ClientGameTestContext context, String label) {
        context.runOnClient(client -> {
            var event = buttonClick(client.screen, label);
            if (!client.screen.mouseClicked(event, false)) throw new AssertionError("Mouse did not reach " + label);
            if (client.screen != null) client.screen.mouseReleased(event);
        });
    }

    private static MouseButtonEvent buttonClick(net.minecraft.client.gui.screens.Screen screen, String label) {
        Button button = screen.children().stream().filter(child -> child instanceof Button candidate
                        && candidate.visible && candidate.active && candidate.getMessage().getString().equals(label))
                .map(child -> (Button) child).findFirst().orElseThrow();
        return new MouseButtonEvent(button.getX() + button.getWidth() / 2.0,
                button.getY() + button.getHeight() / 2.0, new MouseButtonInfo(GLFW.GLFW_MOUSE_BUTTON_LEFT, 0));
    }

    private static void waitForButton(ClientGameTestContext context, String label) {
        context.waitFor(client -> client.screen instanceof PokerScreen screen
                && screen.children().stream().anyMatch(child -> child instanceof Button button
                && button.visible && button.active && button.getMessage().getString().equals(label)));
    }
}
