package io.github.rnpmat08.minigames.game.poker;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

import static io.github.rnpmat08.minigames.game.poker.Holdem.Action.*;

public final class PokerChecks {
    public static void main(String[] args) {
        check(Card.deck().size() == 52 && new HashSet<>(Card.deck()).size() == 52);
        String[] examples = {
            "Ac Jd 8h 5s 3c", "Ac Ad Jh 8s 3c", "Ac Ad Jh Js 3c", "Ac Ad Ah Js 3c",
            "Ac 2d 3h 4s 5c", "Ac Jc 8c 5c 3c", "Ac Ad Ah Js Jc",
            "Ac Ad Ah As Jc", "Ac 2c 3c 4c 5c", "Ac Kc Qc Jc Tc"
        };
        for (int i = 0; i < examples.length; i++) {
            check(HandRank.category(rank(examples[i])).ordinal() == i);
        }
        check(rank("Ac Ad Ah Js Jc Jd 2s") == rank("Ac Ad Ah Js Jc"));
        check(rank("Ac Ad Kh Js 9c") > rank("As Ah Kc Jd 8s"));
        check(rank("Ac 2d 3h 4s 5c") < rank("2c 3d 4h 5s 6c"));
        reject(() -> rank("Ac Ac 3h 4s 5c"));
        bestFiveMatchesEnumeration();

        Holdem headsUp = new Holdem(1, 100, new Random(41));
        headsUp.startHand();
        check(headsUp.dealer() == 0 && headsUp.smallBlind() == 0 && headsUp.actor() == 0);
        check(headsUp.pot() == 30 && headsUp.options(0).minTarget() == 40);
        reject(() -> headsUp.act(1, CHECK, 0));
        reject(() -> headsUp.act(0, CHECK, 0));
        reject(() -> headsUp.act(0, RAISE, 39));
        headsUp.act(0, CALL, 0);
        headsUp.act(1, CHECK, 0);
        check(headsUp.phase() == Holdem.Phase.FLOP && headsUp.actor() == 1 && headsUp.board().size() == 3);
        headsUp.act(1, FOLD, 0);
        check(headsUp.publicSeats().getFirst().payout() == 40);
        check(headsUp.publicSeats().get(1).revealed().isEmpty());
        headsUp.startHand();
        check(headsUp.dealer() == 1 && headsUp.actor() == 1);
        headsUp.act(1, FOLD, 0);
        check(headsUp.publicSeats().getFirst().payout() == 20);
        check(headsUp.publicSeats().getFirst().returned() == 10);

        sidePot();
        splitPots();
        blindsAfterElimination(1);
        blindsAfterElimination(2);
        headsUpAfterElimination();
        shortRaises(false);
        shortRaises(true);
        shortForcedBlinds();
        contestablePotOdds();
        botValuesPrivateAdvantage();
        equity();
        equityIgnoresDeckOrder();
        cosmetics();
        for (int seed = 0; seed < 100; seed++) playBots(1, seed);
        for (int bots = 1; bots <= 3; bots++) {
            for (int seed = 0; seed < 200; seed++) simulate(bots, seed);
            if (bots > 1) {
                for (int seed = 0; seed < 100; seed++) playBots(bots, seed);
            }
        }
        // Several bots acting before a new street must leave their labels visible.
        check(retainedStreetLabels > 0);
    }

