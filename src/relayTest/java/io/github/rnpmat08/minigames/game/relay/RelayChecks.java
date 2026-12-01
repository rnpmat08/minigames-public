package io.github.rnpmat08.minigames.game.relay;

import io.github.rnpmat08.minigames.client.screen.RelayLayoutChecks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static io.github.rnpmat08.minigames.game.relay.RelayCard.Color.*;
import static io.github.rnpmat08.minigames.game.relay.RelayCard.Kind.*;
import static io.github.rnpmat08.minigames.game.relay.RelayCard.action;
import static io.github.rnpmat08.minigames.game.relay.RelayCard.number;
import static io.github.rnpmat08.minigames.game.relay.ColorRelay.Phase.*;
import static io.github.rnpmat08.minigames.game.relay.ColorRelay.ReactionAction.*;

public final class RelayChecks {
    private static final RelayCard RED_FIVE = number(RED, 5);
    private static final RelayCard BLUE_FIVE = number(BLUE, 5);
    private static final RelayCard GREEN_ONE = number(GREEN, 1);
    private static final RelayCard YELLOW_TWO = number(YELLOW, 2);
    private static final RelayCard RED_PLUS = action(RED, DRAW_TWO);
    private static final RelayCard BLUE_PLUS = action(BLUE, DRAW_TWO);
    private static final RelayCard PLUS_FOUR = action(null, DRAW_FOUR);
    private static final RelayCard COLOR_CARD = action(null, CHOOSE_COLOR);
    private static final ColorRelay.Delay MISS = new ColorRelay.Delay(1, 1, 1);
    private static final ColorRelay.Timing QUIET = new ColorRelay.Timing(8, 2, MISS, MISS);

    private RelayChecks() { }

    public static void main(String[] args) {
        deckAndOpening();
        matchingAndDraw();
        batches();
        reverseAndDrawnBatches();
        skipBatches();
        actionCards();
        chains();
        reactions();
        arbitration();
        consecutiveCalls();
        adaptiveMemory();
        balanceProduction();
        finishingAndExhaustion();
        ranking();
        botUsesPublicInformation();
        simulations(ColorRelay.Mode.QUICK);
        simulations(ColorRelay.Mode.RANKING);
        RelayLayoutChecks.verify();
        System.out.println("Color Relay rules, bots, snapshots and reaction layout checks passed.");
    }

    private static void deckAndOpening() {
        List<RelayCard> deck = RelayCard.deck();
        equal(deck.size(), 108, "Deck size");
        for (int id = 0; id < RelayCard.FACE_COUNT; id++) {
            RelayCard card = RelayCard.fromId(id);
            equal(card.id(), id, "Card ID round-trip");
            long copies = deck.stream().filter(card::equals).count();
            long expected = card.needsColor() ? 4 : card.kind() == NUMBER && card.number() == 0 ? 1 : 2;
            equal(copies, expected, "Card copies of " + card.label());
        }
        try {
            ColorRelay.numberedOpening(new ArrayList<>(List.of(action(RED, SKIP))), new Random(0));
            throw new AssertionError("Stock without a number must reject initialization");
        } catch (IllegalStateException expected) {
            equal(expected.getMessage(), "No numbered opening card remains after dealing", "Missing number diagnosis");
        }
        var number = number(RED, 4);
        for (var kind : RelayCard.Kind.values()) {
            if (kind == NUMBER) continue;
            var special = deck.stream().filter(card -> card.kind() == kind).findFirst().orElseThrow();
            var stock = new ArrayList<>(List.of(number, special));
            var random = new Random(0) {
                private int calls;
                @Override public int nextInt(int bound) {
                    equal(bound, 2, "Rejected card participates in each full reshuffle");
                    return calls++ == 0 ? 1 : 0;
                }
            };
            equal(ColorRelay.numberedOpening(stock, random), number, "Number opens after consecutive " + kind);
            equal(stock, List.of(special), "Rejected card stays in stock");
        }
        for (var mode : ColorRelay.Mode.values()) {
            for (int bots = 1; bots <= 3; bots++) {
                for (int seed = 0; seed < 260; seed++) {
                    var game = ColorRelay.start(bots, new Random(seed), QUIET, mode);
                    var view = game.view();
                    var snapshot = game.snapshot();
                    check(view.counts().size() == bots + 1 && view.counts().stream().allMatch(count -> count == 7),
                            "All players start with seven");
                    equal(snapshot.stock().size(), RelayCard.DECK_SIZE - 7 * (bots + 1) - 1, "Stock after deal");
                    equal(snapshot.discard().size(), 1, "One opening discard");
                    equal(view.top().kind(), NUMBER, "Numbered opening card");
                    equal(view.active(), view.top().color(), "Opening color");
                    check(view.actor() == 0 && view.direction() == 1 && view.penalty() == 0, "Normal opening turn");
                    var remaining = new ArrayList<>(deck);
                    snapshot.hands().forEach(hand -> hand.forEach(card -> check(remaining.remove(card), "Dealt card exists")));
                    snapshot.stock().forEach(card -> check(remaining.remove(card), "Stock card exists"));
                    check(remaining.remove(view.top()) && remaining.isEmpty(), "Exact deck conserved");
                }
            }
        }
        expectInvalid(() -> ColorRelay.start(0, new Random(0), QUIET));
        expectInvalid(() -> ColorRelay.start(4, new Random(0), QUIET));
        var legacyStock = new ArrayList<>(RelayCard.deck(true));
        var top = number(RED, 4);
        legacyStock.remove(top);
        legacyStock.remove(RED_FIVE);
        legacyStock.remove(BLUE_FIVE);
        var legacy = new ColorRelay.Snapshot(List.of(List.of(RED_FIVE), List.of(BLUE_FIVE)),
                legacyStock, List.of(top), new ColorRelay.Turn(0, 1, RED, PLAY, -1, false, 0, -1, 0, 2),
                null, "");
        var resumed = ColorRelay.restore(legacy, new Random(0), QUIET);
        equal(resumed.snapshot(), legacy, "Legacy deck is preserved on restore");
        check(resumed.play(0, 0), "Legacy deck can finish the round");

        var nines = fixture(top, List.of(number(RED, 9), number(BLUE, 9)), List.of(GREEN_ONE));
        check(nines.playBatch(0, List.of(0, 1)) && nines.view().top().equals(number(BLUE, 9)),
                "A nine can start and finish a cross-color batch");
    }

