package io.github.rnpmat08.minigames.client.screen;

import io.github.rnpmat08.minigames.block.ModBlocks;
import io.github.rnpmat08.minigames.client.poker.SkinLibrary;
import io.github.rnpmat08.minigames.client.poker.PokerSkinFiles;
import io.github.rnpmat08.minigames.game.relay.ColorRelay;
import io.github.rnpmat08.minigames.menu.RelayFixtures;
import io.github.rnpmat08.minigames.menu.RelayMenu;
import io.github.rnpmat08.minigames.menu.RelayNetwork;
import java.util.List;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import static io.github.rnpmat08.minigames.game.relay.ColorRelay.Phase.*;
import static io.github.rnpmat08.minigames.game.relay.RelayCard.Color.*;
import static io.github.rnpmat08.minigames.game.relay.RelayCard.number;

public final class RelayClientGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        context.runOnClient(client -> client.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0));
        if (Boolean.getBoolean("minigames.verifySharedSkinRestart")) {
            verifyLibraryAfterRestart(context);
            return;
        }
        try (var world = context.worldBuilder().create()) {
            world.getClientLevel().waitForChunksRender();
            context.runOnClient(client -> client.options.guiScale().set(1));
            BlockPos pos = world.getServer().computeOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                var table = player.blockPosition().north(2);
                player.level().setBlockAndUpdate(table, ModBlocks.RELAY_TABLE.defaultBlockState());
                return table;
            });
            testCreativeBreakConfirmation(context, world, pos);
            open(world, pos);
            context.waitForScreen(RelayScreen.class);
            clickButton(context, "Bots: 1");
            clickButton(context, "Bots: 2");
            waitFor(context, state -> state.bots() == 3 && state.game() == null);
            setField(context, "Bot 1 name", "Default One");
            setField(context, "Bot 2 name", "Default Two");
            setField(context, "Bot 3 name", "Default Three");
            clickButton(context, "Steve");
            clickButton(context, "Deal cards");
            waitFor(context, state -> state.game() != null && state.profiles().stream().map(identity -> identity.name())
                    .toList().equals(List.of("Default One", "Default Two", "Default Three"))
                    && state.profiles().stream().allMatch(identity -> identity.skin().isEmpty()));
            clickButton(context, "Setup");
            clickButton(context, "End round");
            waitFor(context, state -> state.game() == null);
            setField(context, "Bot 1 name", "");
            setField(context, "Bot 2 name", "");
            setField(context, "Bot 3 name", "");
            context.takeScreenshot("relay-setup");
            String skin = importSharedSkin(context);
            clickButton(context, "Quick Game");
            waitFor(context, state -> state.mode() == ColorRelay.Mode.RANKING);
            clickButton(context, "Close");
            waitForClose(context, world);
            open(world, pos);
            waitFor(context, state -> state.mode() == ColorRelay.Mode.RANKING && state.profiles().size() == 3
                    && state.profiles().getFirst().name().equals("Cinder"));
            clickButton(context, "Deal cards");
            waitFor(context, state -> state.game() != null && state.game().counts().size() == 4
                    && state.profiles().getFirst().name().equals("Cinder")
                    && state.profiles().getFirst().skin().equals(skin) && state.profiles().getFirst().slim());
            clickButton(context, "Close");
            waitForClose(context, world);
            open(world, pos);
            waitFor(context, state -> state.game() != null && state.game().actor() == ColorRelay.HUMAN);
            clickButton(context, "Sit");
            waitFor(context, RelayNetwork.State::seated);
            checkSeatedRotation(context);
            context.takeScreenshot("relay-seated-profile-next");
            clickButton(context, "Close");
            waitForClose(context, world);
            context.waitFor(client -> client.player != null && client.player.isPassenger());
            for (var camera : List.of(net.minecraft.client.CameraType.THIRD_PERSON_FRONT,
                    net.minecraft.client.CameraType.THIRD_PERSON_BACK,
                    net.minecraft.client.CameraType.FIRST_PERSON)) {
                context.runOnClient(client -> client.options.setCameraType(camera));
                context.waitTicks(3);
                checkSeatedRotation(context);
                // Frame the seated avatar from the side so the table does not obscure the legs.
                context.runOnClient(client -> {
                    var player = client.player;
                    player.setYRot(player.getVehicle().getYRot() + 70.0F);
                });
                context.waitTicks(3);
                context.takeScreenshot("relay-rider-" + camera.name().toLowerCase(java.util.Locale.ROOT));
            }
            context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
            open(world, pos);
            waitFor(context, RelayNetwork.State::seated);
            clickButton(context, "Stand");
            waitFor(context, state -> !state.seated());
            clickButton(context, "Sit");
            waitFor(context, RelayNetwork.State::seated);
            clickButton(context, "Close");
            waitForClose(context, world);
            context.getInput().holdKeyFor(GLFW.GLFW_KEY_LEFT_SHIFT, 4);
            context.waitFor(client -> client.player != null && !client.player.isPassenger());
            open(world, pos);
            waitFor(context, state -> state.game() != null && !state.seated());
            clickButton(context, "Setup");
            clickButton(context, "Continue");
            clickButton(context, "Close");
            waitForClose(context, world);
            captureRelayChairs(context, world, pos);
            verifyPokerSeesRelayImport(context, world);

            world.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                RelayFixtures.installRelay(player.level(), pos, player.getUUID());
            });
            open(world, pos);
            waitFor(context, state -> state.game() != null && state.game().hand().size() == 3);
            clickCard(context, 0);
            clickButton(context, "Play");
            waitFor(context, state -> state.game().top().equals(number(BLUE, 5)) && state.game().active() == BLUE);
            context.takeScreenshot("relay-changed-color");
            waitFor(context, state -> state.game().actor() == 0 && state.game().phase() == PLAY);
            context.runOnClient(client -> client.options.guiScale().set(1));
            context.getInput().resizeWindow(960, 600);
            clickButton(context, "Music");
            context.takeScreenshot("music-panel-relay-wide");
            context.runOnClient(client -> client.options.guiScale().set(2));
            context.getInput().resizeWindow(640, 480);
            context.waitTicks(3);
            context.takeScreenshot("music-panel-relay-compact");
            world.getServer().runOnServer(server -> RelayFixtures.playFirstCard(server.getPlayerList().getPlayers().getFirst()));
            waitFor(context, state -> state.game().phase() == REACTION && state.game().prompt() != null);
            context.runOnClient(client -> {
                if (((RelayScreen) client.screen).musicOpen()) throw new AssertionError("Music concealed a new LAST CARD prompt");
            });
            var prompt = context.computeOnClient(client -> ((RelayScreen) client.screen).getMenu().state().game().prompt());
            clickButton(context, "Close and pause");
            waitForClose(context, world);
            context.waitTicks(8);
            context.runOnClient(client -> client.options.guiScale().set(2));
            open(world, pos);
            waitFor(context, state -> state.game().phase() == REACTION && state.game().prompt() != null
                    && state.game().prompt().id().equals(prompt.id())
                    && state.game().prompt().position() == prompt.position());
            context.takeScreenshot("relay-last-card-resumed");
            pressKeyWithModifiers(context, GLFW.GLFW_MOD_CAPS_LOCK, GLFW.GLFW_KEY_L, GLFW.GLFW_KEY_L);
            waitFor(context, state -> state.game().message().contains("called LAST CARD"));
            waitFor(context, state -> state.game().phase() == REACTION && state.game().prompt() == null
                    && state.game().penalty() == 4);
            context.takeScreenshot("relay-catch-stack");
            clickButton(context, "CATCH!");
            waitFor(context, state -> state.game().round().notice() != null && state.game().round().notice().drawn() == 2
                    && state.game().message().contains("caught Mica") && state.game().counts().get(1) == 3);
            context.takeScreenshot("relay-catch-notice");
            clickButton(context, "Take stack");
            waitFor(context, state -> state.game().hand().size() == 5 && state.game().penalty() == 0);
            clickButton(context, "Close");
            waitForClose(context, world);

            world.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                RelayFixtures.installFinish(player.level(), pos, player.getUUID());
            });
            open(world, pos);
            waitFor(context, state -> state.game() != null && state.game().penalty() == 4);
            clickCard(context, 0);
            clickButton(context, "Play");
            waitFor(context, state -> state.game().phase() == COLOR);
            clickButton(context, "Cancel");
            waitFor(context, state -> state.game().phase() == PLAY && state.game().hand().size() == 1);
            pressKey(context, GLFW.GLFW_KEY_S);
            activateWithKeyboard(context, "Play");
            activateWithKeyboard(context, "Red");
            waitFor(context, state -> state.game().phase() == FINISHED && state.game().winner() == 0
                    && state.game().counts().equals(List.of(0, 9)) && state.game().active() == RED);
            context.takeScreenshot("relay-win");
            clickButton(context, "Deal again");
            waitFor(context, state -> state.game().hand().size() == 7 && state.game().phase() != FINISHED);
            clickButton(context, "Close");
            waitForClose(context, world);

            world.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                RelayFixtures.installDealtRound(player.level(), pos, player.getUUID());
            });
            open(world, pos);
            playFullRound(context);
            clickButton(context, "Close");
            waitForClose(context, world);

            world.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                RelayFixtures.installDrawnBatch(player.level(), pos, player.getUUID());
            });
            open(world, pos);
            waitFor(context, state -> state.game() != null && state.game().phase() == ColorRelay.Phase.DRAWN);
            pressKey(context, GLFW.GLFW_KEY_RIGHT);
            pressKey(context, GLFW.GLFW_KEY_S);
            context.takeScreenshot("relay-drawn-batch-pile-counts");
            activateWithKeyboard(context, "Play");
            waitFor(context, state -> state.game().top().equals(number(BLUE, 5))
                    && state.game().discardCount() == 3 && state.game().stockCount() == 101);
            clickButton(context, "Close");
            waitForClose(context, world);

            world.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                RelayFixtures.installScrollableHand(player.level(), pos, player.getUUID());
            });
            open(world, pos);
            waitFor(context, state -> state.game() != null && state.game().hand().size() == 10);
            int[] rightKeys = new int[10];
            java.util.Arrays.fill(rightKeys, GLFW.GLFW_KEY_RIGHT);
            pressKey(context, rightKeys);
            pressKey(context, GLFW.GLFW_KEY_S);
            context.takeScreenshot("relay-keyboard-scrolled-selection");
            activateWithKeyboard(context, "Play");
            waitFor(context, state -> state.game().top().equals(number(RED, 7)));
            clickButton(context, "Close");
            waitForClose(context, world);

            world.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                RelayFixtures.installBatch(player.level(), pos, player.getUUID());
            });
            open(world, pos);
            waitFor(context, state -> state.game() != null && state.game().hand().size() == 4);
            pressKeyWithModifiers(context, GLFW.GLFW_MOD_CAPS_LOCK | GLFW.GLFW_MOD_NUM_LOCK,
                    GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_S);
            activateWithKeyboard(context, "Auto-sort OFF");
            pressKey(context, GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_S,
                    GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_S);
            context.takeScreenshot("relay-batch-sorted");
            activateWithKeyboard(context, "Play");
            waitFor(context, state -> state.game().phase() == REACTION && state.game().hand().size() == 1
                    && state.game().top().equals(number(GREEN, 5)) && state.game().active() == GREEN);
            clickButton(context, "Close and pause");
            waitForClose(context, world);
            open(world, pos);
            clickButton(context, "Auto-sort ON");
            clickPrompt(context);
            waitFor(context, state -> state.game().message().contains("called LAST CARD"));
            context.waitTicks(6);
            waitFor(context, state -> state.game().phase() != REACTION);
            clickButton(context, "Music");
            clickButton(context, "CATCH!");
            context.runOnClient(client -> {
                if (((RelayScreen) client.screen).musicOpen()) throw new AssertionError("CATCH did not return to the table");
            });
            waitFor(context, state -> state.game().round().notice() != null
                    && state.game().round().notice().outcome() == ColorRelay.CallOutcome.FALSE_CATCH
                    && state.game().round().notice().drawn() == 2 && state.game().hand().size() == 3);
            context.takeScreenshot("relay-false-catch");
            context.runOnClient(client -> {
                var control = button(client.screen, "CATCH!");
                var repeated = new MouseButtonEvent(control.getX() + control.getWidth() / 2.0,
                        control.getY() + control.getHeight() / 2.0, new MouseButtonInfo(GLFW.GLFW_MOUSE_BUTTON_LEFT, 0));
                client.screen.mouseClicked(repeated, true);
                client.screen.mouseReleased(repeated);
            });
            context.waitTicks(4);
            context.runOnClient(client -> {
                var state = ((RelayScreen) client.screen).getMenu().state();
                if (state.game().hand().size() != 3) throw new AssertionError("Double-click charged a second false catch");
            });
            clickButton(context, "Close");
            waitForClose(context, world);
            world.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                RelayFixtures.installRanking(player.level(), pos, player.getUUID());
            });
            open(world, pos);
            waitFor(context, state -> state.game() != null && state.mode() == ColorRelay.Mode.RANKING);
            clickCard(context, 0);
            clickButton(context, "Play");
            waitFor(context, state -> state.game().phase() != FINISHED
                    && state.game().round().standings().equals(List.of(0)));
            context.takeScreenshot("relay-ranking-spectator");
            waitFor(context, state -> state.game().phase() == FINISHED
                    && state.game().round().standings().equals(List.of(0, 1, 2)));
            context.takeScreenshot("relay-ranking-standings");
            verifyLongNameFeedback(context, world, pos);
        }
    }

    /** The banner keeps its fixed wording and fits the narrow layout even when the names are shortened. */
    private static void assertHeadlineFits(ClientGameTestContext context, String wording) {
        context.runOnClient(client -> {
            var screen = (RelayScreen) client.screen;
            String headline = screen.catchHeadline(screen.getMenu().state().game().round().notice());
            if (!headline.contains(wording) || client.font.width(headline) > screen.bannerTextWidth()) {
                throw new AssertionError("Catch headline does not fit the banner: " + headline + " ("
                        + client.font.width(headline) + " > " + screen.bannerTextWidth() + ")");
            }
        });
    }

    /** The narrowest supported layout (312 wide) with the longest valid bot names and overlapping feedback. */
    private static void verifyLongNameFeedback(ClientGameTestContext context, TestSingleplayerContext world, BlockPos pos) {
        context.runOnClient(client -> client.screen.onClose());
        waitForClose(context, world);
        context.runOnClient(client -> client.options.guiScale().set(2));
        context.getInput().resizeWindow(640, 480);
        context.waitTicks(3);
        world.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            RelayFixtures.installLongNameReaction(player.level(), pos, player.getUUID());
        });
        open(world, pos);
        // A bot's own LAST CARD prompt is private to the server, so the player sees the reaction phase and CATCH!.
        waitFor(context, state -> state.game() != null && state.game().phase() == ColorRelay.Phase.REACTION
                && state.game().prompt() == null && state.game().round().notice() != null);
        context.waitTicks(3);
        context.takeScreenshot("relay-long-names-reaction-narrow");
        assertHeadlineFits(context, " caught ");
        context.runOnClient(client -> client.screen.onClose());
        waitForClose(context, world);
        world.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            RelayFixtures.installLongNamePenalty(player.level(), pos, player.getUUID());
        });
        open(world, pos);
        waitFor(context, state -> state.game() != null && state.game().penalty() == 2 && state.game().actor() == 1
                && state.game().round().notice() != null);
        context.waitTicks(3);
        context.takeScreenshot("relay-long-names-penalty-narrow");
        assertHeadlineFits(context, " draws 2 cards.");
        context.runOnClient(client -> {
            var screen = (RelayScreen) client.screen;
            String respond = screen.mustRespond(screen.getMenu().state().game());
            if (!respond.endsWith("… must respond") || client.font.width(respond) > screen.bayTextWidth()) {
                throw new AssertionError("Stack prompt does not fit the activity bay: " + respond);
            }
        });
        context.runOnClient(client -> client.screen.onClose());
        waitForClose(context, world);
        context.getInput().resizeWindow(854, 480);
    }

    private static void testCreativeBreakConfirmation(ClientGameTestContext context, TestSingleplayerContext world, BlockPos pos) {
        var originalMode = world.getServer().computeOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            RelayFixtures.installRelay(player.level(), pos, player.getUUID());
            var mode = player.gameMode.getGameModeForPlayer();
            player.setGameMode(GameType.CREATIVE);
            return mode;
        });
        context.waitFor(client -> client.player.getAbilities().instabuild);

        attackTable(context, pos);
        context.takeScreenshot("relay-creative-break-confirmation");
        context.runOnClient(client -> client.screen.keyPressed(new KeyEvent(GLFW.GLFW_KEY_ESCAPE, 0, 0)));
        context.waitFor(client -> client.screen == null && client.level.getBlockState(pos).is(ModBlocks.RELAY_TABLE));
        attackTable(context, pos);
        clickDialogButton(context, "Keep table");
        context.waitFor(client -> client.screen == null && client.level.getBlockState(pos).is(ModBlocks.RELAY_TABLE));

        open(world, pos);
        waitFor(context, state -> state.game() != null && state.game().hand().size() == 3);
        clickButton(context, "Close");
        waitForClose(context, world);
        attackTable(context, pos);
        clickDialogButton(context, "Break table");
        context.waitFor(client -> client.screen == null && client.level.isEmptyBlock(pos));
        world.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            var level = player.level();
            if (!level.isEmptyBlock(pos)) throw new AssertionError("Confirmation did not break the table on the server");
            level.setBlockAndUpdate(pos, ModBlocks.RELAY_TABLE.defaultBlockState());
            player.setGameMode(originalMode);
        });
        open(world, pos);
        waitFor(context, state -> state.game() == null);
        clickButton(context, "Close");
        waitForClose(context, world);
    }

    private static void attackTable(ClientGameTestContext context, BlockPos pos) {
        context.runOnClient(client -> client.gameMode.startDestroyBlock(pos, Direction.SOUTH));
        context.waitFor(client -> client.screen instanceof ConfirmScreen
                && client.screen.getTitle().getString().equals("Break this Color Relay Table?"));
    }

    private static void clickDialogButton(ClientGameTestContext context, String name) {
        context.runOnClient(client -> {
            var control = button(client.screen, name);
            if (control == null) throw new AssertionError("Confirmation dialog is missing " + name);
            click(client.screen, control.getX() + control.getWidth() / 2.0, control.getY() + control.getHeight() / 2.0);
        });
    }

    private static void verifyLibraryAfterRestart(ClientGameTestContext context) {
        Path instance = context.computeOnClient(client -> client.gameDirectory.toPath());
        String expected;
        try {
            byte[] bytes = Files.readAllBytes(instance.resolve("relay-cross-game.png"));
            expected = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (IOException | java.security.NoSuchAlgorithmException error) {
            throw new AssertionError("Run the standard client suite first and retain its game directory", error);
        }
        context.runOnClient(SkinLibrary::refresh);
        context.waitFor(client -> SkinLibrary.find(expected) != null);
        context.runOnClient(client -> {
            var restored = SkinLibrary.appearance(client, expected, true);
            if (restored.equals(SkinLibrary.STEVE) || !restored.slim()) {
                throw new AssertionError("The reloaded skin did not render after restarting Minecraft");
            }
            if (!SkinLibrary.appearance(client, "f".repeat(64), true).equals(SkinLibrary.STEVE)) {
                throw new AssertionError("Missing skin did not use the shared fallback");
            }
        });
    }

    private static String importSharedSkin(ClientGameTestContext context) {
        Path instance = context.computeOnClient(client -> client.gameDirectory.toPath());
        Path png = instance.resolve("relay-cross-game.png");
        try {
            var image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) image.setRGB(x, y, 0xfff87b15);
            if (!ImageIO.write(image, "PNG", png.toFile())) throw new IOException("PNG writer not available");
        } catch (IOException error) {
            throw new AssertionError(error);
        }
        context.waitFor(client -> SkinLibrary.catalog().skins().stream().anyMatch(s -> s.label().contains("gametest-lime")));
        context.waitFor(client -> client.screen.children().stream().filter(child -> child instanceof EditBox edit
                && edit.getMessage().getString().matches("Bot [1-3] name")).count() == 3);
        context.takeScreenshot("relay-bot-rows");
        verifyBotNameInput(context);
        clickButton(context, "Choose skin...");
        setField(context, "Search names or tags", "gametest-lime");
        context.waitFor(client -> client.screen.children().stream().anyMatch(child ->
                child instanceof Button button && button.getMessage().getString().contains("gametest-lime")));
        context.waitFor(client -> client.screen.children().stream().filter(child ->
                child instanceof PokerSkinActionButton action && action.visible).count() == 2);
        context.takeScreenshot("relay-skin-library");
        io.github.rnpmat08.minigames.client.poker.SkinPickerFixture.select(null, () -> clickButton(context, "Import PNG..."));
        io.github.rnpmat08.minigames.client.poker.SkinPickerFixture.select(png, () -> clickButton(context, "Import PNG..."));
        context.waitFor(client -> SkinLibrary.catalog().skins().stream().anyMatch(s -> s.label().contains("relay-cross-game")));
        var key = context.computeOnClient(client -> SkinLibrary.catalog().skins().stream()
                .filter(s -> s.label().contains("relay-cross-game")).findFirst().orElseThrow().key());
        io.github.rnpmat08.minigames.client.poker.SkinPickerFixture.select(png, () -> clickButton(context, "Import PNG..."));
        context.waitFor(client -> !SkinLibrary.importing());
        try (var files = Files.list(instance.resolve(PokerSkinFiles.FOLDER))) {
            if (files.filter(file -> file.getFileName().toString().contains("relay-cross-game")).count() != 1) {
                throw new AssertionError("Duplicate skin file written");
            }
        } catch (IOException error) {
            throw new AssertionError(error);
        }
        if (PokerSkinFiles.scan(instance).skins().stream().noneMatch(s -> s.key().equals(key))) {
            throw new AssertionError("Fresh disk scan lost the imported skin");
        }
        context.waitFor(client -> client.screen.children().stream().anyMatch(child -> child instanceof Button selected
                && selected.visible && selected.active && selected.getMessage().getString().startsWith("> ")));
        context.takeScreenshot("relay-profile-preview");
        String selectedLabel = context.computeOnClient(client -> client.screen.children().stream()
                .filter(child -> child instanceof Button row && row.visible && row.active && row.getMessage().getString().startsWith("> "))
                .map(child -> ((Button) child).getMessage().getString()).findFirst().orElseThrow());
        clickButton(context, selectedLabel);
        setField(context, "Bot 1 name", "");
        context.takeScreenshot("relay-skin-derived-name-hint");
        setField(context, "Bot 1 name", "Cinder");
        clickButton(context, "Classic");
        clickButton(context, "Apply profiles");
        waitFor(context, state -> state.profiles().size() == 3
                && state.profiles().getFirst().skin().equals(key));
        setField(context, "Bot 1 name", "Cancelled");
        clickButton(context, "Steve");
        clickButton(context, "Revert");
        waitFor(context, state -> state.profiles().getFirst().name().equals("Cinder")
                && state.profiles().getFirst().skin().equals(key));
        return key;
    }

    private static void verifyBotNameInput(ClientGameTestContext context) {
        context.runOnClient(client -> {
            var screen = (RelayScreen) client.screen;
            var field = screen.children().stream().filter(child -> child instanceof EditBox edit
                    && edit.getMessage().getString().equals("Bot 1 name")).map(child -> (EditBox) child)
                    .findFirst().orElseThrow();
            screen.setFocused(field);
            field.setFocused(true);
            field.setValue("");
            var mapping = client.options.keyInventory;
            var previous = InputConstants.getKey(mapping.saveString());
            String clipboard = client.keyboardHandler.getClipboard();
            try {
                for (int letter : new int[]{GLFW.GLFW_KEY_E, GLFW.GLFW_KEY_R}) {
                    mapping.setKey(InputConstants.Type.KEYSYM.getOrCreate(letter));
                    if (!screen.keyPressed(new KeyEvent(letter, 0, GLFW.GLFW_MOD_SHIFT))
                            || !screen.charTyped(new CharacterEvent(letter)) || client.screen != screen) {
                        throw new AssertionError("Focused text lost input to the inventory binding");
                    }
                }
                screen.keyPressed(new KeyEvent(GLFW.GLFW_KEY_LEFT, 0, 0));
                screen.keyPressed(new KeyEvent(GLFW.GLFW_KEY_BACKSPACE, 0, 0));
                if (!field.getValue().equals("R")) throw new AssertionError("Cursor and deletion were not routed to the name");
                screen.keyPressed(new KeyEvent(GLFW.GLFW_KEY_A, 0, GLFW.GLFW_MOD_CONTROL));
                screen.charTyped(new CharacterEvent('C'));
                if (!field.getValue().equals("C")) throw new AssertionError("Select-all did not replace the name");
                screen.keyPressed(new KeyEvent(GLFW.GLFW_KEY_A, 0, GLFW.GLFW_MOD_CONTROL));
                client.keyboardHandler.setClipboard("Cinder");
                if (client.keyboardHandler.getClipboard().equals("Cinder")) {
                    screen.keyPressed(new KeyEvent(GLFW.GLFW_KEY_V, 0, GLFW.GLFW_MOD_CONTROL));
                    if (!field.getValue().equals("Cinder")) throw new AssertionError("Paste failed");
                } else {
                    field.setValue("Cinder");
                }
            } finally {
                mapping.setKey(previous);
                client.keyboardHandler.setClipboard(clipboard);
            }
        });
    }

    private static void verifyPokerSeesRelayImport(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            var level = player.level();
            var pos = player.blockPosition().west(2);
            var poker = ModBlocks.POKER_TABLE;
            var state = poker.defaultBlockState();
            level.setBlockAndUpdate(pos, state);
            poker.setPlacedBy(level, pos, state, player, new net.minecraft.world.item.ItemStack(poker));
            state.useWithoutItem(level, player, new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
        });
        context.waitForScreen(PokerScreen.class);
        context.runOnClient(client -> {
            for (String label : List.of("Bots: 1", "Bots: 2")) {
                var count = button(client.screen, label);
                click(client.screen, count.getX() + count.getWidth() / 2.0, count.getY() + count.getHeight() / 2.0);
            }
        });
        context.takeScreenshot("poker-setup-parity");
        context.waitFor(client -> button(client.screen, "Choose skin...") != null);
        context.runOnClient(client -> {
            var button = button(client.screen, "Choose skin...");
            click(client.screen, button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0);
        });
        setField(context, "Search names or tags", "relay-cross-game");
        context.waitFor(client -> client.screen.children().stream().anyMatch(child ->
                child instanceof Button button && button.visible && button.getMessage().getString().contains("relay-cross-game")));
        context.takeScreenshot("poker-shared-relay-skin");
        setField(context, "Search names or tags", "gametest-lime");
        context.takeScreenshot("poker-skin-library-parity");
        context.runOnClient(client -> client.screen.onClose());
        context.waitFor(client -> client.screen == null);
        for (int i = 0; world.getServer().computeOnServer(server ->
                server.getPlayerList().getPlayers().getFirst().containerMenu
                        instanceof io.github.rnpmat08.minigames.menu.PokerMenu); i++) {
            if (i == 40) throw new AssertionError("Server did not close Poker before returning to Color Relay");
            context.waitTick();
        }
    }

    private static void captureRelayChairs(ClientGameTestContext context, TestSingleplayerContext world, BlockPos pos) {
        var original = world.getServer().computeOnServer(server -> server.getPlayerList().getPlayers().getFirst().position());
        for (var side : List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST)) {
            world.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                var center = Vec3.atCenterOf(pos);
                player.connection.teleport(center.x + side.getStepX() * 5.5, center.y + 2.5,
                        center.z + side.getStepZ() * 5.5, side.getOpposite().toYRot(), 32);
            });
            context.waitTicks(14);
            context.takeScreenshot("relay-custom-seated-bots-" + side.getName());
        }
        world.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            player.connection.teleport(original.x, original.y, original.z, 180, 0);
        });
        context.waitTicks(4);
    }

    private static void setField(ClientGameTestContext context, String hint, String value) {
        context.runOnClient(client -> client.screen.children().stream()
                .filter(child -> child instanceof EditBox field && field.visible && field.getMessage().getString().equals(hint))
                .map(child -> (EditBox) child).findFirst().orElseThrow().setValue(value));
    }

    private static void playFullRound(ClientGameTestContext context) {
        for (int action = 0; action < 80; action++) {
            waitFor(context, state -> state.game() != null && (state.game().phase() == FINISHED
                    || state.game().prompt() != null || (state.game().phase() != REACTION && state.game().actor() == 0)));
            var state = context.computeOnClient(client -> ((RelayScreen) client.screen).getMenu().state());
            var game = state.game();
            if (game.phase() == FINISHED) {
                if (game.winner() < 0 || game.counts().get(game.winner()) != 0) {
                    throw new AssertionError("Unexpected winning state in the seven-card deal: " + game.counts());
                }
                context.takeScreenshot("relay-full-round");
                return;
            }
            if (game.phase() == REACTION) {
                clickPrompt(context);
            } else if (game.phase() == COLOR) {
                clickButton(context, "Red");
            } else if (game.phase() == DRAWN) {
                clickButton(context, game.legal().isEmpty() ? "Pass" : "Play");
            } else if (!game.legal().isEmpty()) {
                selectHandIndex(context, game.legal().getFirst());
                context.runOnClient(client -> {
                    if (button(client.screen, "Play") == null) {
                        var current = ((RelayScreen) client.screen).getMenu().state();
                        throw new AssertionError("Cannot play hand index " + game.legal().getFirst()
                                + " from revision " + state.revision() + ". Current state: " + current.game()
                                + ". Sorted: " + (button(client.screen, "Auto-sort ON") != null));
                    }
                });
                clickButton(context, "Play");
            } else {
                clickButton(context, game.penalty() > 0 ? "Take stack" : "Draw");
            }
            waitFor(context, next -> next.revision() > state.revision());
        }
        throw new AssertionError("The seven-card Color Relay deal did not finish");
    }

    private static void selectHandIndex(ClientGameTestContext context, int index) {
        while (context.computeOnClient(client -> button((RelayScreen) client.screen, "<") != null)) clickButton(context, "<");
        int capacity = context.computeOnClient(client -> layout((RelayScreen) client.screen).handCapacity());
        int offset = Math.max(0, index - capacity + 1);
        for (int i = 0; i < offset; i++) {
            context.runOnClient(client -> {
                var screen = (RelayScreen) client.screen;
                var handLayout = layout(screen);
                double handY = (screen.height - handLayout.height()) / 2.0 + handLayout.y(159);
                if (!screen.mouseScrolled(screen.width / 2.0, handY, 0, -1)) {
                    throw new AssertionError("Mouse wheel did not scroll the hand");
                }
            });
        }
        clickCard(context, index - offset);
    }

    private static void checkSeatedRotation(ClientGameTestContext context) {
    context.runOnClient(client -> {
        var player = client.player;
        var dispatcher = client.getEntityRenderDispatcher();
        float yaw = player.getYRot();
        float head = player.getYHeadRot();
        float oldHead = player.yHeadRotO;
        float oldYaw = player.yRotO;
        float chairYaw = player.getVehicle().getYRot();
        if (Math.abs(chairYaw) != 180.0F) throw new AssertionError("Owner chair must face north into the table");
        try {
            player.setYRot(chairYaw);
            player.turn(270.0 / 0.15, 0);
            if (Math.abs(player.getYRot() - chairYaw - 270.0F) > 0.01F) {
                throw new AssertionError("Riding carrier constrained camera input");
            }
            for (float offset : new float[] {0, 45, 90, 135, 179, 181, 225, 270, 315, 360,
                    0, -45, -90, -135, -179, -181, -225, -270, -315, -360, 170, -170}) {
                float lookYaw = chairYaw + offset;
                player.setYRot(lookYaw);
                player.setYHeadRot(lookYaw);
                player.yHeadRotO = lookYaw;
                var state = (net.minecraft.client.renderer.entity.state.AvatarRenderState)
                        dispatcher.extractEntity(player, 1.0F);
                if (state.bodyRot != chairYaw || Math.abs(state.yRot) > 75.0F
                        || player.getYRot() != lookYaw) {
                    throw new AssertionError("Seated pose changed chair alignment or camera yaw");
                }
                if (Math.abs(offset) >= 179 && Math.abs(offset) <= 181 && Math.abs(state.yRot) > 2) {
                    throw new AssertionError("Seated head snapped across the rear angle");
                }
            }
        } finally {
            player.setYRot(yaw);
            player.setYHeadRot(head);
            player.yHeadRotO = oldHead;
            player.yRotO = oldYaw;
        }
    });
    }

    private static void open(TestSingleplayerContext world, BlockPos pos) {
        world.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            var level = player.level();
            var table = level.getBlockState(pos);
            if (!table.is(ModBlocks.RELAY_TABLE)) throw new AssertionError("Color Relay table is missing at " + pos);
            table.useWithoutItem(level, player,
                    new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
            if (!(player.containerMenu instanceof RelayMenu)) throw new AssertionError("Server did not open Color Relay");
        });
    }

    private static void waitForClose(ClientGameTestContext context, TestSingleplayerContext world) {
        context.waitFor(client -> client.screen == null);
        for (int i = 0; world.getServer().computeOnServer(server ->
                server.getPlayerList().getPlayers().getFirst().containerMenu instanceof RelayMenu); i++) {
            if (i == 40) throw new AssertionError("Server did not close the Color Relay table");
            context.waitTick();
        }
    }

    private static void waitFor(ClientGameTestContext context, Predicate<RelayNetwork.State> predicate) {
        context.waitFor(client -> client.screen instanceof RelayScreen screen
                && screen.getMenu().state() != null && predicate.test(screen.getMenu().state()));
    }

    private static void clickButton(ClientGameTestContext context, String text) {
        context.waitTicks(2);
        context.waitFor(client -> client.screen instanceof RelayScreen screen && button(screen, text) != null);
        context.runOnClient(client -> {
            var screen = (RelayScreen) client.screen;
            var button = button(screen, text);
            if (button == null) throw new AssertionError("Button disappeared: " + text);
            click(screen, button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0);
        });
    }

    private static Button button(Screen screen, String text) {
        for (var child : screen.children()) {
            if (child instanceof Button button && button.active && button.visible && button.getMessage().getString().equals(text)) {
                return button;
            }
        }
        return null;
    }

    private static void pressKey(ClientGameTestContext context, int... keys) {
        pressKeyWithModifiers(context, 0, keys);
    }

    private static void pressKeyWithModifiers(ClientGameTestContext context, int modifiers, int... keys) {
        context.runOnClient(client -> {
            for (int key : keys) {
                var event = new KeyEvent(key, 0, modifiers);
                if (!client.screen.keyPressed(event)) throw new AssertionError("Unhandled key " + key);
                client.screen.keyReleased(event);
            }
        });
    }

    private static void activateWithKeyboard(ClientGameTestContext context, String text) {
        context.waitFor(client -> client.screen instanceof RelayScreen && button(client.screen, text) != null);
        context.runOnClient(client -> {
            var screen = client.screen;
            var target = button(screen, text);
            for (int i = 0; i < screen.children().size() && screen.getFocused() != target; i++) {
                screen.keyPressed(new KeyEvent(GLFW.GLFW_KEY_TAB, 0, 0));
            }
            if (screen.getFocused() != target || !screen.keyPressed(new KeyEvent(GLFW.GLFW_KEY_ENTER, 0, 0))) {
                throw new AssertionError("Cannot activate with keyboard: " + text);
            }
        });
    }

    private static void clickCard(ClientGameTestContext context, int index) {
        context.waitTicks(2);
        context.runOnClient(client -> {
            var screen = (RelayScreen) client.screen;
            var layout = layout(screen);
            int centeredX = (screen.width - layout.width()) / 2;
            int centeredY = (screen.height - layout.height()) / 2;
            int visible = Math.min(layout.handCapacity(), screen.getMenu().state().game().hand().size());
            click(screen, centeredX + layout.firstCardX(visible) + index * RelayLayout.CARD_STEP + RelayLayout.CARD_WIDTH / 2.0,
                    centeredY + layout.y(159));
        });
    }

    private static void clickPrompt(ClientGameTestContext context) {
        context.waitTicks(2);
        context.runOnClient(client -> {
            var screen = (RelayScreen) client.screen;
            var layout = layout(screen);
            ColorRelay.Prompt prompt = screen.getMenu().state().game().prompt();
            var button = layout.prompt(prompt.position());
            click(screen, (screen.width - layout.width()) / 2 + button.x() + button.width() / 2.0,
                    (screen.height - layout.height()) / 2 + button.y() + button.height() / 2.0);
        });
    }

    private static RelayLayout layout(RelayScreen screen) {
        return new RelayLayout(Math.min(336, screen.width - 8), Math.min(216, screen.height - 8));
    }

    private static void click(Screen screen, double x, double y) {
        var event = new MouseButtonEvent(x, y, new MouseButtonInfo(GLFW.GLFW_MOUSE_BUTTON_LEFT, 0));
        if (!screen.mouseClicked(event, false)) throw new AssertionError("No control at " + x + ", " + y);
        screen.mouseReleased(event);
    }
}