    private static void cosmetics() {
        check(PokerIdentity.setupNames(List.of("", "", ""), List.of("Steve", "Steve", "Steve"))
                .equals(List.of("Steve", "Steve 2", "Steve 3")));
        check(PokerIdentity.setupNames(List.of("", "River", ""), List.of("River", "Steve", "Night / watcher***"))
                .equals(List.of("River 2", "River", "Night   watcher")));
        String digest = "b".repeat(PokerIdentity.SKIN_KEY_LENGTH);
        var bots = PokerIdentity.seats(3, List.of(new PokerIdentity("  River  ", digest, true),
                new PokerIdentity("river", "../unsafe.png", true), new PokerIdentity("Bot 2", "", false)));
        check(bots.getFirst().equals(new PokerIdentity("River", digest, true)));
        check(bots.get(1).equals(new PokerIdentity("Bot 2", "", false)));
        check(bots.get(2).name().equals("Bot 3"));
        check(PokerIdentity.seats(3, List.of(new PokerIdentity("Bot 2", "", false),
                new PokerIdentity("   ", "", false))).get(1).name().equals("Bot 2-2"));
        check(!PokerIdentity.validName("red\nblue") && !PokerIdentity.validName("x".repeat(17)));
        check(new PokerIdentity("§aUnsafe", "C:/x.png", true).equals(new PokerIdentity("", "", false)));

        for (int count = 2; count <= 4; count++) {
            var positions = new HashSet<PokerSeating.Seat>();
            for (int i = 0; i < count; i++) {
                var seat = PokerSeating.seat(i, count);
                check(positions.add(seat));
                double angle = Math.toRadians(seat.yaw());
                check(seat.x() * Math.sin(angle) + seat.z() * Math.cos(angle) > 1);
                var square = PokerSeating.squareSeat(i, count);
                double heading = Math.toRadians(square.yaw());
                check(Math.abs(Math.hypot(square.x(), square.z()) - 1.57) < 0.001);
                check(Math.abs(square.x() * Math.sin(heading) + square.z() * Math.cos(heading) - 1.57) < 0.001);
            }
        }

        var scripted = new Random(1) {
            @Override public double nextDouble() { return 0; }
            @Override public int nextInt(int bound) { return 0; }
        };
        var remarks = new PokerRemarks(scripted);
        remarks.beginHand(7);
        for (int i = 0; i < 90; i++) remarks.acted(1, CALL, false);
        remarks.beginHand(8);
        for (int i = 0; i < 10; i++) remarks.acted(1, CALL, false);
        check(remarks.lines().size() == PokerRemarks.CAPACITY);
        check(remarks.lines().getLast().sequence() == 50);
        check(remarks.lines().getFirst().hand() == 7 && remarks.lines().getLast().hand() == 8);
        for (int i = 3; i < remarks.lines().size(); i++) {
            int variant = remarks.lines().get(i).variant();
            for (int j = 1; j <= 3; j++) check(variant != remarks.lines().get(i - j).variant());
        }
        var other = new PokerRemarks(scripted);
        other.acted(0, RAISE, false);
        other.reacted(2);
        other.acted(2, CALL, true);
        other.acted(0, CHECK, false);
        other.result(2, true);
        check(other.lines().size() == 2 && other.lines().getFirst().event() == PokerRemarks.Event.REACT
                && other.lines().getLast().event() == PokerRemarks.Event.WIN
                && other.lines().stream().allMatch(line -> line.seat() == 2));

        var quiet = new PokerRemarks(new Random(3) {
            @Override public double nextDouble() { return 0.99; }
        });
        var talkingGame = new PokerSession(new Holdem(1, 100, new Random(41)), new Random(29),
                new PokerRemarks(scripted));
        var quietGame = new PokerSession(new Holdem(1, 100, new Random(41)), new Random(29), quiet);
        for (var session : List.of(talkingGame, quietGame)) {
            session.startHand();
            session.act(CALL, 0);
        }
        check(talkingGame.remarks().stream().anyMatch(line -> line.seat() == 1) && quietGame.remarks().isEmpty());
        check(talkingGame.game().snapshot().equals(quietGame.game().snapshot()));
    }

    private static void playBots(int bots, int seed) {
        var session = new PokerSession(bots, 150, new Random(seed), new Random(seed));
        Holdem game = session.game();
        var decisions = new Random(seed * 37L + 1);
        for (int hand = 0; hand < 40 && game.canStart(); hand++) {
            session.startHand();
            check(session.lastAction(0) == null);
            var labelled = new boolean[bots + 1];
            for (int turn = 0; game.actor() >= 0; turn++) {
                check(turn < 100 && game.actor() == 0);
                var options = game.options(0);
                var before = game.publicSeats().getFirst();
                var phase = game.phase();
                int choice = decisions.nextInt(20);
                Holdem.Action action;
                int target = 0;
                if (choice == 0) {
                    action = FOLD;
                } else if (choice == 1 && options.canRaise()) {
                    action = ALL_IN;
                } else if (choice < 5 && options.canRaise()) {
                    action = game.currentBet() == 0 ? BET : RAISE;
                    target = Math.min(options.minTarget(), options.maxTarget());
                } else {
                    action = options.toCall() > 0 ? CALL : CHECK;
                }
                session.act(action, target);
                check(game.pot() + game.publicSeats().stream().mapToInt(Holdem.SeatView::stack).sum()
                        == (bots + 1) * 150);
                lastActions(session, action, target, options, before, phase, labelled);
            }
            check(game.phase() == Holdem.Phase.COMPLETE && game.pot() == 0);
            check(game.publicSeats().stream().mapToInt(Holdem.SeatView::stack).sum() == (bots + 1) * 150);
        }
    }