    private static void matchingAndDraw() {
        var game = fixture(RED_FIVE, List.of(BLUE_FIVE, number(RED, 8), GREEN_ONE, PLUS_FOUR),
                List.of(number(RED, 4), number(BLUE, 8), number(GREEN, 5), number(YELLOW, 7)));
        equal(game.legalIndexes(0), List.of(0, 1), "Match by color or number, reject +4 while holding active color");
        check(!game.play(1, 0) && !game.play(0, -1) && !game.play(0, 96) && !game.pass(0), "Reject illegal inputs");
        check(game.play(0, 0), "Off-color number play");
        equal(game.view().top(), BLUE_FIVE, "New top");
        equal(game.view().active(), BLUE, "Off-color number adopts played color");
        check(game.view().message().contains("Blue is active"), "Public explanation");
        equal(game.legalIndexes(1), List.of(1, 2), "Match blue or number five");
        var legacy = game.snapshot();
        var turn = legacy.turn();
        var oldColor = new ColorRelay.Turn(turn.actor(), turn.direction(), RED, turn.phase(), turn.selected(),
                turn.playedFromDraw(), turn.penalty(), turn.winner(), turn.dryPasses(), turn.botWait());
        var migrated = ColorRelay.restore(new ColorRelay.Snapshot(legacy.hands(), legacy.stock(), legacy.discard(),
                oldColor, legacy.reaction(), "Red stays active."), new Random(22), QUIET);
        equal(migrated.view().active(), BLUE, "Existing save adopts the top number's color");

        var drawn = fixture(RED_FIVE, List.of(BLUE_FIVE, GREEN_ONE, number(RED, 6)), List.of(YELLOW_TWO));
        var snapshot = drawn.snapshot();
        var stock = new ArrayList<>(snapshot.stock());
        stock.remove(COLOR_CARD);
        stock.add(COLOR_CARD);
        drawn = restore(snapshot, stock, snapshot.discard(), QUIET, 12);
        check(drawn.draw(0) && drawn.phase() == DRAWN && !drawn.draw(0), "One draw");
        equal(drawn.legalIndexes(0), List.of(3), "Only drawn card eligible");
        check(!drawn.play(0, 0) && drawn.play(0, 3) && drawn.cancelColor(0), "Post-draw color selection can be canceled");
        check(drawn.phase() == DRAWN && drawn.pass(0) && drawn.view().actor() == 1, "Pass ends drawn turn");

        var legalDraw = fixture(RED_FIVE, List.of(BLUE_FIVE, GREEN_ONE), List.of(YELLOW_TWO));
        var beforeDraw = legalDraw.snapshot();
        stock = new ArrayList<>(beforeDraw.stock());
        stock.remove(number(RED, 2));
        stock.add(number(RED, 2));
        legalDraw = restore(beforeDraw, stock, beforeDraw.discard(), QUIET, 11);
        check(legalDraw.draw(0) && legalDraw.play(0, 2) && legalDraw.phase() == PLAY && legalDraw.view().actor() == 1,
                "Immediately play the card just drawn");
    }

    private static void batches() {
        var game = fixture(number(RED, 4), List.of(RED_FIVE, BLUE_FIVE, GREEN_ONE, COLOR_CARD), List.of(YELLOW_TWO));
        var original = game.snapshot();
        for (var invalid : List.of(List.of(1, 0), List.of(0, 0), List.of(0, 2), List.of(0, 3), List.of(0, 96))) {
            check(!game.playBatch(0, invalid), "Reject invalid ordered batch " + invalid);
            equal(game.snapshot(), original, "Invalid batch leaves the whole state unchanged");
        }
        check(!game.playBatch(1, List.of(0, 1)) && game.draw(0) && !game.playBatch(0, List.of(0, 1)),
                "Batch blocked off turn and when it omits the drawn card");
        var stack = fixture(RED_PLUS, List.of(RED_FIVE, BLUE_FIVE), List.of(YELLOW_TWO));
        check(!stack.playBatch(0, List.of(0, 1)), "Batch blocked during a stack");
        var greenFive = number(GREEN, 5);
        var relay = fixture(number(RED, 4), List.of(BLUE_FIVE, greenFive, RED_FIVE, COLOR_CARD), List.of(YELLOW_TWO));
        check(relay.playBatch(0, List.of(2, 1, 0)) && relay.view().actor() == 1 && relay.phase() == REACTION,
                "Three-card batch advances once and triggers LAST CARD from four");
        equal(relay.snapshot().discard(), List.of(number(RED, 4), RED_FIVE, greenFive, BLUE_FIVE), "Discard play order");
        equal(relay.view().active(), BLUE, "Last selected card sets active color");
        var duplicates = fixture(number(BLUE, 4), List.of(BLUE_FIVE, BLUE_FIVE), List.of(YELLOW_TWO));
        check(duplicates.playBatch(0, List.of(1, 0)) && duplicates.phase() == FINISHED
                && duplicates.view().winner() == 0 && duplicates.view().prompt() == null,
                "Distinct copies of identical cards can win in one batch");
    }

