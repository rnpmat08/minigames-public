package io.github.rnpmat08.minigames.gametest;

import io.github.rnpmat08.minigames.block.ModBlocks;
import io.github.rnpmat08.minigames.block.PokerTableBlock;
import io.github.rnpmat08.minigames.game.RockPaperScissors;
import io.github.rnpmat08.minigames.game.poker.Holdem;
import io.github.rnpmat08.minigames.game.poker.PokerIdentity;
import io.github.rnpmat08.minigames.game.poker.PokerSession;
import io.github.rnpmat08.minigames.menu.GameTableMenu;
import io.github.rnpmat08.minigames.menu.PokerGuiFixtures;
import io.github.rnpmat08.minigames.menu.PokerMenu;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.game.ClientboundContainerSetDataPacket;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerSynchronizer;
import net.minecraft.world.inventory.RemoteSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public final class PokerTableGameTest {
    private static final BlockPos ANCHOR = new BlockPos(3, 2, 3);

    @GameTest
    public void placesInFourDirectionsAndRejectsAnObstructedHalf(GameTestHelper test) {
        ServerPlayer player = createPlayer(test);
        try {
            BlockPos anchor = test.absolutePos(ANCHOR);
            for (Direction facing : Direction.Plane.HORIZONTAL) {
                BlockPos farHalf = anchor.relative(facing);
                test.getLevel().setBlockAndUpdate(farHalf, Blocks.STONE.defaultBlockState());
                test.assertFalse(place(player, anchor, facing).consumesAction(), "Placement accepted an obstructed half");
                test.assertTrue(test.getLevel().isEmptyBlock(anchor), "Rejected placement left a table half");
                test.assertTrue(test.getLevel().getBlockState(farHalf).is(Blocks.STONE), "Placement replaced stone");
                test.getLevel().removeBlock(farHalf, false);

                test.assertTrue(place(player, anchor, facing).consumesAction(), "Table placement failed");
                test.assertTrue(ModBlocks.POKER_TABLE.isComplete(test.getLevel(), anchor), "Table is missing a matching half");
                test.assertValueEqual(test.getLevel().getBlockState(anchor).getValue(HorizontalDirectionalBlock.FACING),
                        facing, "Placement facing");
                test.assertTrue(test.getLevel().getBlockState(farHalf).getValue(PokerTableBlock.FAR_HALF),
                        "Far block is not marked as the second half");
                test.getLevel().removeBlock(anchor, false);
                test.assertTrue(test.getLevel().isEmptyBlock(farHalf), "Far half remained after removing the anchor");
            }
            test.succeed();
        } finally {
            test.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    @GameTest
    public void playsThroughTheMenuAndClearsTheSessionOnBreak(GameTestHelper test) {
        verifyPacketCodecs();
        var player = PokerBreakTestPlayer.join(test.getLevel());
        player.setGameMode(GameType.CREATIVE);
        player.snapTo(Vec3.atBottomCenterOf(test.absolutePos(ANCHOR.south(2))), 180, 0);
        try {
            BlockPos anchor = test.absolutePos(ANCHOR);
            BlockPos farHalf = ANCHOR.north();
            test.assertTrue(place(player, anchor, Direction.NORTH).consumesAction(), "Table placement failed");
            PokerMenu menu = open(test, player, ANCHOR);
            test.assertValueEqual(menu.value(PokerMenu.COUNT), 0, "New table's seat count");
            PokerMenu clientView = new PokerMenu(menu.containerId, player.getInventory());
            clientView.setData(PokerMenu.POT * 2, 40);
            test.assertValueEqual(clientView.value(PokerMenu.POT), 0, "Partial update should stay hidden");
            clientView.setData(PokerMenu.REVISION * 2, 1);
            test.assertValueEqual(clientView.value(PokerMenu.POT), 40, "Revision commits pending data");
            menu.setSynchronizer(new ClientDataBridge(clientView));
            test.assertValueEqual(clientView.value(PokerMenu.POT), 0, "Initial full update replaces pending data");

            click(player, menu, clientView.command(PokerMenu.START, 99));
            test.assertValueEqual(menu.value(PokerMenu.ERROR), PokerMenu.Rejection.SETUP.ordinal(), "Invalid starting chips");
            test.assertValueEqual(menu.value(PokerMenu.COUNT), 0, "Rejected setup did not start a game");

            // Both ends use Minecraft's container packet codecs, including signed short data values.
            int start = clientView.command(PokerMenu.START, 100_000);
            click(player, menu, start);
            test.assertValueEqual(clientView.value(PokerMenu.COUNT), 2, "Heads-up seat count on client");
            test.assertValueEqual(clientView.value(PokerMenu.POT), 30, "Posted blinds on client");
            test.assertValueEqual(clientView.value(PokerMenu.SEATS), 99_990, "Human stack on client");
            test.assertValueEqual(clientView.value(PokerMenu.ACTOR), 0, "Acting seat on client");
            int firstCard = clientView.value(PokerMenu.HOLE);
            test.assertTrue(firstCard > 0 && clientView.value(PokerMenu.HOLE + 1) > 0, "Human cards are missing");
            test.assertValueEqual(clientView.value(PokerMenu.SEATS + PokerMenu.SEAT_SIZE + 5), 0, "Hidden bot card");
            assertNoActions(test, clientView, "Blinds are not actions");

            click(player, menu, clientView.command(PokerMenu.ACTION + Holdem.Action.RAISE.ordinal(), 39));
            test.assertValueEqual(menu.value(PokerMenu.ERROR), PokerMenu.Rejection.ACTION.ordinal(), "Under-minimum raise");
            test.assertValueEqual(menu.value(PokerMenu.POT), 30, "Rejected wager did not alter the pot");
            assertNoActions(test, clientView, "Rejected wager");

            click(player, menu, start);
            test.assertValueEqual(menu.value(PokerMenu.ERROR), PokerMenu.Rejection.STALE.ordinal(), "Stale command rejection");
            test.assertValueEqual(menu.value(PokerMenu.POT), 30, "Pot after stale command");

            player.closeContainer();
            menu = open(test, player, farHalf);
            clientView = new PokerMenu(menu.containerId, player.getInventory());
            menu.setSynchronizer(new ClientDataBridge(clientView));
            test.assertValueEqual(clientView.value(PokerMenu.HOLE), firstCard, "Resumed hole card");
            test.assertValueEqual(clientView.value(PokerMenu.POT), 30, "Resumed pot");
            click(player, menu, menu.command(PokerMenu.ACTION + Holdem.Action.FOLD.ordinal(), 0));
            test.assertValueEqual(clientView.value(PokerMenu.PHASE), Holdem.Phase.COMPLETE.ordinal(), "Folded hand phase");
            test.assertValueEqual(clientView.value(PokerMenu.ACTOR), -1, "Acting seat after the hand ends");
            test.assertValueEqual(clientView.value(PokerMenu.POT), 0, "Settled pot");
            int heroAction = clientView.value(PokerMenu.SEATS + PokerMenu.SEAT_ACTION);
            test.assertValueEqual(PokerMenu.decodeAction(heroAction), Holdem.Action.FOLD, "Human fold label");
            test.assertValueEqual(PokerMenu.decodeActionAmount(heroAction), 0, "Fold moves no chips");
            // The largest possible all-in survives the packed field.
            int largest = PokerMenu.encodeAction(new PokerSession.LastAction(Holdem.Action.ALL_IN, 4 * Holdem.MAX_STACK));
            test.assertValueEqual(PokerMenu.decodeAction(largest), Holdem.Action.ALL_IN, "Largest all-in action");
            test.assertValueEqual(PokerMenu.decodeActionAmount(largest), 4 * Holdem.MAX_STACK, "Largest all-in amount");
            test.assertTrue(PokerMenu.decodeAction(0) == null, "Empty action field");
            int staleEnd = menu.command(PokerMenu.END, 0);
            click(player, menu, menu.command(PokerMenu.NEXT, 0));
            click(player, menu, staleEnd);
            test.assertValueEqual(menu.value(PokerMenu.ERROR), PokerMenu.Rejection.STALE.ordinal(), "Delayed End game rejection");
            test.assertValueEqual(menu.value(PokerMenu.COUNT), 2, "Delayed End game cleared the saved session");
            test.assertValueEqual(menu.value(PokerMenu.HAND), 2, "Next hand number");
            test.assertValueEqual(menu.value(PokerMenu.DEALER), 1, "Rotated dealer");
            test.assertValueEqual(clientView.value(PokerMenu.SEATS + PokerMenu.SEAT_ACTION), 0, "Next hand clears the human's label");

            BlockPos breakPos = test.absolutePos(farHalf);
            test.assertFalse(player.gameMode.destroyBlock(breakPos), "Creative mining bypassed Poker confirmation");
            test.assertTrue(ModBlocks.POKER_TABLE.isComplete(test.getLevel(), anchor), "Creative click removed a Poker table half");
            player.setGameMode(GameType.SURVIVAL);
            long requestTick = test.getLevel().getGameTime();
            var commands = test.getLevel().getServer().getCommands();
            var source = player.createCommandSourceStack();
            test.assertFalse(player.gameMode.destroyBlock(breakPos), "Mining should ask for confirmation");
            String request = player.takeConfirmation();
            test.assertTrue(request != null, "Survival chat did not contain a confirmation");
            test.assertFalse(player.gameMode.destroyBlock(breakPos), "Repeated mining should still require confirmation");
            test.assertTrue(menu.stillValid(player), "The confirmation prompt should leave the game intact");
            commands.performPrefixedCommand(source, "minigames-table cancel " + request);
            commands.performPrefixedCommand(source, "minigames-table confirm " + request);
            test.assertTrue(ModBlocks.POKER_TABLE.isComplete(test.getLevel(), anchor), "A cancelled request broke the table");
            test.assertFalse(player.gameMode.destroyBlock(breakPos), "A new attempt should require a new decision");
            test.assertTrue(test.getLevel().getGameTime() == requestTick, "The requests must occur on the same tick");
            String replacement = player.takeConfirmation();
            test.assertTrue(replacement != null && !replacement.equals(request), "A new prompt reused the canceled token");
            commands.performPrefixedCommand(source, "minigames-table confirm " + request);
            test.assertTrue(ModBlocks.POKER_TABLE.isComplete(test.getLevel(), anchor) && menu.stillValid(player),
                    "A canceled prompt removed the newer table session");
            commands.performPrefixedCommand(source, "minigames-table confirm " + replacement);
            test.assertTrue(test.getLevel().isEmptyBlock(anchor), "Anchor remained after breaking the far half");
            test.assertFalse(menu.stillValid(player), "Broken table still accepts actions");
            test.assertItemEntityCountIs(ModBlocks.POKER_TABLE.asItem(), farHalf, 2, 1);

            player.closeContainer();
            test.assertTrue(place(player, anchor, Direction.NORTH).consumesAction(), "Replacement table placement failed");
            menu = open(test, player, ANCHOR);
            test.assertValueEqual(menu.value(PokerMenu.COUNT), 0, "Replacement table should open to setup");
            for (int bots = 2; bots <= 3; bots++) {
                click(player, menu, menu.command(PokerMenu.START + bots - 1, 1_000));
                test.assertValueEqual(menu.value(PokerMenu.COUNT), bots + 1, "Selected seat count");
                int total = menu.value(PokerMenu.POT);
                for (int seat = 0; seat <= bots; seat++) total += menu.value(PokerMenu.SEATS + seat * PokerMenu.SEAT_SIZE);
                test.assertValueEqual(total, (bots + 1) * 1_000, "Configured starting chips");
                click(player, menu, menu.command(PokerMenu.END, 0));
                test.assertValueEqual(menu.value(PokerMenu.COUNT), 0, "Returning to setup");
            }
            var foreignOwner = new UUID(0, 1);
            var foreignHand = PokerGuiFixtures.installScene(test.getLevel(), anchor, foreignOwner,
                    List.of(new PokerIdentity("Saved Bot", "", false)));
            player.closeContainer();
            menu = open(test, player, ANCHOR);
            test.assertValueEqual(menu.value(PokerMenu.COUNT), PokerMenu.LOCKED, "Shared server keeps a different owner's hand locked");
            click(player, menu, menu.command(PokerMenu.RESUME_LOCAL, 0));
            test.assertValueEqual(menu.value(PokerMenu.ERROR), PokerMenu.Rejection.UNAVAILABLE.ordinal(), "Shared server rejects recovery");
            test.assertValueEqual(menu.value(PokerMenu.HOLE), 0, "Locked game does not expose the owner's cards");
            PokerGuiFixtures.verifySavedScene(test.getLevel(), anchor, foreignOwner, foreignHand);
            test.succeed();
        } finally {
            test.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    @GameTest
    public void existingGameTableStillPlaysRockPaperScissors(GameTestHelper test) {
        ServerPlayer player = createPlayer(test);
        try {
            test.placeAt(player, new ItemStack(ModBlocks.GAME_TABLE.asItem()), ANCHOR.below(), Direction.UP);
            test.assertBlockPresent(ModBlocks.GAME_TABLE, ANCHOR);
            test.useBlock(ANCHOR, player);
            test.assertTrue(player.containerMenu instanceof GameTableMenu, "Game Table did not open its original menu");
            var menu = (GameTableMenu) player.containerMenu;
            var client = new GameTableMenu(menu.containerId, player.getInventory());
            menu.setSynchronizer(new ClientDataBridge(client));

            click(player, menu, GameTableMenu.SELECT_ROCK_PAPER_SCISSORS);
            test.assertTrue(client.isRockPaperScissorsSelected(), "Could not select Rock Paper Scissors");
            test.assertFalse(client.hasRoundResult(), "Round result appeared before choosing a move");
            click(player, menu, RockPaperScissors.Move.ROCK.id());
            test.assertTrue(client.hasRoundResult(), "No result after choosing Rock");
            test.assertValueEqual(client.getPlayerMove(), RockPaperScissors.Move.ROCK, "First round move");
            test.assertValueEqual(client.getRoundOutcome(), menu.getRoundOutcome(), "Synchronized round outcome");

            click(player, menu, RockPaperScissors.Move.PAPER.id());
            test.assertValueEqual(client.getPlayerMove(), RockPaperScissors.Move.ROCK, "Completed round stays locked");
            click(player, menu, GameTableMenu.NEXT_ROUND);
            test.assertFalse(client.hasRoundResult(), "Next round did not reset the result");
            click(player, menu, RockPaperScissors.Move.SCISSORS.id());
            test.assertValueEqual(client.getPlayerMove(), RockPaperScissors.Move.SCISSORS, "Second round move");
            click(player, menu, GameTableMenu.QUIT_GAME);
            test.assertFalse(client.isRockPaperScissorsSelected(), "Could not return to game selection");

            test.assertFalse(player.gameMode.destroyBlock(test.absolutePos(ANCHOR)), "Creative mining bypassed Game Table confirmation");
            test.assertTrue(menu.stillValid(player), "Creative click invalidated the Game Table menu");
            player.setGameMode(GameType.SURVIVAL);
            test.assertTrue(player.gameMode.destroyBlock(test.absolutePos(ANCHOR)), "Could not break the Game Table");
            test.assertFalse(menu.stillValid(player), "Removed Game Table still accepts input");
            test.assertItemEntityCountIs(ModBlocks.GAME_TABLE.asItem(), ANCHOR, 2, 1);
            test.succeed();
        } finally {
            test.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    @GameTest
    public void rockPaperScissorsPlaysFirstToThreeMatches(GameTestHelper test) {
        ServerPlayer player = createPlayer(test);
        try {
            test.setBlock(ANCHOR, ModBlocks.GAME_TABLE);
            test.useBlock(ANCHOR, player);
            var menu = (GameTableMenu) player.containerMenu;
            var client = new GameTableMenu(menu.containerId, player.getInventory());
            menu.setSynchronizer(new ClientDataBridge(client));
            click(player, menu, GameTableMenu.SELECT_ROCK_PAPER_SCISSORS);
            assertScore(test, menu, client, 0, 0, 0, "New session");

            // The computer's moves are random, so play whole matches until a draw and both match results occur.
            boolean sawDraw = false, sawMatchWin = false, sawMatchLoss = false;
            int wins = 0, losses = 0, draws = 0, rounds = 0;
            for (int matches = 0; !(sawDraw && sawMatchWin && sawMatchLoss); ) {
                test.assertTrue(matches < 100, "Did not observe a draw and both match results in 100 matches");
                test.assertFalse(client.isComputerMoveRevealed(), "Computer move reached the client before submission");
                click(player, menu, GameTableMenu.NEW_MATCH);
                assertScore(test, menu, client, wins, losses, draws, "New match before the match ended");

                click(player, menu, RockPaperScissors.Move.fromId(1 + rounds++ % 3).id());
                test.assertTrue(client.hasRoundResult(), "No result after choosing a move");
                switch (client.getRoundOutcome()) {
                    case WIN -> wins++;
                    case LOSS -> losses++;
                    case DRAW -> { draws++; sawDraw = true; }
                }
                assertScore(test, menu, client, wins, losses, draws, "Round " + rounds);
                click(player, menu, client.getPlayerMove().id() % 3 + 1); // A repeated move must not score again.
                assertScore(test, menu, client, wins, losses, draws, "Repeated move");

                boolean over = wins == GameTableMenu.MATCH_WINS || losses == GameTableMenu.MATCH_WINS;
                test.assertValueEqual(client.isMatchOver(), over, "Match end after round " + rounds);
                if (!over) {
                    click(player, menu, GameTableMenu.NEXT_ROUND);
                    test.assertFalse(client.hasRoundResult(), "Next round did not reset the result");
                    continue;
                }
                sawMatchWin |= wins == GameTableMenu.MATCH_WINS;
                sawMatchLoss |= losses == GameTableMenu.MATCH_WINS;
                click(player, menu, GameTableMenu.NEXT_ROUND);
                test.assertTrue(client.hasRoundResult(), "Next round continued a finished match");
                assertScore(test, menu, client, wins, losses, draws, "Next round after the match");
                click(player, menu, GameTableMenu.NEW_MATCH);
                test.assertFalse(client.hasRoundResult(), "New match kept the final result");
                wins = losses = draws = 0;
                assertScore(test, menu, client, 0, 0, 0, "New match");
                matches++;
            }

            click(player, menu, RockPaperScissors.Move.ROCK.id());
            test.assertTrue(client.getWins() + client.getLosses() + client.getDraws() == 1, "Round after New match");
            click(player, menu, GameTableMenu.QUIT_GAME);
            assertScore(test, menu, client, 0, 0, 0, "Quit");
            click(player, menu, GameTableMenu.SELECT_ROCK_PAPER_SCISSORS);
            assertScore(test, menu, client, 0, 0, 0, "Reselected game");
            test.succeed();
        } finally {
            test.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    private static void assertScore(GameTestHelper test, GameTableMenu server, GameTableMenu client,
                                    int wins, int losses, int draws, String step) {
        for (var menu : List.of(server, client)) {
            String side = (menu == server ? "server" : "client") + " score after " + step;
            test.assertValueEqual(menu.getWins(), wins, "Wins on " + side);
            test.assertValueEqual(menu.getLosses(), losses, "Losses on " + side);
            test.assertValueEqual(menu.getDraws(), draws, "Draws on " + side);
        }
    }

    private static void assertNoActions(GameTestHelper test, PokerMenu view, String step) {
        for (int seat = 0; seat < view.value(PokerMenu.COUNT); seat++) {
            test.assertValueEqual(view.value(PokerMenu.SEATS + seat * PokerMenu.SEAT_SIZE + PokerMenu.SEAT_ACTION), 0,
                    "Seat " + seat + " action label after " + step);
        }
    }

    private static ServerPlayer createPlayer(GameTestHelper test) {
        ServerPlayer player = TestPlayers.create(test);
        player.setGameMode(GameType.CREATIVE);
        player.snapTo(Vec3.atBottomCenterOf(test.absolutePos(ANCHOR.south(2))), 180, 0);
        return player;
    }

    private static InteractionResult place(ServerPlayer player, BlockPos anchor, Direction facing) {
        player.setYRot(facing.toYRot());
        var hit = new BlockHitResult(Vec3.atCenterOf(anchor), Direction.UP, anchor, false);
        var stack = new ItemStack(ModBlocks.POKER_TABLE.asItem());
        return stack.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
    }

    private static PokerMenu open(GameTestHelper test, ServerPlayer player, BlockPos pos) {
        test.useBlock(pos, player);
        test.assertTrue(player.containerMenu instanceof PokerMenu, "The table did not open a poker menu");
        return (PokerMenu) player.containerMenu;
    }

    private static void click(ServerPlayer player, AbstractContainerMenu menu, int command) {
        player.connection.handleContainerButtonClick(roundTrip(ServerboundContainerButtonClickPacket.STREAM_CODEC,
                new ServerboundContainerButtonClickPacket(menu.containerId, command)));
    }

    static void verifyPacketCodecs() {
        // A large wager and a revision with bit 31 set must survive the button packet intact.
        var command = new ServerboundContainerButtonClickPacket(17, 0xA3BD_0900);
        if (!command.equals(roundTrip(ServerboundContainerButtonClickPacket.STREAM_CODEC, command))) {
            throw new AssertionError("The button packet truncated a large command");
        }
        for (int value : new int[] {Short.MIN_VALUE, -1, 0, Short.MAX_VALUE}) {
            var decoded = roundTrip(ClientboundContainerSetDataPacket.STREAM_CODEC,
                    new ClientboundContainerSetDataPacket(17, 118, value));
            if (decoded.getContainerId() != 17 || decoded.getId() != 118 || decoded.getValue() != value) {
                throw new AssertionError("Poker data slot packet failed to preserve a signed short");
            }
        }
    }

    private static <T> T roundTrip(StreamCodec<FriendlyByteBuf, T> codec, T packet) {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            codec.encode(buffer, packet);
            return codec.decode(buffer);
        } finally {
            buffer.release();
        }
    }

    private record ClientDataBridge(AbstractContainerMenu client) implements ContainerSynchronizer {
        @Override
        public void sendInitialData(AbstractContainerMenu menu, List<ItemStack> slots, ItemStack carried, int[] values) {
            for (int field = 0; field < values.length; field++) sendDataChange(menu, field, values[field]);
        }

        @Override
        public void sendDataChange(AbstractContainerMenu menu, int field, int value) {
            var packet = roundTrip(ClientboundContainerSetDataPacket.STREAM_CODEC,
                    new ClientboundContainerSetDataPacket(menu.containerId, field, value));
            client.setData(packet.getId(), packet.getValue());
        }

        @Override
        public void sendSlotChange(AbstractContainerMenu menu, int slot, ItemStack stack) {
        }

        @Override
        public void sendCarriedChange(AbstractContainerMenu menu, ItemStack stack) {
        }

        @Override
        public RemoteSlot createSlot() {
            return RemoteSlot.PLACEHOLDER;
        }
    }
}