    private static int retainedStreetLabels;

    /** The labels report only public actions and chips, and survive street changes until the next hand. */
    private static void lastActions(PokerSession session, Holdem.Action action, int target, Holdem.Options options,
                                    Holdem.SeatView before, Holdem.Phase phase, boolean[] labelled) {
        Holdem game = session.game();
        boolean allIn = action == ALL_IN || (action == BET || action == RAISE) && target == options.maxTarget()
                || action == CALL && options.toCall() >= before.stack();
        var hero = session.lastAction(0);
        check(hero != null && hero.action() == (allIn ? ALL_IN : action));
        int moved = switch (hero.action()) {
            case CHECK, FOLD -> 0;
            case CALL, ALL_IN -> hero.amount();
            case BET, RAISE -> hero.amount() - before.streetChips();
        };
        check(hero.action() != CHECK && hero.action() != FOLD || hero.amount() == 0);
        if (game.phase() != Holdem.Phase.COMPLETE) {
            check(before.stack() - game.publicSeats().getFirst().stack() == moved);
        }
        var seats = game.publicSeats();
        boolean anyBotLabel = false;
        for (int seat = 0; seat < seats.size(); seat++) {
            var last = session.lastAction(seat);
            check(!labelled[seat] || last != null);
            labelled[seat] = last != null;
            if (seat > 0 && last != null) anyBotLabel = true;
            if (seats.get(seat).status() == Holdem.Status.FOLDED) check(last != null && last.action() == FOLD);
            if (last != null && last.action() != CHECK && last.action() != FOLD) check(last.amount() > 0);
        }
        if (game.phase() != phase && game.phase() != Holdem.Phase.COMPLETE && anyBotLabel) retainedStreetLabels++;
    }

    private static void sidePot() {
        Holdem game = new Holdem(2, 100, new Random(1));
        game.startHand();
        game.act(0, RAISE, 40);
        game.act(1, CALL, 0);
        game.act(2, FOLD, 0);
        game.act(1, FOLD, 0);
        check(game.publicSeats().get(0).stack() == 160);
        game.startHand();
        while (game.actor() >= 0) {
            int actor = game.actor();
            var options = game.options(actor);
            game.act(actor, options.canRaise() ? ALL_IN : options.toCall() > 0 ? CALL : CHECK, 0);
        }
        check(game.publicSeats().stream().mapToInt(Holdem.SeatView::stack).sum() == 300);
        var seats = game.publicSeats();
        int[] scores = new int[3];
        for (int i = 0; i < scores.length; i++) scores[i] = Holdem.evaluate(game.hole(i), game.board());
        int mainBest = Arrays.stream(scores).max().orElseThrow();
        int sideBest = Math.max(scores[0], scores[2]);
        check(Arrays.stream(scores).filter(score -> score == mainBest).count() == 1);
        check(scores[0] != scores[2]);
        for (int i = 0; i < seats.size(); i++) {
            int expected = (scores[i] == mainBest ? 180 : 0) + (i != 1 && scores[i] == sideBest ? 40 : 0);
            check(seats.get(i).payout() == expected);
        }
    }

    private static void contestablePotOdds() {
        Holdem game = new Holdem(3, 100, new Random(1));
        game.startHand();
        game.act(3, FOLD, 0);
        game.act(0, RAISE, 40);
        game.act(1, CALL, 0);
        game.act(2, FOLD, 0);
        game.act(1, FOLD, 0);

        game.startHand();
        game.act(0, ALL_IN, 0);
        check(game.pot() == 190 && game.actor() == 1);
        var options = game.options(1);
        check(options.toCall() == 160 && options.maxTarget() == 60);
        check(options.contestableAfterCall() == 150);
    }