    private static void reverseAndDrawnBatches() {
        var red = action(RED, REVERSE);
        var blue = action(BLUE, REVERSE);
        var green = action(GREEN, REVERSE);
        for (int seats = 2; seats <= 4; seats++) {
            for (int size = 2; size <= 3; size++) {
                var hands = new ArrayList<List<RelayCard>>();
                hands.add(List.of(red, blue, green, GREEN_ONE));
                for (int seat = 1; seat < seats; seat++) hands.add(List.of(number(YELLOW, seat)));
                var game = fixture(number(RED, 4), hands.toArray(List[]::new));
                var original = game.snapshot();
                check(!game.playBatch(0, List.of(1, 0)) && game.snapshot().equals(original), "Illegal Reverse opener is atomic");
                check(game.playBatch(0, List.of(0, 1, 2).subList(0, size)), "Legal Reverse batch");
                var view = game.view();
                equal(view.direction(), size == 2 ? 1 : -1, "Reverse batch parity");
                equal(view.actor(), size == 2 ? 1 : seats == 2 ? 0 : seats - 1, "Reverse batch successor");
                equal(view.active(), size == 2 ? BLUE : GREEN, "Reverse batch ending color");
                equal(view.discardCount(), size + 1, "Reverse batch discard count");
                equal(game.phase(), size == 2 ? PLAY : REACTION, "Reverse batch LAST CARD trigger");
                equal(ColorRelay.restore(game.snapshot(), new Random(5), QUIET).view(), view, "Reverse batch snapshot");
            }
        }
        var game = fixture(number(RED, 4), List.of(BLUE_FIVE, GREEN_ONE), List.of(YELLOW_TWO));
        var saved = game.snapshot();
        var stock = new ArrayList<>(saved.stock());
        stock.remove(RED_FIVE);
        stock.add(RED_FIVE);
        game = restore(saved, stock, saved.discard(), QUIET, 3);
        check(game.draw(0) && game.view().stockCount() == stock.size() - 1, "Draw decrements public stock");
        var drawn = game.snapshot();
        for (var invalid : List.of(List.of(0, 2), List.of(2, 2), List.of(2, 1))) {
            check(!game.playBatch(0, invalid) && drawn.equals(game.snapshot()), "Reject invalid drawn batch atomically");
        }
        check(ColorRelay.restore(drawn, new Random(3), QUIET).pass(0), "Pass survives a mid-draw restore");
        check(game.playBatch(0, List.of(2, 0)) && game.phase() == REACTION && game.view().actor() == 1,
                "Batch led by drawn number opens LAST CARD and advances once");
        equal(game.view().active(), BLUE, "Drawn batch ending color");
        equal(game.view().discardCount(), 3, "Drawn batch discard count");
    }

    private static void skipBatches() {
        var red = action(RED, SKIP);
        var blue = action(BLUE, SKIP);
        var hand = List.of(red, blue, GREEN_ONE);
        var top = number(RED, 4);
        var two = fixture(top, hand, List.of(YELLOW_TWO));
        var before = two.snapshot();
        check(!two.playBatch(0, List.of(1, 0)) && two.snapshot().equals(before), "Illegal Skip opener is atomic");
        check(two.view().nextAfterSkips(2) == 0 && two.playBatch(0, List.of(0, 1))
                && two.view().actor() == 0 && two.view().active() == BLUE && two.phase() == REACTION,
                "Even Skip batch retains the heads-up turn and triggers LAST CARD");
        var four = fixture(top, hand, List.of(YELLOW_TWO), List.of(number(GREEN, 2)), List.of(number(BLUE, 2)));
        check(four.view().nextAfterSkips(2) == 3 && four.playBatch(0, List.of(0, 1))
                && four.view().actor() == 3 && four.view().direction() == 1, "Two Skips move past two opponents");
        var ranking = ranked(fixture(top, List.of(number(RED, 1)), hand, List.of(YELLOW_TWO)));
        check(ranking.play(0, 0) && ranking.view().round().standings().equals(List.of(0)),
                "First ranked seat finishes");
        check(ranking.view().nextAfterSkips(2) == 1 && ranking.playBatch(1, List.of(0, 1))
                && ranking.view().actor() == 1, "Ranked play with two active players retains the actor");
    }

    private static void actionCards() {
        var skip = fixture(RED_FIVE, List.of(action(RED, SKIP), BLUE_FIVE, GREEN_ONE),
                List.of(YELLOW_TWO), List.of(number(GREEN, 8)));
        check(skip.view().next() == 1 && skip.view().nextAfterSkip() == 2, "Server previews the normal and skipped seats");
        check(skip.play(0, 0) && skip.view().actor() == 2 && skip.view().message().contains("Skipped Mica"),
                "Skip advances two seats");
        var reverse = fixture(RED_FIVE, List.of(action(RED, REVERSE), BLUE_FIVE, GREEN_ONE),
                List.of(YELLOW_TWO), List.of(number(GREEN, 8)));
        check(reverse.play(0, 0) && reverse.view().actor() == 2 && reverse.view().direction() == -1,
                "Multiplayer reverse changes direction");
        var two = fixture(RED_FIVE, List.of(action(RED, REVERSE), BLUE_FIVE, GREEN_ONE), List.of(YELLOW_TWO));
        check(two.view().nextAfterReverse() == 0 && two.view().nextAfterSkip() == 0,
                "Two-player Skip and Reverse preview the current player");
        check(two.play(0, 0) && two.view().actor() == 0 && two.view().direction() == -1, "Duel reverse acts like skip");
        check(reverse.view().next() == 1, "NEXT follows the committed reverse direction");
        var symbol = fixture(action(RED, SKIP), List.of(action(BLUE, SKIP), BLUE_FIVE, GREEN_ONE), List.of(YELLOW_TWO));
        check(symbol.play(0, 0) && symbol.view().active() == BLUE, "Symbol match sets action color");
        var choice = fixture(RED_FIVE, List.of(COLOR_CARD, BLUE_FIVE, GREEN_ONE), List.of(YELLOW_TWO));
        check(choice.play(0, 0) && choice.phase() == COLOR && choice.view().hand().size() == 3,
                "Stage a color choice before committing");
        check(!choice.chooseColor(1, GREEN) && !choice.draw(0) && !choice.chooseColor(0, null),
                "Only the player may finish a staged choice");
        check(choice.chooseColor(0, GREEN) && choice.view().active() == GREEN && choice.view().actor() == 1,
                "Chosen color becomes active");
    }

    private static void chains() {
        var game = fixture(RED_FIVE, List.of(RED_PLUS, BLUE_FIVE, GREEN_ONE), List.of(BLUE_PLUS, PLUS_FOUR, COLOR_CARD),
                List.of(action(YELLOW, DRAW_TWO), YELLOW_TWO, number(RED, 1)), List.of(GREEN_ONE, BLUE_FIVE));
        check(game.play(0, 0) && game.view().penalty() == 2, "Start +2 chain");
        check(game.view().next() == 2, "Draw stack responder is current; following seat is NEXT");
        equal(game.legalIndexes(1), List.of(0), "Reject +4 and color choice on +2");
        check(game.play(1, 0) && game.view().penalty() == 4 && game.view().active() == BLUE, "Stack off-color +2");
        check(game.play(2, 0) && game.view().penalty() == 6, "Third stack doubles again");
        check(game.draw(3) && game.view().actor() == 0 && game.view().counts().get(3) == 8
                && game.view().penalty() == 0, "Take total and lose turn");

        var fours = fixture(RED_FIVE, List.of(PLUS_FOUR, GREEN_ONE, YELLOW_TWO), List.of(PLUS_FOUR, BLUE_PLUS, GREEN_ONE),
                List.of(PLUS_FOUR, YELLOW_TWO, number(RED, 1)), List.of(PLUS_FOUR, number(BLUE, 0)));
        check(fours.play(0, 0) && fours.chooseColor(0, BLUE), "Start +4 with declared blue");
        equal(fours.legalIndexes(1), List.of(), "Matching declared color blocks +4, +2 cannot stack");
        check(!fours.play(1, 0) && fours.draw(1) && fours.view().counts().get(1) == 7, "Illegal +4 rejected and penalty paid");
        check(fours.play(2, 0) && fours.chooseColor(2, RED) && fours.play(3, 0) && fours.chooseColor(3, YELLOW)
                && fours.view().penalty() == 8 && fours.phase() == REACTION, "Legal +4 stack and simultaneous last-card pause");
        check(!fours.draw(0) && fours.react(0, fours.view().catchContext(), CATCH), "Stack paused until catch");
        check(fours.view().actor() == 0 && fours.view().penalty() == 8 && fours.view().counts().get(3) == 3
                && fours.draw(0) && fours.view().counts().getFirst() == 10, "Catch preserves the stack");
    }

