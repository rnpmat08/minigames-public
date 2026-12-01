package io.github.rnpmat08.minigames.menu;

import io.github.rnpmat08.minigames.game.poker.Holdem;
import io.github.rnpmat08.minigames.game.poker.Card;
import io.github.rnpmat08.minigames.game.poker.PokerIdentity;
import io.github.rnpmat08.minigames.game.poker.PokerSession;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Deterministic server-only hands. Clients still receive only the production menu's public fields. */
public final class PokerGuiFixtures {
    public enum Scenario { THREE_SEATS, FOUR_SEATS, TWO_SHOWDOWN, THREE_SHOWDOWN, FOUR_SHOWDOWN,
        SPLIT_SHOWDOWN, SIDE_POT_SHOWDOWN, SHORT_ALL_IN, NO_REOPEN, OPEN_BET }

    public static Holdem.Snapshot installScene(ServerLevel level, BlockPos anchor, UUID owner, List<PokerIdentity> bots) {
        var poker = new PokerSession(bots.size(), 1_000, new Random(12), new Random(23));
        poker.startHand();
        PokerTableSessions.get(level).put(new PokerTableSessions.Session(anchor, owner, poker, bots));
        return poker.game().snapshot();
    }

    public static void verifySavedScene(ServerLevel level, BlockPos anchor, UUID owner, Holdem.Snapshot expected) {
        var session = PokerTableSessions.get(level).get(anchor);
        if (session == null || !owner.equals(session.owner()) || !expected.equals(session.poker().game().snapshot())) {
            throw new AssertionError("Unexpected saved poker owner or hand at " + anchor);
        }
    }

    public static void install(ServerLevel level, BlockPos anchor, UUID owner, Scenario scenario) {
        Holdem game;
        if (scenario == Scenario.OPEN_BET) {
            game = new Holdem(1, 1_000, new Random(19));
            game.startHand();
            game.act(0, Holdem.Action.CALL, 0);
            game.act(1, Holdem.Action.CHECK, 0);
            game.act(1, Holdem.Action.CHECK, 0);
        } else if (scenario == Scenario.SHORT_ALL_IN) {
            game = new Holdem(1, 100, new Random(31));
            game.startHand();
            var saved = game.snapshot();
            var human = saved.seats().get(0);
            var bot = saved.seats().get(1);
            var seats = List.of(
                    new Holdem.SeatSnapshot(15, 10, 10, -1, 0, 0, human.status(), human.hole()),
                    new Holdem.SeatSnapshot(155, 20, 20, -1, 0, 0, bot.status(), bot.hole()));
            game = Holdem.restore(new Holdem.Snapshot(seats, saved.deck(), saved.cursor(), saved.board(),
                    saved.dealer(), saved.smallBlind(), saved.bigBlind(), saved.actor(), saved.currentBet(),
                    saved.lastRaise(), saved.handNumber(), saved.phase(), saved.showdown()), new Random(32));
        } else if (scenario == Scenario.NO_REOPEN) {
            game = new Holdem(3, 100, new Random(3));
            game.startHand();
            game.act(3, Holdem.Action.FOLD, 0);
            game.act(0, Holdem.Action.RAISE, 40);
            game.act(1, Holdem.Action.CALL, 0);
            game.act(2, Holdem.Action.FOLD, 0);
            game.act(1, Holdem.Action.FOLD, 0);
            game.startHand();
            game.act(0, Holdem.Action.RAISE, 50);
            game.act(1, Holdem.Action.ALL_IN, 0);
            game.act(2, Holdem.Action.FOLD, 0);
            game.act(3, Holdem.Action.CALL, 0);
        } else {
            int bots = scenario == Scenario.TWO_SHOWDOWN ? 1
                    : scenario == Scenario.THREE_SEATS || scenario == Scenario.THREE_SHOWDOWN ? 2 : 3;
            Random deck = scenario == Scenario.SPLIT_SHOWDOWN ? splitBoard() : new Random(19);
            game = new Holdem(bots, 1_000_000, deck);
            game.startHand();
            if (scenario == Scenario.SIDE_POT_SHOWDOWN) {
                var saved = game.snapshot();
                int[] totals = {400_000, 600_000, 1_000_000, 2_000_000};
                var seats = new java.util.ArrayList<Holdem.SeatSnapshot>();
                for (int i = 0; i < 4; i++) {
                    var seat = saved.seats().get(i);
                    seats.add(new Holdem.SeatSnapshot(totals[i] - seat.committed(), seat.street(), seat.committed(),
                            seat.actedAt(), 0, 0, seat.status(), seat.hole()));
                }
                game = Holdem.restore(new Holdem.Snapshot(seats, saved.deck(), saved.cursor(), saved.board(),
                        saved.dealer(), saved.smallBlind(), saved.bigBlind(), saved.actor(), saved.currentBet(),
                        saved.lastRaise(), saved.handNumber(), saved.phase(), saved.showdown()), new Random(19));
            }
            if (scenario.name().endsWith("SHOWDOWN")) {
                while (game.actor() >= 0) {
                    int actor = game.actor();
                    game.act(actor, game.options(actor).canRaise() ? Holdem.Action.ALL_IN : Holdem.Action.CALL, 0);
                }
            } else if (scenario == Scenario.FOUR_SEATS) game.act(3, Holdem.Action.CALL, 0);
        }
        PokerTableSessions.get(level).put(new PokerTableSessions.Session(anchor, owner,
                new PokerSession(game, new Random(33))));
    }

    private static Random splitBoard() {
        var ordered = new java.util.ArrayList<>(Card.deck());
        int[] positions = {9, 10, 11, 13, 15};
        for (int i = 0; i < positions.length; i++) {
            var card = new Card(10 + i, Card.Suit.CLUBS);
            java.util.Collections.swap(ordered, positions[i], ordered.indexOf(card));
        }
        var source = new java.util.ArrayList<>(Card.deck());
        int[] swaps = new int[53];
        for (int size = 52; size > 1; size--) {
            int index = source.indexOf(ordered.get(size - 1));
            swaps[size] = index;
            java.util.Collections.swap(source, index, size - 1);
        }
        return new Random(19) { @Override public int nextInt(int bound) { return swaps[bound]; } };
    }
}