    private static void shortForcedBlinds() {
        var headsUpDeck = new java.util.ArrayList<>(Card.deck());
        var aces = cards("Ac Ad Ah As Kh 9s 4h");
        int[] headsUpPositions = {1, 3, 5, 6, 7, 9, 11};
        for (int i = 0; i < headsUpPositions.length; i++) {
            java.util.Collections.swap(headsUpDeck, headsUpPositions[i], headsUpDeck.indexOf(aces.get(i)));
        }
        Holdem headsUp = new Holdem(1, 100, deckOrder(headsUpDeck));
        headsUp.startHand();
        headsUp.act(0, RAISE, 94);
        headsUp.act(1, CALL, 0);
        while (headsUp.actor() >= 0) headsUp.act(headsUp.actor(), CHECK, 0);
        check(headsUp.publicSeats().get(1).stack() == 6);
        headsUp.startHand();
        check(headsUp.phase() == Holdem.Phase.COMPLETE && headsUp.actor() == -1);
        check(headsUp.publicSeats().get(0).returned() == 14 && headsUp.publicSeats().get(1).payout() == 12);

        var threeSeatDeck = new java.util.ArrayList<>(Card.deck());
        int[] threeSeatPositions = {0, 3, 7, 8, 9, 11, 13};
        for (int i = 0; i < threeSeatPositions.length; i++) {
            java.util.Collections.swap(threeSeatDeck, threeSeatPositions[i], threeSeatDeck.indexOf(aces.get(i)));
        }
        Holdem threeSeats = new Holdem(2, 100, deckOrder(threeSeatDeck));
        threeSeats.startHand();
        threeSeats.act(0, RAISE, 94);
        threeSeats.act(1, CALL, 0);
        threeSeats.act(2, FOLD, 0);
        while (threeSeats.actor() >= 0) threeSeats.act(threeSeats.actor(), CHECK, 0);
        check(threeSeats.publicSeats().get(0).stack() == 6);
        threeSeats.startHand();
        check(threeSeats.pot() == 16 && threeSeats.actor() == 1 && threeSeats.bigBlind() == 0);
        check(threeSeats.options(1).toCall() == 20 && threeSeats.options(1).minTarget() == 40);
    }

    private static void botValuesPrivateAdvantage() {
        var tied = new PokerEquity.Perspective(cards("2d 3s"), cards("Tc Jc Qc Kc Ac"), 1);
        var nuts = new PokerEquity.Perspective(cards("Kc Ac"), cards("Tc Jc Qc 2d 3s"), 1);
        var options = new Holdem.Options(0, 20, 100, true, 0);
        Random noBluff = new Random(15) {
            @Override
            public double nextDouble() {
                return 0.5;
            }
        };
        check(PokerBot.decide(tied, 40, 100, 0, options, noBluff).action() == CHECK);
        check(PokerBot.decide(nuts, 40, 100, 0, options, noBluff).action() == BET);

        var capped = new PokerEquity.Perspective(cards("Ac Kd"), cards("2h 4h 7h 9h Jh"), 1);
        var expensive = new Holdem.Options(20, 40, 20, false, 40);
        var cheap = new Holdem.Options(20, 40, 20, false, 100);
        check(PokerBot.decide(capped, 150, 20, 20, expensive, noBluff).action() == FOLD);
        check(PokerBot.decide(capped, 150, 20, 20, cheap, noBluff).action() == CALL);
    }