    private static void reactions() {
        var game = fixture(RED_FIVE, List.of(BLUE_FIVE, GREEN_ONE), List.of(YELLOW_TWO), List.of(number(GREEN, 8)));
        check(game.view().prompt() == null && !game.react(0, UUID.randomUUID(), DECLARE), "Premature declaration rejected");
        check(game.play(0, 0) && game.phase() == REACTION && game.view().hand().size() == 1, "Exactly 2 to 1 triggers");
        var id = game.view().prompt().id();
        check(!game.react(-1, id, CATCH) && !game.react(1, id, DECLARE) && !game.react(0, id, CATCH)
                && !game.react(0, UUID.randomUUID(), DECLARE), "Check role, seat and token");
        check(game.react(0, id, DECLARE) && game.react(1, id, CATCH) && !game.react(1, id, CATCH)
                && game.view().counts().getFirst() == 1, "Same-tick catch is protected once");

        var catches = fixture(RED_FIVE, List.of(BLUE_FIVE, GREEN_ONE), List.of(YELLOW_TWO));
        check(catches.play(0, 0), "Begin catch case");
        id = catches.view().prompt().id();
        check(catches.react(1, id, CATCH) && catches.view().counts().getFirst() == 3
                && !catches.react(0, id, DECLARE) && !catches.react(1, id, CATCH), "Catch wins and adds two only once");

        var expires = fixture(RED_FIVE, List.of(BLUE_FIVE, GREEN_ONE), List.of(YELLOW_TWO));
        expires.play(0, 0);
        var original = expires.view().prompt();
        for (int i = 1; i < QUIET.reactionTicks(); i++) {
            check(!expires.tick(), "Still reacting before deadline");
            var current = expires.view().prompt();
            check(current.position() == original.position() && current.id().equals(original.id())
                    && current.remaining() == original.duration() - i, "Position fixed while countdown ticks");
        }
        check(expires.tick() && expires.view().prompt() == null && expires.view().counts().getFirst() == 1
                && !expires.react(0, original.id(), DECLARE), "Expiry without penalty");

        var timing = new ColorRelay.Timing(9, 2, new ColorRelay.Delay(3, 3, 0), new ColorRelay.Delay(3, 3, 0));
        var fixture = fixture(RED_FIVE, List.of(BLUE_FIVE, GREEN_ONE), List.of(number(RED, 3), YELLOW_TWO),
                List.of(number(GREEN, 8), number(BLUE, 1)));
        var positions = new HashSet<Integer>();
        var botPositions = new HashSet<Integer>();
        var tokens = new HashSet<UUID>();
        int distinctParticipantSamples = 0;
        for (int seed = 0; seed < 70; seed++) {
            var round = ColorRelay.restore(fixture.snapshot(), new Random(seed), timing);
            round.play(0, 0);
            positions.add(round.view().prompt().position());
            var reaction = round.snapshot().reaction();
            botPositions.add(reaction.botPositions().getFirst());
            if (!reaction.botPositions().getFirst().equals(reaction.botPositions().getLast())
                    && reaction.botPositions().getFirst() != round.view().prompt().position()) distinctParticipantSamples++;
            tokens.add(round.view().prompt().id());
        }
        check(positions.size() > 50 && tokens.size() == 70, "Fresh positions and unique tokens");
        check(botPositions.size() > 50 && distinctParticipantSamples > 65, "Independent participant positions");
        var botCatch = ColorRelay.restore(fixture.snapshot(), new Random(1), timing);
        botCatch.play(0, 0);
        check(!botCatch.tick() && !botCatch.tick(), "Bots cannot catch instantly");
        var saved = botCatch.snapshot();
        botCatch = ColorRelay.restore(saved, new Random(456), timing);
        equal(botCatch.snapshot(), saved, "Save and restore event, countdown, schedules and position");
        check(botCatch.tick() && botCatch.view().message().contains("Mica caught"), "Equal-delay bot ties resolve by seat");

        var botDeclares = fixture(RED_FIVE, List.of(RED_FIVE), List.of(number(RED, 3), YELLOW_TWO),
                List.of(GREEN_ONE, number(BLUE, 1)));
        var quietCatch = new ColorRelay.Timing(9, 2, timing.declaration(), MISS);
        botDeclares = withActor(botDeclares.snapshot(), 1, quietCatch);
        check(!botDeclares.tick() && botDeclares.tick() && botDeclares.phase() == REACTION
                && botDeclares.view().prompt() == null, "Bot turn is paced and has no player-facing prompt");
        var beforeCatch = botDeclares.snapshot();
        check(!botDeclares.tick() && !botDeclares.tick() && botDeclares.tick()
                && botDeclares.view().message().contains("Mica called"), "Delayed bot declaration");
        var humanCatch = ColorRelay.restore(beforeCatch, new Random(500), quietCatch);
        check(!humanCatch.tick() && humanCatch.react(0, humanCatch.view().catchContext(), CATCH)
                && humanCatch.view().counts().get(1) == 3, "Human can beat a scheduled bot");
        var forgets = withActor(fixture(RED_FIVE, List.of(RED_FIVE), List.of(number(RED, 3), YELLOW_TWO)).snapshot(), 1, QUIET);
        check(!forgets.tick() && forgets.tick() && forgets.phase() == REACTION, "Forgetful bot opens a reaction");
        check(forgets.snapshot().reaction().botDelays().get(1) == -1, "Forgetful bot never schedules a declaration");
        for (int elapsed = 1; elapsed < QUIET.reactionTicks(); elapsed++) check(!forgets.tick(), "No forced bot declaration");
        check(forgets.tick() && forgets.view().round().notice() == null && forgets.view().counts().get(1) == 1,
                "Deadline expires independently of bot memory");

        var staged = fixture(RED_FIVE, List.of(COLOR_CARD, GREEN_ONE), List.of(YELLOW_TWO));
        check(staged.play(0, 0) && staged.view().prompt() == null && staged.chooseColor(0, RED)
                && staged.view().prompt() != null, "Reaction begins only after committing color choice");

        var successive = fixture(RED_FIVE, List.of(RED_PLUS, BLUE_FIVE), List.of(BLUE_PLUS, GREEN_ONE));
        check(successive.play(0, 0), "First event");
        var old = successive.view().prompt().id();
        check(successive.react(0, old, DECLARE) && successive.play(1, 0), "Second event");
        var current = successive.view().catchContext();
        check(!old.equals(current) && !successive.react(0, old, CATCH) && successive.react(0, current, CATCH),
                "An old event cannot resolve a newer event");
    }