    private static void simulate(int bots, int seed) {
        Holdem game = new Holdem(bots, 100, new Random(seed));
        Random actions = new Random(seed * 17L);
        for (int hand = 0; hand < 40 && game.canStart(); hand++) {
            game.startHand();
            for (int turns = 0; game.actor() >= 0; turns++) {
                check(turns < 200);
                int actor = game.actor();
                var options = game.options(actor);
                var action = options.toCall() > 0 ? CALL : CHECK;
                int target = 0;
                int choice = actions.nextInt(10);
                if (choice == 0) action = FOLD;
                if (options.canRaise() && choice == 1) action = ALL_IN;
                if (options.canRaise() && choice == 2) {
                    action = game.currentBet() == 0 ? BET : RAISE;
                    target = Math.min(options.minTarget(), options.maxTarget());
                }
                Holdem restored = seed < 20 ? restoreCopy(game) : null;
                game.act(actor, action, target);
                if (restored != null) {
                    restored.act(actor, action, target);
                    check(game.snapshot().equals(restored.snapshot()));
                    check(game.publicSeats().equals(restored.publicSeats()));
                }
                check(game.pot() + game.publicSeats().stream().mapToInt(Holdem.SeatView::stack).sum()
                        == (bots + 1) * 100);
                check(game.publicSeats().stream().allMatch(seat -> seat.stack() >= 0));
            }
            var cards = new HashSet<>(game.board());
            for (int seat = 0; seat <= bots; seat++) {
                for (Card card : game.hole(seat)) check(cards.add(card));
            }
            check(game.phase() == Holdem.Phase.COMPLETE && game.pot() == 0);
            if (seed < 20) restoreCopy(game);
        }
    }

    private static Holdem restoreCopy(Holdem game) {
        var snapshot = game.snapshot();
        Holdem restored = Holdem.restore(snapshot, new Random(1234));
        check(snapshot.equals(restored.snapshot()));
        check(game.publicSeats().equals(restored.publicSeats()));
        if (game.actor() >= 0) check(game.options(game.actor()).equals(restored.options(restored.actor())));
        return restored;
    }

    private static void shortRaises(boolean cumulative) {
        Holdem game = new Holdem(3, 100, new Random(3));
        game.startHand();
        game.act(3, FOLD, 0);
        game.act(0, RAISE, 40);
        game.act(1, CALL, 0);
        game.act(2, FOLD, 0);
        game.act(1, FOLD, 0);

        game.startHand();
        game.act(0, RAISE, 50);
        game.act(1, ALL_IN, 0);
        game.act(2, cumulative ? ALL_IN : FOLD, 0);
        game.act(3, CALL, 0);
        var options = game.options(0);
        check(options.canRaise() == cumulative);
        check(game.sidePotChips() == (cumulative ? 40 : 0));
        check(options.toCall() == (cumulative ? 30 : 10));
        check(options.minTarget() == (cumulative ? 110 : 90));
        if (!cumulative) reject(() -> game.act(0, RAISE, 90));
        game.act(0, CALL, 0);
        check(game.actor() == 3 && game.phase() == Holdem.Phase.FLOP);
    }

    private static void splitPots() {
        // In three-handed deal order, indices 7 to 9 are the flop, 11 the turn, and 13 the river.
        var deck = new java.util.ArrayList<>(Card.deck());
        List<Card> royal = cards("Tc Jc Qc Kc Ac");
        int[] positions = {7, 8, 9, 11, 13};
        for (int i = 0; i < positions.length; i++) {
            java.util.Collections.swap(deck, positions[i], deck.indexOf(royal.get(i)));
        }
        Holdem game = new Holdem(2, 100, deckOrder(deck));
        game.startHand();
        game.act(0, ALL_IN, 0);
        game.act(1, ALL_IN, 0);
        game.act(2, ALL_IN, 0);
        check(game.board().equals(royal));
        check(game.publicSeats().stream().allMatch(seat -> seat.payout() == 100 && seat.revealed().size() == 2));
        check(game.publicSeats().stream().allMatch(seat -> seat.showdownRank() == HandRank.Category.ROYAL_FLUSH));

        game = new Holdem(2, 100, deckOrder(deck));
        game.startHand();
        game.act(0, CALL, 0);
        game.act(1, CALL, 0);
        game.act(2, CHECK, 0);
        game.act(1, BET, 21);
        game.act(2, CALL, 0);
        game.act(0, CALL, 0);
        game.act(1, CHECK, 0);
        game.act(2, CHECK, 0);
        game.act(0, BET, 20);
        game.act(1, CALL, 0);
        game.act(2, FOLD, 0);
        game.act(1, CHECK, 0);
        check(game.pot() == 163);
        check(game.publicSeats().stream().allMatch(seat -> seat.showdownRank() == null));
        game.act(0, CHECK, 0);
        var seats = game.publicSeats();
        check(seats.get(0).payout() == 81 && seats.get(1).payout() == 82);
        check(seats.get(0).showdownRank() == HandRank.Category.ROYAL_FLUSH);
        check(seats.get(1).showdownRank() == HandRank.Category.ROYAL_FLUSH);
        check(seats.get(2).payout() == 0 && seats.get(2).showdownRank() == null);
        check(seats.get(2).revealed().isEmpty());
    }

    private static void blindsAfterElimination(int bustedSeat) {
        var deck = new java.util.ArrayList<>(Card.deck());
        var fixedCards = cards("Ac Ad Ah As Kh 9s 4h");
        int[] positions = {3, 7, 9, 10, 11, 13, 15};
        for (int i = 0; i < positions.length; i++) {
            java.util.Collections.swap(deck, positions[i], deck.indexOf(fixedCards.get(i)));
        }
        Holdem game = new Holdem(3, 100, deckOrder(deck));
        game.startHand();
        game.act(3, FOLD, 0);
        game.act(0, ALL_IN, 0);
        game.act(1, bustedSeat == 1 ? CALL : FOLD, 0);
        game.act(2, bustedSeat == 2 ? CALL : FOLD, 0);
        check(game.publicSeats().get(bustedSeat).stack() == 0);

        game.startHand();
        check(game.dealer() == 1 && game.bigBlind() == 3 && game.actor() == 0);
        check(game.smallBlind() == (bustedSeat == 1 ? 2 : -1));
        check(game.pot() == (bustedSeat == 1 ? 30 : 20));
        check(game.hole(bustedSeat).isEmpty());
        for (int seat = 0; seat < 4; seat++) {
            if (seat != bustedSeat) check(game.hole(seat).size() == 2);
        }
    }

    private static void headsUpAfterElimination() {
        var deck = new java.util.ArrayList<>(Card.deck());
        var fixedCards = cards("Ac Ad 2c 3d Ah As Kh 9s 4h");
        int[] positions = {2, 5, 1, 4, 7, 8, 9, 11, 13};
        for (int i = 0; i < positions.length; i++) {
            java.util.Collections.swap(deck, positions[i], deck.indexOf(fixedCards.get(i)));
        }
        var game = new Holdem(2, 100, deckOrder(deck));
        game.startHand();
        game.act(0, ALL_IN, 0);
        check(game.board().isEmpty());
        check(game.publicSeats().stream().allMatch(seat -> seat.revealed().isEmpty()));
        game.act(1, FOLD, 0);
        game.act(2, CALL, 0);
        check(game.publicSeats().get(0).stack() == 210);
        check(game.publicSeats().get(1).stack() == 90);
        check(game.publicSeats().get(2).stack() == 0);
        check(game.publicSeats().get(1).revealed().isEmpty());
        check(game.publicSeats().get(2).revealed().equals(cards("2c 3d")));

        game.startHand();
        check(game.dealer() == 1 && game.smallBlind() == 1 && game.bigBlind() == 0);
        check(game.actor() == 1);
        check(game.hole(2).isEmpty() && game.publicSeats().get(2).status() == Holdem.Status.ELIMINATED);
        check(game.publicSeats().stream().allMatch(seat -> seat.revealed().isEmpty()));
        check(game.publicSeats().stream().allMatch(seat -> seat.showdownRank() == null));
    }

    private static Random deckOrder(List<Card> deck) {
        var cards = new java.util.ArrayList<>(Card.deck());
        int[] swaps = new int[cards.size() + 1];
        for (int size = cards.size(); size > 1; size--) {
            int index = cards.indexOf(deck.get(size - 1));
            swaps[size] = index;
            java.util.Collections.swap(cards, index, size - 1);
        }
        return new Random() {
            @Override
            public int nextInt(int bound) {
                return swaps[bound];
            }
        };
    }