    private static void arbitration() {
        var timing = new ColorRelay.Timing(8, 100, MISS, MISS, 4, false);
        var fixture = fixture(RED_FIVE, List.of(BLUE_FIVE, GREEN_ONE), List.of(YELLOW_TWO), List.of(number(GREEN, 8)));
        var before = startCall(fixture, timing);
        var id = before.view().catchContext();
        check(before.react(2, id, CATCH) && before.react(1, id, CATCH) && !before.react(2, id, CATCH),
                "First catch is held and multiple distinct opponents can call");
        check(before.view().prompt() != null && before.view().round().notice() == null
                && before.view().counts().getFirst() == 1, "Pending catch is hidden and no penalty has been applied");
        advanceTicks(before, 4);
        before = ColorRelay.restore(before.snapshot(), new Random(33), timing);
        check(before.react(0, id, DECLARE) && before.view().round().notice().outcome() == ColorRelay.CallOutcome.SIMULTANEOUS
                && before.view().counts().equals(List.of(1, 1, 1)), "Declaration at exact pre-call boundary is protected after reload");

        var sustained = startCall(fixture, timing);
        id = sustained.view().catchContext();
        check(sustained.react(2, id, CATCH) && sustained.react(1, id, CATCH), "Two same-tick catches");
        advanceTicks(sustained, 5);
        check(!sustained.react(0, id, DECLARE) && sustained.view().round().notice().catcher() == 2
                && sustained.view().counts().equals(List.of(3, 1, 1)), "Outside the window, first caller wins and penalty occurs once");

        var after = startCall(fixture, timing);
        id = after.view().catchContext();
        check(after.react(0, id, DECLARE), "Successful declaration");
        advanceTicks(after, 4);
        check(after.react(1, id, CATCH) && !after.react(1, id, CATCH)
                && after.view().round().notice().outcome() == ColorRelay.CallOutcome.SIMULTANEOUS,
                "Post-declaration boundary is inclusive and duplicates are rejected");
        advanceTicks(after, 1);
        check(after.react(1, id, CATCH) && after.view().counts().equals(List.of(1, 3, 1))
                && after.view().round().notice().outcome() == ColorRelay.CallOutcome.FALSE_CATCH,
                "A new call outside protection is false");

        var boundary = startCall(fixture, timing);
        id = boundary.view().catchContext();
        advanceTicks(boundary, 7);
        check(boundary.react(1, id, CATCH), "Catch on the last eligible tick");
        advanceTicks(boundary, 1);
        check(boundary.react(2, id, CATCH) && boundary.view().counts().get(2) == 1
                && !boundary.react(2, id, CATCH), "Nearly simultaneous second catch carries no penalty after the cutoff");
        advanceTicks(boundary, 3);
        check(boundary.react(0, id, DECLARE) && boundary.view().counts().getFirst() == 1,
                "Pending arbitration carries through the deadline without shortening its tolerance");
        var closed = startCall(fixture, timing);
        id = closed.view().catchContext();
        advanceTicks(closed, 8);
        check(closed.react(1, id, CATCH) && closed.view().counts().equals(List.of(1, 3, 1)),
                "A first catch at the cutoff is a false call even while declaration remains open");
        var expired = startCall(fixture, timing);
        id = expired.view().catchContext();
        advanceTicks(expired, 12);
        check(expired.phase() == PLAY && expired.view().round().notice() == null
                && !expired.react(0, id, DECLARE) && expired.react(1, id, CATCH)
                && expired.view().counts().equals(List.of(1, 3, 1)), "Unnoticed hand is forgiven, late call draws");

        var emptyStock = new ArrayList<>(RelayCard.deck());
        emptyStock.remove(RED_FIVE);
        emptyStock.remove(BLUE_FIVE);
        emptyStock.remove(GREEN_ONE);
        var saved = fixture.snapshot();
        var scarce = ColorRelay.restore(new ColorRelay.Snapshot(List.of(List.of(BLUE_FIVE, GREEN_ONE), emptyStock),
                List.of(), saved.discard(), saved.turn(), null, ""), new Random(50), timing);
        check(scarce.play(0, 0) && scarce.react(1, scarce.view().catchContext(), CATCH), "Catch with empty stock");
        advanceTicks(scarce, 5);
        check(scarce.view().round().notice().drawn() == 1 && scarce.view().counts().getFirst() == 2
                && scarce.snapshot().discard().equals(List.of(BLUE_FIVE)), "Only available cards are drawn and the top stays visible");
        ColorRelay.restore(scarce.snapshot(), new Random(51), timing);
    }

    private static ColorRelay startCall(ColorRelay fixture, ColorRelay.Timing timing) {
        var game = ColorRelay.restore(fixture.snapshot(), new Random(21), timing);
        check(game.play(0, 0), "Open call fixture");
        return game;
    }

    private static void consecutiveCalls() {
        var game = fixture(number(RED, 4), List.of(RED_FIVE, GREEN_ONE),
                List.of(BLUE_FIVE, YELLOW_TWO));
        check(game.play(0, 0), "First LAST CARD play");
        var first = game.view().catchContext();
        check(game.react(0, first, DECLARE), "First declaration");
        var firstNotice = game.view().round().notice();
        check(game.play(1, 0), "Second LAST CARD play");
        var second = game.view().catchContext();
        check(!first.equals(second) && game.view().round().notice().equals(firstNotice),
                "The next prompt keeps the earlier outcome visible");
        var before = game.snapshot();
        check(!game.react(0, first, CATCH) && !game.react(0, first, DECLARE)
                && before.equals(game.snapshot()), "Retired context cannot affect the next event");
        check(game.react(0, second, CATCH) && !game.react(0, second, CATCH)
                && game.view().counts().equals(List.of(1, 3)), "New event charges its declarer exactly once");
    }

    private static void advanceTicks(ColorRelay game, int ticks) {
        for (int i = 0; i < ticks; i++) game.tick();
    }

    private static void adaptiveMemory() {
        var fixture = fixture(RED_FIVE, List.of(RED_FIVE), List.of(number(RED, 3), YELLOW_TWO));
        var timing = new ColorRelay.Timing(60, 2, MISS, MISS, 4, false);
        var caught = withActor(fixture.snapshot(), 1, timing);
        advanceTicks(caught, 2);
        check(caught.react(0, caught.view().catchContext(), CATCH), "Human catches forgetful bot");
        advanceTicks(caught, 5);
        check(caught.snapshot().calls().memory().get(1) == 1, "A caught bot learns");
        var base = withActor(fixture.snapshot(), 1, ColorRelay.Timing.DEFAULT).snapshot();
        var rng = new Random(83);
        int firstMiss = 0, learnedMiss = 0, firstDelay = 0, learnedDelay = 0;
        for (int i = 0; i < 700; i++) {
            long seed = rng.nextLong();
            for (int learned : new int[]{0, 4}) {
                var calls = new ColorRelay.Calls(ColorRelay.Calls.INITIAL, 0, -1, 0, 0, null, List.of(0, learned, 0, 0));
                var game = ColorRelay.restore(new ColorRelay.Snapshot(base.hands(), base.stock(), base.discard(), base.turn(),
                        null, "", base.round(), calls), new Random(seed), ColorRelay.Timing.DEFAULT);
                check(game.play(1, 0), "Bot reaches one card in memory fixture");
                int delay = game.snapshot().reaction().botDelays().get(1);
                if (learned == 0) {
                    if (delay < 0) firstMiss++; else firstDelay += delay;
                } else if (delay < 0) learnedMiss++; else learnedDelay += delay;
            }
        }
        check(firstMiss > 35 && firstMiss < 100 && learnedMiss < firstMiss / 2
                && learnedDelay * (700 - firstMiss) < firstDelay * (700 - learnedMiss),
                "Bot memory reduces missed declarations and expected delay");
    }

    private static void balanceProduction() {
        int[] results = new int[ColorRelay.CallOutcome.values().length];
        int elapsed = 0, botWins = 0, botFinishes = 0, windows = 0, botWindows = 0;
        int botDeclarations = 0, botCaught = 0, previouslyCaughtWinners = 0;
        for (int seed = 0; seed < 180; seed++) {
            var mode = seed % 2 == 0 ? ColorRelay.Mode.QUICK : ColorRelay.Mode.RANKING;
            var game = ColorRelay.start(1 + seed % 3, new Random(seed), ColorRelay.Timing.DEFAULT, mode);
            UUID observed = null, announced = null;
            var outcomes = new HashMap<UUID, ColorRelay.CatchNotice>();
            int age = 0;
            for (int tick = 0; tick < 20000 && game.phase() != FINISHED; tick++) {
                elapsed++;
                var view = game.view();
                if (view.phase() == REACTION) {
                    if (!view.catchContext().equals(observed)) {
                        observed = view.catchContext();
                        age = 0;
                        windows++;
                        if (view.prompt() == null) botWindows++;
                    }
                    age++;
                    if (!view.round().standings().contains(0) && view.prompt() != null && age == 13 + seed % 18 && seed % 9 != 0) {
                        game.react(0, observed, DECLARE);
                    } else if (!view.round().standings().contains(0) && view.prompt() == null && age == 18 + seed % 15
                            && seed % 4 != 0) game.react(0, observed, CATCH);
                } else if (view.actor() == 0) {
                    if (view.phase() == COLOR) game.chooseColor(0, RelayBot.preferredColor(view.hand(), view.active()));
                    else if (!view.legal().isEmpty()) game.play(0, view.legal().getFirst());
                    else if (view.phase() == DRAWN) game.pass(0);
                    else game.draw(0);
                }
                game.tick();
                var updated = game.view();
                var note = updated.round().notice();
                if (note != null && !note.id().equals(announced)) {
                    announced = note.id();
                    if (note.outcome() == ColorRelay.CallOutcome.FALSE_CATCH) results[note.outcome().ordinal()]++;
                    else outcomes.put(updated.catchContext(), note);
                }
            }
            for (var note : outcomes.values()) {
                results[note.outcome().ordinal()]++;
                if (note.caught() == 0) continue;
                if (note.outcome() == ColorRelay.CallOutcome.CAUGHT) botCaught++;
                else botDeclarations++;
            }
            check(game.phase() == FINISHED, "Production game finishes for seed " + seed);
            int winner = game.view().winner();
            if (winner > 0) {
                botWins++;
                if (game.snapshot().calls().memory().get(winner) > 0) previouslyCaughtWinners++;
            }
            if (mode == ColorRelay.Mode.RANKING) botFinishes += game.view().round().standings().stream()
                    .filter(seat -> seat != 0 && game.view().counts().get(seat) == 0).count();
        }
        check(botWins > 45 && previouslyCaughtWinners > 10 && botCaught > 0 && botDeclarations > botCaught
                && results[ColorRelay.CallOutcome.FALSE_CATCH.ordinal()] > 0
                && results[ColorRelay.CallOutcome.SIMULTANEOUS.ordinal()] > 0, "Production reactions are varied and bots can win");
        System.out.printf("LAST CARD balance (180 rounds): %d windows (%d bot), %s [caught, declared, simultaneous, false], "
                        + "%d bot declarations/protections, %d bot catches received, %.1fs mean active play, %d bot wins, "
                        + "%d previously caught winners, %d bot empty-hand finishes in Ranking%n",
                windows, botWindows, java.util.Arrays.toString(results), botDeclarations, botCaught,
                elapsed / 3600.0, botWins, previouslyCaughtWinners, botFinishes);
    }