    private static void equity() {
        // All non-heart opponent hands tie the board. Every remaining heart improves the flush.
        var flushBoard = new PokerEquity.Perspective(cards("Ac Kd"), cards("2h 4h 7h 9h Jh"), 1);
        var exact = PokerEquity.estimate(flushBoard, 990, new Random(17));
        check(exact.equals(new PokerEquity.Estimate(0, 666.0 / 990, 333.0 / 990)));
        check(exact.equals(PokerEquity.estimate(flushBoard, 3_000, new Random(21))));
        var sampled = PokerEquity.estimate(flushBoard, 989, new Random(17));
        check(sampled.win() == 0 && Math.abs(sampled.tie() - exact.tie()) < 0.05);

        var pocket = cards("2d 3h");
        var royal = cards("Tc Jc Qc Kc Ac");
        for (int opponents = 1; opponents <= 3; opponents++) {
            var view = new PokerEquity.Perspective(pocket, royal, opponents);
            var estimate = PokerEquity.estimate(view, 100, new Random(1));
            check(estimate.win() == 0 && estimate.tie() == 1);
            check(Math.abs(estimate.equity() - 1.0 / (opponents + 1)) < 1e-12);
        }
        var nuts = new PokerEquity.Perspective(cards("Ac Kc"), cards("Qc Jc Tc 3s 2d"), 3);
        check(PokerEquity.estimate(nuts, 100, new Random(2)).win() == 1);
        var headsUp = new PokerEquity.Perspective(cards("Ac Ad"), List.of(), 1);
        var multiway = new PokerEquity.Perspective(headsUp.hole(), headsUp.board(), 3);
        var result = PokerEquity.estimate(headsUp, 4_000, new Random(3));
        check(result.equity() > 0.81 && result.equity() < 0.88);
        check(result.equals(PokerEquity.estimate(headsUp, 4_000, new Random(3))));
        check(PokerEquity.estimate(multiway, 4_000, new Random(3)).equity() < result.equity());
        reject(() -> new PokerEquity.Perspective(pocket, cards("2d Jc Qc"), 1));
    }

    private static void equityIgnoresDeckOrder() {
        var firstDeck = new java.util.ArrayList<>(Card.deck());
        var secondDeck = new java.util.ArrayList<>(firstDeck);
        // Heads-up deal order is opponent, human, opponent, human.
        java.util.Collections.swap(secondDeck, 0, 10);
        java.util.Collections.swap(secondDeck, 2, 11);
        java.util.Collections.swap(secondDeck, 5, 20);
        var first = new Holdem(1, 100, deckOrder(firstDeck));
        var second = new Holdem(1, 100, deckOrder(secondDeck));
        first.startHand();
        second.startHand();
        check(first.hole(0).equals(second.hole(0)));
        check(!first.hole(1).equals(second.hole(1)));
        var firstView = new PokerEquity.Perspective(first.hole(0), first.board(), first.opponents(0));
        var secondView = new PokerEquity.Perspective(second.hole(0), second.board(), second.opponents(0));
        check(firstView.equals(secondView));
        check(PokerEquity.estimate(firstView, 2_000, new Random(14))
                .equals(PokerEquity.estimate(secondView, 2_000, new Random(14))));
        for (Holdem game : List.of(first, second)) {
            game.act(0, CALL, 0);
            game.act(1, CHECK, 0);
        }
        check(!first.board().equals(second.board()));
    }

    private static void bestFiveMatchesEnumeration() {
        var deck = new java.util.ArrayList<>(Card.deck());
        var random = new Random(123);
        for (int trial = 0; trial < 2_000; trial++) {
            java.util.Collections.shuffle(deck, random);
            var seven = deck.subList(0, 7);
            int best = 0;
            for (int first = 0; first < seven.size(); first++) {
                for (int second = first + 1; second < seven.size(); second++) {
                    var five = new java.util.ArrayList<>(seven);
                    five.remove(second);
                    five.remove(first);
                    best = Math.max(best, HandRank.evaluate(five));
                }
            }
            check(HandRank.evaluate(seven) == best);
        }
    }

    private static int rank(String cards) {
        return HandRank.evaluate(cards(cards));
    }

    private static List<Card> cards(String cards) {
        return Arrays.stream(cards.split(" ")).map(card ->
                new Card("23456789TJQKA".indexOf(card.charAt(0)) + 2,
                        Card.Suit.values()["cdhs".indexOf(card.charAt(1))])).toList();
    }

    private static void reject(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Expected rejection");
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
}