    private static void botUsesPublicInformation() {
        var bot = List.of(number(RED, 2), BLUE_FIVE, RED_PLUS, COLOR_CARD);
        var first = withActor(fixture(RED_FIVE, List.of(number(GREEN, 8), YELLOW_TWO), bot).snapshot(), 1, QUIET);
        var second = withActor(fixture(RED_FIVE, List.of(number(RED, 8), number(RED, 7)), bot).snapshot(), 1, QUIET);
        for (int i = 0; i < QUIET.botMoveTicks(); i++) {
            first.tick();
            second.tick();
        }
        equal(first.view().top(), second.view().top(), "Bot choice unaffected by hidden human cards");
        equal(first.snapshot().hands().get(1), second.snapshot().hands().get(1),
                "Bot choice unaffected by hidden stock differences");
        check(!first.view().top().equals(RED_FIVE), "Bot makes a legal play");
    }

    private static void finishingAndExhaustion() {
        var normal = fixture(RED_FIVE, List.of(BLUE_FIVE), List.of(YELLOW_TWO));
        check(normal.play(0, 0) && normal.phase() == FINISHED && normal.view().winner() == 0
                && normal.view().prompt() == null && !normal.draw(1), "Win with number card");
        var reverse = fixture(RED_FIVE, List.of(action(RED, REVERSE)), List.of(YELLOW_TWO));
        check(reverse.play(0, 0) && reverse.phase() == FINISHED && reverse.view().direction() == -1, "Win resolves final reverse");
        var lastStack = fixture(RED_PLUS, List.of(BLUE_PLUS), List.of(YELLOW_TWO));
        check(lastStack.play(0, 0) && lastStack.phase() == FINISHED && lastStack.view().penalty() == 0
                && lastStack.view().counts().get(1) == 5, "Last-card stack is paid before finishing");
        equal(ColorRelay.start(1, new Random(100), QUIET).view().counts(), List.of(7, 7), "Restart deals clean hands");

        var game = fixture(RED_FIVE, List.of(BLUE_FIVE, GREEN_ONE), List.of(YELLOW_TWO));
        var saved = game.snapshot();
        var discard = new ArrayList<>(saved.stock());
        discard.add(RED_FIVE);
        game = restore(saved, List.of(), discard, QUIET, 2);
        check(game.draw(0) && game.snapshot().discard().equals(List.of(RED_FIVE))
                && game.snapshot().stock().size() == discard.size() - 2, "Shuffle discard while preserving the top");

        var shortStock = new ArrayList<>(RelayCard.deck());
        shortStock.remove(RED_PLUS);
        shortStock.remove(BLUE_PLUS);
        shortStock.remove(YELLOW_TWO);
        var depleted = new ColorRelay.Snapshot(List.of(shortStock, List.of(YELLOW_TWO)), List.of(),
                List.of(BLUE_PLUS, RED_PLUS), new ColorRelay.Turn(1, 1, RED, PLAY, -1, false, 4, -1, 0, 2), null, "");
        var limited = ColorRelay.restore(depleted, new Random(4), QUIET);
        check(limited.draw(1) && limited.view().counts().get(1) == 2 && limited.view().actor() == 0
                && limited.view().penalty() == 0, "Short stock pays what it can and advances");
        expectInvalid(() -> restore(saved, List.of(), saved.discard(), QUIET, 1));
    }

    private static void ranking() {
        var stacking = ranked(fixture(RED_FIVE, List.of(RED_PLUS), List.of(BLUE_PLUS), List.of(YELLOW_TWO)));
        check(stacking.play(0, 0) && stacking.view().round().standings().equals(List.of(0))
                && stacking.view().actor() == 1 && stacking.view().next() == 2 && stacking.view().penalty() == 2,
                "A final draw card ranks the player and leaves its stack in play");
        check(!stacking.draw(0) && !stacking.play(0, 0), "Finished player cannot act");
        var reloaded = ColorRelay.restore(stacking.snapshot(), new Random(7), QUIET);
        equal(reloaded.snapshot(), stacking.snapshot(), "Ranked stack and order survive reload");
        check(reloaded.play(1, 0) && reloaded.phase() == FINISHED && reloaded.view().penalty() == 0
                && reloaded.view().round().standings().equals(List.of(0, 1, 2))
                && reloaded.view().counts().equals(List.of(0, 0, 5)) && reloaded.view().next() == -1,
                "Last active player pays accumulated final stack before complete standings");

        var turns = ranked(fixture(RED_FIVE, List.of(BLUE_FIVE),
                List.of(action(BLUE, REVERSE), number(BLUE, 1)), List.of(YELLOW_TWO)));
        check(turns.play(0, 0) && turns.view().nextAfterReverse() == 1
                && turns.play(1, 0) && turns.view().next() == 1 && turns.view().direction() == -1,
                "Reverse with two active seats repeats its actor during the reaction");
        var context = turns.view().catchContext();
        check(!turns.react(0, context, CATCH) && turns.react(2, context, CATCH),
                "Finished human spectates and another active player can catch");
        var notice = turns.view().round().notice();
        check(notice.catcher() == 2 && notice.caught() == 1 && notice.drawn() == 2, "Catch feedback identifies penalty");
        for (int i = 0; i < 12; i++) turns.tick();
        check(turns.view().round().notice() != null && turns.view().round().notice().id().equals(notice.id()),
                "Catch feedback survives subsequent turns");
        for (int i = 12; i < 90; i++) turns.tick();
        check(turns.view().round().notice() == null, "Catch feedback expires");

        var skipped = ranked(fixture(RED_FIVE, List.of(action(RED, SKIP)), List.of(YELLOW_TWO),
                List.of(GREEN_ONE), List.of(number(BLUE, 2))));
        check(skipped.play(0, 0) && skipped.view().actor() == 2 && skipped.view().next() == 3,
                "Final Skip bypasses an active opponent and excludes the exiting seat");
    }

    private static ColorRelay ranked(ColorRelay game) {
        var saved = game.snapshot();
        return ColorRelay.restore(new ColorRelay.Snapshot(saved.hands(), saved.stock(), saved.discard(), saved.turn(),
                saved.reaction(), saved.message(), new ColorRelay.Round(ColorRelay.Mode.RANKING, List.of(), null)),
                new Random(11), QUIET);
    }

    private static void simulations(ColorRelay.Mode mode) {
        var timing = new ColorRelay.Timing(8, 1, new ColorRelay.Delay(2, 5, 0.08), new ColorRelay.Delay(2, 7, 0.24));
        int numbers = 0, reverses = 0, skips = 0, drawn = 0, wins = 0;
        var durations = new ArrayList<Integer>();
        int lowDraws = 0, longestLowDrawRun = 0, botDraws = 0, botPlays = 0, cardsPlayed = 0;
        for (int bots = 1; bots <= 3; bots++) {
            int humanWins = 0;
            int botWins = 0;
            for (int seed = 0; seed < 80; seed++) {
                var game = ColorRelay.start(bots, new Random(seed), timing, mode);
                int[] lowDrawRun = new int[bots + 1];
                int tick = 0;
                for (; tick < 5000 && game.phase() != FINISHED; tick++) {
                    var view = game.view();
                    if (view.prompt() != null && view.prompt().remaining() == 6 && seed % 3 != 0) {
                        game.react(0, view.prompt().id(), view.prompt().declarer() == 0 ? DECLARE : CATCH);
                    } else if (view.actor() == 0 && view.phase() != REACTION) {
                        boolean acted;
                        if (view.phase() == COLOR) acted = game.chooseColor(0, RelayBot.preferredColor(view.hand(), view.active()));
                        else if (!view.legal().isEmpty()) acted = game.play(0, view.legal().getFirst());
                        else if (view.phase() == DRAWN) acted = game.pass(0);
                        else acted = game.draw(0);
                        check(acted, "Simulated human always has a valid action");
                    }
                    var beforeBot = game.view();
                    game.tick();
                    var afterBot = game.view();
                    int seat = beforeBot.actor();
                    if (seat > 0 && beforeBot.phase() != REACTION) {
                        int change = afterBot.counts().get(seat) - beforeBot.counts().get(seat);
                        if (change > 0) {
                            botDraws++;
                            if (beforeBot.counts().get(seat) <= 3) {
                                lowDraws++;
                                longestLowDrawRun = Math.max(longestLowDrawRun, ++lowDrawRun[seat]);
                            } else lowDrawRun[seat] = 0;
                        } else if (change < 0) {
                            botPlays++;
                            cardsPlayed -= change;
                            lowDrawRun[seat] = 0;
                        }
                    }
                    if (beforeBot.actor() > 0 && afterBot.discardCount() - beforeBot.discardCount() > 1) {
                        if (afterBot.top().kind() == REVERSE) reverses++;
                        else if (afterBot.top().kind() == SKIP) skips++;
                        else if (beforeBot.phase() == DRAWN) drawn++;
                        else numbers++;
                    }
                    equal(afterBot.stockCount() + afterBot.discardCount()
                            + afterBot.counts().stream().mapToInt(Integer::intValue).sum(), RelayCard.DECK_SIZE, "Public card conservation");
                    if (tick % 19 == 0) game = ColorRelay.restore(game.snapshot(), new Random(seed + tick), timing);
                }
                check(game.phase() == FINISHED, "Round did not finish for seed " + seed + " with " + bots + " bots");
                durations.add(tick);
                var end = game.view();
                if (mode == ColorRelay.Mode.RANKING) {
                    check(end.round().standings().size() == bots + 1 && end.round().standings().getFirst() == end.winner(),
                            "Ranking finishes with a place for every seat");
                }
                if (end.winner() == 0) humanWins++;
                if (end.winner() > 0) botWins++;
                check(end.winner() == -1 || end.counts().get(end.winner()) == 0, "Winner has no cards");
                ColorRelay.restore(game.snapshot(), new Random(5), timing);
            }
            check(humanWins > 0 && botWins > 0, "Human and bots can both win");
            wins += botWins;
        }
        check(numbers > 0 && reverses > 0 && skips > 0 && drawn > 0, "Bots use all supported batch forms");
        System.out.printf("%s (240 rounds): %d bot wins, %d number, %d Reverse, %d Skip, %d drawn-number bot batches%n",
                mode, wins, numbers, reverses, skips, drawn);
        durations.sort(Integer::compareTo);
        System.out.printf("%s benchmark: %.2f mean ticks, %.1f median ticks, %d draws (%d from 1–3 cards), "
                        + "longest low-card draw run %d, %.3f cards per play%n", mode,
                durations.stream().mapToInt(Integer::intValue).average().orElseThrow(),
                (durations.get(119) + durations.get(120)) / 2.0, botDraws, lowDraws, longestLowDrawRun,
                (double) cardsPlayed / botPlays);
    }

    @SafeVarargs
    private static ColorRelay fixture(RelayCard top, List<RelayCard>... hands) {
        var stock = new ArrayList<>(RelayCard.deck());
        check(stock.remove(top), "Fixture discard in deck");
        for (var hand : hands) for (var card : hand) check(stock.remove(card), "Fixture hand in deck: " + card);
        var turn = new ColorRelay.Turn(0, 1, top.color(), PLAY, -1, false,
                top.kind() == DRAW_TWO ? 2 : 0, -1, 0, 2);
        return ColorRelay.restore(new ColorRelay.Snapshot(List.of(hands), stock, List.of(top), turn, null, ""), new Random(3), QUIET);
    }

    private static ColorRelay withActor(ColorRelay.Snapshot saved, int actor, ColorRelay.Timing timing) {
        var turn = new ColorRelay.Turn(actor, 1, saved.turn().active(), PLAY, -1, false, 0, -1, 0, 2);
        return ColorRelay.restore(new ColorRelay.Snapshot(saved.hands(), saved.stock(), saved.discard(), turn, null, ""),
                new Random(3), timing);
    }

    private static ColorRelay restore(ColorRelay.Snapshot saved, List<RelayCard> stock, List<RelayCard> discard,
                                      ColorRelay.Timing timing, int seed) {
        var next = new ColorRelay.Snapshot(saved.hands(), stock, discard, saved.turn(), saved.reaction(), saved.message());
        return ColorRelay.restore(next, new Random(seed), timing);
    }

    private static void expectInvalid(Runnable operation) {
        try {
            operation.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Invalid input was accepted");
    }

    private static void equal(Object actual, Object expected, String description) {
        check(expected.equals(actual), description + " (expected " + expected + ", got " + actual + ")");
    }

    private static void check(boolean passed, String description) {
        if (!passed) throw new AssertionError(description);
    }
}
