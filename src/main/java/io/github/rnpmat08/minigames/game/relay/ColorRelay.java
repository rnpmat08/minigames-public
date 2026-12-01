package io.github.rnpmat08.minigames.game.relay;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.random.RandomGenerator;

import static io.github.rnpmat08.minigames.game.relay.RelayCard.Color;
import static io.github.rnpmat08.minigames.game.relay.RelayCard.Kind;

/** Single-threaded rules engine. Only the server owns a live game or a saved snapshot. */
public final class ColorRelay {
    public static final int HUMAN = 0;
    public static final int PROMPT_COLUMNS = 32;
    public static final int PROMPT_ROWS = 32;
    public static final int PROMPT_POSITIONS = PROMPT_COLUMNS * PROMPT_ROWS;
    public static final int MAX_BATCH = 8;
    private static final String[] NAMES = {"You", "Mica", "Fern", "Flint"};

    public enum Phase { PLAY, DRAWN, COLOR, REACTION, FINISHED }
    public enum Mode { QUICK, RANKING }
    public enum ReactionAction { DECLARE, CATCH }
    public enum CallOutcome { CAUGHT, DECLARED, SIMULTANEOUS, FALSE_CATCH }

    public record Delay(int earliest, int latest, double missChance) {
        public Delay {
            if (earliest < 1 || latest < earliest || latest > 1200 || !Double.isFinite(missChance)
                    || missChance < 0 || missChance > 1) {
                throw new IllegalArgumentException("Invalid bot reaction delay");
            }
        }

        int sample(RandomGenerator random) {
            return random.nextDouble() < missChance ? -1 : random.nextInt(earliest, latest + 1);
        }
    }

    public record Timing(int reactionTicks, int botMoveTicks, Delay declaration, Delay catchDelay,
                         int tolerance, boolean adaptive) {
        public static final Timing DEFAULT = new Timing(60, 20, new Delay(20, 48, 0.10), new Delay(18, 54, 0.36), 4, true);

        public Timing(int reactionTicks, int botMoveTicks, Delay declaration, Delay catchDelay) {
            this(reactionTicks, botMoveTicks, declaration, catchDelay, 0, false);
        }

        public Timing {
            if (reactionTicks < 2 || reactionTicks > 1200 || botMoveTicks < 1 || botMoveTicks > 1200
                    || declaration == null || catchDelay == null || tolerance < 0 || tolerance > 10) {
                throw new IllegalArgumentException("Invalid Color Relay timing");
            }
        }
    }

    public record Prompt(UUID id, int declarer, int position, int remaining, int duration) { }
    public record Reaction(Prompt prompt, List<Integer> botDelays, List<Integer> botPositions) {
        public Reaction {
            botDelays = List.copyOf(botDelays);
            botPositions = List.copyOf(botPositions);
        }
    }

    public record Turn(int actor, int direction, Color active, Phase phase, int selected,
                       boolean playedFromDraw, long penalty, int winner, int dryPasses, int botWait) { }

    public record CatchNotice(UUID id, int catcher, int caught, int drawn, int ticks, CallOutcome outcome) {
        public CatchNotice(UUID id, int catcher, int caught, int drawn, int ticks) {
            this(id, catcher, caught, drawn, ticks, CallOutcome.CAUGHT);
        }
    }

    public record Protection(int declarer, long through, CallOutcome outcome, List<Long> botCalls) {
        public Protection { botCalls = List.copyOf(botCalls); }
    }

    public record Calls(UUID context, long clock, int caller, long through, int attempted,
                        Protection protection, List<Integer> memory) {
        public static final UUID INITIAL = new UUID(0, 0);
        public static final Calls EMPTY = new Calls(INITIAL, 0, -1, 0, 0, null, List.of(0, 0, 0, 0));
        public Calls { memory = List.copyOf(memory); }
    }

    public record Round(Mode mode, List<Integer> standings, CatchNotice notice) {
        public static final Round QUICK = new Round(Mode.QUICK, List.of(), null);
        public Round { standings = List.copyOf(standings); }
    }

    public record Snapshot(List<List<RelayCard>> hands, List<RelayCard> stock, List<RelayCard> discard,
                           Turn turn, Reaction reaction, String message, Round round, Calls calls) {
        public Snapshot(List<List<RelayCard>> hands, List<RelayCard> stock, List<RelayCard> discard,
                        Turn turn, Reaction reaction, String message, Round round) {
            this(hands, stock, discard, turn, reaction, message, round, Calls.EMPTY);
        }
        public Snapshot(List<List<RelayCard>> hands, List<RelayCard> stock, List<RelayCard> discard,
                        Turn turn, Reaction reaction, String message) {
            this(hands, stock, discard, turn, reaction, message, Round.QUICK);
        }
        public Snapshot {
            hands = hands.stream().map(List::copyOf).toList();
            stock = List.copyOf(stock);
            discard = List.copyOf(discard);
        }
    }

    /** The only projection sent to a client. Hand sizes and top discard are public. */
    public record View(List<RelayCard> hand, List<Integer> counts, List<Integer> legal,
                       RelayCard top, Color active, int actor, int direction, Phase phase,
                       int drawnIndex, long penalty, int winner, Prompt prompt, String message,
                       int next, int nextAfterSkip, int nextAfterReverse, Round round, UUID catchContext,
                       int stockCount, int discardCount) {
        public View {
            hand = List.copyOf(hand);
            counts = List.copyOf(counts);
            legal = List.copyOf(legal);
        }

        public int nextAfterSkips(int count) {
            return skipSuccessor(actor, direction, counts.size(), round.standings(), count);
        }
    }

    private final List<ArrayList<RelayCard>> hands = new ArrayList<>();
    private final ArrayList<RelayCard> stock = new ArrayList<>();
    private final ArrayList<RelayCard> discard = new ArrayList<>();
    private final RandomGenerator random;
    private final Timing timing;
    private List<String> botNames = List.of();
    private Phase phase = Phase.PLAY;
    private Color active;
    private int actor;
    private int direction = 1;
    private int selected = -1;
    private boolean playedFromDraw;
    private long penalty;
    private int winner = -1;
    private int dryPasses;
    private int botWait;
    private Reaction reaction;
    private String message = "";
    private Mode mode = Mode.QUICK;
    private final List<Integer> standings = new ArrayList<>();
    private CatchNotice notice;
    private UUID catchContext = Calls.INITIAL;
    private long clock;
    private int pendingCatcher = -1;
    private long pendingThrough;
    private int attempted;
    private Protection protection;
    private final int[] memory = new int[4];

    private ColorRelay(RandomGenerator random, Timing timing) {
        this.random = random;
        this.timing = timing;
    }

    public static ColorRelay start(int botCount, RandomGenerator random, Timing timing) {
        return start(botCount, random, timing, Mode.QUICK);
    }

    public static ColorRelay start(int botCount, RandomGenerator random, Timing timing, Mode mode) {
        if (botCount < 1 || botCount > 3) throw new IllegalArgumentException("Expected one to three bots");
        ColorRelay game = new ColorRelay(random, timing);
        game.mode = mode;
        for (int seat = 0; seat <= botCount; seat++) game.hands.add(new ArrayList<>(7));
        game.stock.addAll(RelayCard.deck());
        Collections.shuffle(game.stock, random);
        for (int i = 0; i < 7; i++) {
            for (var hand : game.hands) hand.add(game.stock.removeLast());
        }
        game.openDiscard();
        game.catchContext = UUID.randomUUID();
        return game;
    }

    private void openDiscard() {
        RelayCard opening = numberedOpening(stock, random);
        discard.add(opening);
        active = opening.color();
        message = "Opening card: " + opening.label() + ".";
        botWait = timing.botMoveTicks;
    }

    static RelayCard numberedOpening(List<RelayCard> stock, RandomGenerator random) {
        if (stock.stream().noneMatch(card -> card.kind() == Kind.NUMBER)) {
            throw new IllegalStateException("No numbered opening card remains after dealing");
        }
        while (stock.getLast().kind() != Kind.NUMBER) {
            // The rejected card is still in the stock, so it participates in the full shuffle.
            Collections.shuffle(stock, random);
        }
        return stock.removeLast();
    }

    public static String name(int seat) { return NAMES[seat]; }
    public void setBotNames(List<String> names) { botNames = List.copyOf(names); }

    private String seatName(int seat) {
        return seat > 0 && seat <= botNames.size() ? botNames.get(seat - 1) : name(seat);
    }

    public int botCount() { return hands.size() - 1; }
    public Phase phase() { return phase; }
    public Mode mode() { return mode; }
    public boolean clockRunning() { return notice != null || protection != null || phase == Phase.REACTION
            || (phase != Phase.FINISHED && actor != HUMAN); }

    private RelayCard top() { return discard.getLast(); }

    private int following(int seat) { return step(seat, direction); }

    private int step(int seat, int delta) {
        do {
            seat = Math.floorMod(seat + delta, hands.size());
        } while (standings.contains(seat));
        return seat;
    }

    private int afterTurn(Kind kind) {
        if (phase == Phase.FINISHED) return -1;
        return switch (kind) {
            case SKIP -> skipSuccessor(actor, direction, hands.size(), standings, 1);
            case REVERSE -> hands.size() - standings.size() == 2 ? actor : step(actor, -direction);
            default -> following(actor);
        };
    }

    private static int skipSuccessor(int actor, int direction, int seats, List<Integer> finished, int count) {
        if (seats - finished.size() == 2) return actor;
        int next = actor;
        for (int turn = 0; turn <= count; turn++) {
            do {
                next = Math.floorMod(next + direction, seats);
            } while (finished.contains(next));
        }
        return next;
    }

    public View view() {
        int next = switch (phase) {
            case FINISHED -> -1;
            case REACTION -> actor;
            case COLOR -> hands.get(actor).size() == 1 && endsOnFinish() ? -1 : afterTurn(Kind.NUMBER);
            default -> afterTurn(Kind.NUMBER);
        };
        return new View(hands.get(HUMAN), hands.stream().map(List::size).toList(),
                legalIndexes(HUMAN), top(), active, actor, direction, phase,
                phase == Phase.DRAWN && actor == HUMAN ? selected : -1, penalty, winner,
                reaction == null || reaction.prompt.declarer != HUMAN ? null : reaction.prompt, message, next,
                afterTurn(Kind.SKIP), afterTurn(Kind.REVERSE), new Round(mode, standings, notice), catchContext,
                stock.size(), discard.size());
    }

    private boolean endsOnFinish() { return mode == Mode.QUICK || hands.size() - standings.size() == 2; }

    public List<Integer> legalIndexes(int seat) {
        if (seat != actor || (phase != Phase.PLAY && phase != Phase.DRAWN)) return List.of();
        var legal = new ArrayList<Integer>();
        var hand = hands.get(seat);
        for (int index = 0; index < hand.size(); index++) {
            if ((phase == Phase.PLAY || index == selected) && matches(hand.get(index), hand)) legal.add(index);
        }
        return List.copyOf(legal);
    }

    private boolean matches(RelayCard card, List<RelayCard> hand) {
        if (penalty > 0 && card.kind() != top().kind()) return false;
        if (penalty > Long.MAX_VALUE - 4) return false;
        if (card.kind() == Kind.DRAW_FOUR) {
            return hand.stream().noneMatch(candidate -> candidate.color() == active);
        }
        if (card.kind() == Kind.CHOOSE_COLOR || card.color() == active) return true;
        if (card.kind() != top().kind()) return false;
        return card.kind() != Kind.NUMBER || card.number() == top().number();
    }

    public boolean play(int seat, int index) {
        if (!legalIndexes(seat).contains(index)) return false;
        RelayCard card = hands.get(seat).get(index);
        if (card.needsColor()) {
            playedFromDraw = phase == Phase.DRAWN;
            selected = index;
            phase = Phase.COLOR;
            message = seatName(seat) + " to choose a color.";
            botWait = timing.botMoveTicks;
        } else {
            commit(card, index, card.color());
        }
        return true;
    }

    public boolean cancelColor(int seat) {
        if (phase != Phase.COLOR || actor != seat) return false;
        phase = playedFromDraw ? Phase.DRAWN : Phase.PLAY;
        if (!playedFromDraw) selected = -1;
        playedFromDraw = false;
        message = "Color choice canceled.";
        return true;
    }

    public boolean chooseColor(int seat, Color color) {
        if (phase != Phase.COLOR || actor != seat || color == null) return false;
        var hand = hands.get(seat);
        RelayCard card = hand.get(selected);
        if (!matches(card, hand)) return false;
        commit(card, selected, color);
        return true;
    }

    /** Each index identifies one physical card in the acting seat's current hand revision. */
    public boolean playBatch(int seat, List<Integer> indexes) {
        if (seat != actor || (phase != Phase.PLAY && phase != Phase.DRAWN) || penalty != 0
                || indexes.size() < 2 || indexes.size() > MAX_BATCH) return false;
        if (phase == Phase.DRAWN && indexes.getFirst() != selected) return false;
        var hand = hands.get(seat);
        var cards = new ArrayList<RelayCard>();
        var seen = new boolean[hand.size()];
        for (int index : indexes) {
            if (index < 0 || index >= hand.size() || seen[index]) return false;
            seen[index] = true;
            RelayCard card = hand.get(index);
            if (card.kind() != Kind.NUMBER
                    && (phase != Phase.PLAY || (card.kind() != Kind.REVERSE && card.kind() != Kind.SKIP))) return false;
            if (cards.isEmpty() ? !matches(card, hand) : !batchMatches(cards.getFirst(), card)) return false;
            cards.add(card);
        }
        indexes.stream().sorted(java.util.Comparator.reverseOrder()).forEach(index -> hand.remove(index.intValue()));
        discard.addAll(cards);
        active = cards.getLast().color();
        dryPasses = 0;
        message = seatName(seat) + " played " + cards.size() + " cards. " + active.label() + " is active.";
        boolean reverse = cards.getFirst().kind() == Kind.REVERSE && cards.size() % 2 != 0;
        int next = cards.getFirst().kind() == Kind.SKIP
                ? skipSuccessor(actor, direction, hands.size(), standings, cards.size())
                : afterTurn(reverse ? Kind.REVERSE : Kind.NUMBER);
        if (reverse) direction *= -1;
        selected = -1;
        finishPlay(seat, next);
        return true;
    }

    public static boolean batchMatches(RelayCard first, RelayCard next) {
        return first.kind() == next.kind() && switch (first.kind()) {
            case NUMBER -> first.number() == next.number();
            case REVERSE, SKIP -> true;
            default -> false;
        };
    }

    private void commit(RelayCard card, int index, Color chosen) {
        int player = actor;
        var hand = hands.get(player);
        hand.remove(index);
        discard.add(card);
        boolean colorChanged = chosen != active;
        active = chosen;
        selected = -1;
        playedFromDraw = false;
        dryPasses = 0;
        message = seatName(player) + " played " + card.label() + ".";
        if (colorChanged || card.needsColor()) message += " " + active.label() + " is active.";
        switch (card.kind()) {
            case SKIP -> {
                message += " Skipped " + seatName(following(actor)) + ".";
            }
            case REVERSE -> {
                message += " Direction reversed.";
                if (hands.size() - standings.size() == 2) {
                    message += " Skipped " + seatName(following(actor)) + ".";
                }
            }
            case DRAW_TWO, DRAW_FOUR -> {
                penalty += card.kind() == Kind.DRAW_TWO ? 2 : 4;
                message = seatName(player) + " played " + card.symbol() + ". Stack: " + penalty + ".";
                if (card.needsColor()) message += " " + active.label() + " is active.";
            }
            default -> { }
        }
        int next = afterTurn(card.kind());
        if (card.kind() == Kind.REVERSE) direction *= -1;
        finishPlay(player, next);
    }

    private void finishPlay(int player, int next) {
        var hand = hands.get(player);
        actor = next;
        phase = Phase.PLAY;
        botWait = timing.botMoveTicks;
        if (hand.isEmpty()) {
            if (winner == -1) winner = player;
            if (mode == Mode.RANKING) {
                standings.add(player);
                if (actor == player) actor = following(player);
                message += " " + seatName(player) + " finished #" + standings.size() + ".";
                if (hands.size() - standings.size() > 1) return;
            }
            if (penalty > 0) {
                int drawn = drawCards(actor, penalty);
                message += " " + seatName(actor) + " drew " + drawn + "/" + penalty + ".";
                penalty = 0;
            }
            if (mode == Mode.RANKING) standings.add(actor);
            message += " " + winnerText(winner);
            phase = Phase.FINISHED;
        } else if (hand.size() == 1) {
            beginReaction(player);
        }
    }

    private String winnerText(int seat) { return seat == HUMAN ? "You win!" : seatName(seat) + " wins!"; }

    public boolean draw(int seat) {
        if (phase != Phase.PLAY || seat != actor) return false;
        long requested = penalty == 0 ? 1 : penalty;
        boolean hadPlay = !legalIndexes(seat).isEmpty();
        int drawn = drawCards(seat, requested);
        if (penalty > 0) {
            message = seatName(seat) + " took the stack (" + drawn + "/" + requested + " drawn).";
            penalty = 0;
            dryPasses = 0;
            advance();
        } else if (drawn == 0) {
            dryPasses = hadPlay ? 0 : dryPasses + 1;
            message = "Stock empty. " + seatName(seat) + " passed.";
            if (dryPasses == hands.size() - standings.size()) {
                phase = Phase.FINISHED;
                botWait = timing.botMoveTicks;
                message = "Stalemate. No cards left to draw and no legal moves.";
                if (mode == Mode.RANKING) {
                    var remaining = java.util.stream.IntStream.range(0, hands.size()).boxed()
                            .filter(index -> !standings.contains(index))
                            .sorted(java.util.Comparator.comparingInt(index -> hands.get(index).size())).toList();
                    standings.addAll(remaining);
                    winner = standings.getFirst();
                }
            } else {
                advance();
            }
        } else {
            phase = Phase.DRAWN;
            selected = hands.get(seat).size() - 1;
            dryPasses = 0;
            botWait = timing.botMoveTicks;
            message = seatName(seat) + " drew a card.";
        }
        return true;
    }

    public boolean pass(int seat) {
        if (seat != actor || phase != Phase.DRAWN) return false;
        message = seatName(seat) + " passed.";
        advance();
        return true;
    }

    private void advance() {
        phase = Phase.PLAY;
        actor = following(actor);
        selected = -1;
        botWait = timing.botMoveTicks;
    }

    private int drawCards(int seat, long count) {
        int drawn = 0;
        while (drawn < count) {
            if (stock.isEmpty()) {
                if (discard.size() == 1) break;
                RelayCard last = discard.removeLast();
                stock.addAll(discard);
                discard.clear();
                discard.add(last);
                Collections.shuffle(stock, random);
            }
            hands.get(seat).add(stock.removeLast());
            drawn++;
        }
        return drawn;
    }

    private void beginReaction(int declarer) {
        List<Integer> delays = new ArrayList<>();
        delays.add(-1);
        for (int seat = 1; seat < hands.size(); seat++) {
            delays.add(standings.contains(seat) ? -1 : seat == declarer ? declarationDelay(seat) : timing.catchDelay.sample(random));
        }
        var positions = new ArrayList<Integer>();
        for (int seat = 1; seat < hands.size(); seat++) positions.add(random.nextInt(PROMPT_POSITIONS));
        catchContext = new UUID(random.nextLong(), random.nextLong());
        int duration = timing.reactionTicks + timing.tolerance;
        reaction = new Reaction(new Prompt(catchContext, declarer,
                random.nextInt(PROMPT_POSITIONS), duration, duration), delays, positions);
        pendingCatcher = -1;
        attempted = 0;
        protection = null;
        phase = Phase.REACTION;
    }

    private int declarationDelay(int seat) {
        if (!timing.adaptive) return timing.declaration.sample(random);
        int learned = memory[seat];
        double roll = random.nextDouble();
        if (roll < Math.max(0.01, timing.declaration.missChance - learned * 0.025)) return -1;
        int delay = roll < 0.37 ? random.nextInt(12, 22)
                : roll < 0.85 ? timing.declaration.earliest + random.nextInt(15)
                : random.nextInt(40, Math.max(41, timing.declaration.latest + 9));
        return Math.max(9, delay - learned * 3);
    }

    private boolean botMayMiscall() {
        double roll = random.nextDouble();
        if (roll >= 0.025) return false;
        for (int seat = 0; seat < hands.size(); seat++) {
            if (seat == actor || standings.contains(seat)) continue;
            int count = hands.get(seat).size();
            if (count == 1 || (count == 2 && roll < 0.013)) return true;
        }
        return false;
    }

    public boolean react(int seat, UUID id, ReactionAction action) {
        if (phase == Phase.FINISHED || seat < 0 || seat >= hands.size() || standings.contains(seat)
                || !catchContext.equals(id) || action == null) return false;
        if (action == ReactionAction.DECLARE) {
            if (reaction == null || seat != reaction.prompt.declarer) return false;
            settle(pendingCatcher < 0 ? CallOutcome.DECLARED : CallOutcome.SIMULTANEOUS);
            return true;
        }
        if (reaction != null && seat == reaction.prompt.declarer) return false;
        boolean eligible = reaction != null && reaction.prompt.remaining > timing.tolerance;
        boolean joiningPending = pendingCatcher >= 0 && clock <= pendingThrough;
        boolean protectedCall = protection != null && seat != protection.declarer && clock <= protection.through;
        if (eligible || joiningPending || protectedCall) {
            int bit = 1 << seat;
            if ((attempted & bit) != 0) return false;
            attempted |= bit;
            if (protectedCall && protection.outcome == CallOutcome.DECLARED) {
                publish(CallOutcome.SIMULTANEOUS, seat, protection.declarer, 0);
                protection = new Protection(protection.declarer, protection.through, CallOutcome.SIMULTANEOUS, protection.botCalls);
            }
            if (eligible && pendingCatcher < 0) {
                pendingCatcher = seat;
                pendingThrough = clock + timing.tolerance;
                if (timing.tolerance == 0) settle(CallOutcome.CAUGHT);
            }
            return true;
        }
        if (reaction != null && (attempted & (1 << seat)) != 0) return false;
        falseCatch(seat);
        return true;
    }

    public boolean catchCanArbitrate(int seat) {
        return (reaction != null && reaction.prompt.declarer != seat
                    && (reaction.prompt.remaining > timing.tolerance || (pendingCatcher >= 0 && clock <= pendingThrough)))
                || (protection != null && protection.declarer != seat && clock <= protection.through);
    }

    private void falseCatch(int seat) {
        var hand = hands.get(seat);
        boolean keepDrawn = seat == actor && (phase == Phase.DRAWN || (phase == Phase.COLOR && playedFromDraw));
        int originalIndex = selected;
        int drawn = drawCards(seat, 2);
        if (keepDrawn && drawn > 0) {
            hand.add(hand.remove(originalIndex));
            selected = hand.size() - 1;
        }
        if (seat == actor && phase == Phase.COLOR && !matches(hand.get(selected), hand)) cancelColor(seat);
        if (drawn > 0) dryPasses = 0;
        publish(CallOutcome.FALSE_CATCH, seat, seat, drawn);
    }

    private void publish(CallOutcome outcome, int catcher, int caught, int drawn) {
        message = switch (outcome) {
            case DECLARED -> seatName(caught) + " called LAST CARD!";
            case SIMULTANEOUS -> "Simultaneous call! No penalty.";
            case CAUGHT -> seatName(catcher) + " caught " + seatName(caught) + "! +2 cards.";
            case FALSE_CATCH -> caught == HUMAN ? "False catch! You draw 2 cards."
                    : "False catch! " + seatName(caught) + " draws 2 cards.";
        };
        notice = new CatchNotice(UUID.randomUUID(), catcher, caught, drawn, 90, outcome);
    }

    private void settle(CallOutcome outcome) {
        Prompt prompt = reaction.prompt;
        int declarer = prompt.declarer;
        if (outcome == CallOutcome.CAUGHT) {
            int drawn = drawCards(declarer, 2);
            if (declarer != HUMAN) memory[declarer] = Math.min(4, memory[declarer] + 1);
            publish(outcome, pendingCatcher, declarer, drawn);
        } else if (outcome != null) {
            publish(outcome, pendingCatcher < 0 ? declarer : pendingCatcher, declarer, 0);
        }
        if (outcome != null) {
            int elapsed = prompt.duration - prompt.remaining;
            var botCalls = new ArrayList<Long>();
            for (int seat = 0; seat < hands.size(); seat++) {
                int delay = reaction.botDelays.get(seat);
                botCalls.add(seat == declarer || delay < elapsed || delay >= timing.reactionTicks
                        ? -1L : clock + delay - elapsed);
            }
            protection = new Protection(declarer, clock + timing.tolerance, outcome, botCalls);
        }
        pendingCatcher = -1;
        reaction = null;
        phase = Phase.PLAY;
        botWait = timing.botMoveTicks;
    }

    /** Advance one active table tick. Bot ties resolve in ascending seat order. */
    public boolean tick() {
        clock++;
        if (notice != null) {
            notice = notice.ticks <= 1 ? null
                    : new CatchNotice(notice.id, notice.catcher, notice.caught, notice.drawn, notice.ticks - 1, notice.outcome);
        }
        tickProtection();
        boolean changed = false;
        if (phase == Phase.REACTION) {
            Prompt prompt = reaction.prompt;
            int remaining = prompt.remaining - 1;
            if (pendingCatcher >= 0 && clock > pendingThrough) {
                settle(CallOutcome.CAUGHT);
                return true;
            }
            if (remaining == 0) {
                settle(null);
                return true;
            }
            var delays = reaction.botDelays;
            reaction = new Reaction(new Prompt(prompt.id, prompt.declarer, prompt.position, remaining, prompt.duration),
                    delays, reaction.botPositions);
            for (int seat = 1; seat < hands.size(); seat++) {
                if (delays.get(seat) == prompt.duration - remaining && (seat == prompt.declarer
                        || remaining > timing.tolerance)) {
                    var previous = notice;
                    react(seat, prompt.id, seat == prompt.declarer ? ReactionAction.DECLARE : ReactionAction.CATCH);
                    changed |= previous != notice;
                }
            }
        } else if (phase != Phase.FINISHED && actor != HUMAN && --botWait <= 0) {
            if (timing.adaptive && phase == Phase.PLAY && botMayMiscall()) {
                react(actor, catchContext, ReactionAction.CATCH);
            }
            if (phase == Phase.COLOR) {
                List<RelayCard> remaining = new ArrayList<>(hands.get(actor));
                remaining.remove(selected);
                return chooseColor(actor, RelayBot.preferredColor(remaining, active));
            }
            List<RelayCard> hand = List.copyOf(hands.get(actor));
            int reverse = afterTurn(Kind.REVERSE);
            var choice = RelayBot.choose(hand, legalIndexes(actor), active, phase == Phase.DRAWN, penalty > 0,
                    hands.get(following(actor)).size(), count -> {
                        int skip = skipSuccessor(actor, direction, hands.size(), standings, count);
                        return skip == actor ? 0 : hands.get(skip).size();
                    },
                    reverse == actor ? 0 : hands.get(reverse).size(), random);
            if (choice.size() == 1) return play(actor, choice.getFirst());
            if (!choice.isEmpty()) return playBatch(actor, choice);
            if (phase == Phase.DRAWN) return pass(actor);
            return draw(actor);
        }
        return changed;
    }

    private void tickProtection() {
        if (protection == null) return;
        if (clock > protection.through) {
            protection = null;
            return;
        }
        for (int seat = 1; seat < protection.botCalls.size(); seat++) {
            if (protection.botCalls.get(seat) == clock) react(seat, catchContext, ReactionAction.CATCH);
        }
    }

    public Snapshot snapshot() {
        return new Snapshot(hands.stream().<List<RelayCard>>map(List::copyOf).toList(), stock, discard,
                new Turn(actor, direction, active, phase, selected, playedFromDraw, penalty, winner, dryPasses, botWait),
                reaction, message, new Round(mode, standings, notice),
                new Calls(catchContext, clock, pendingCatcher, pendingThrough, attempted, protection,
                        java.util.Arrays.stream(memory).boxed().toList()));
    }

    public static ColorRelay restore(Snapshot saved, RandomGenerator random, Timing timing) {
        validate(saved);
        var game = new ColorRelay(random, timing);
        for (var hand : saved.hands) game.hands.add(new ArrayList<>(hand));
        game.stock.addAll(saved.stock);
        game.discard.addAll(saved.discard);
        Turn turn = saved.turn;
        game.actor = turn.actor;
        game.direction = turn.direction;
        boolean legacyColor = game.top().kind() == Kind.NUMBER && game.top().color() != turn.active;
        game.active = legacyColor ? game.top().color() : turn.active;
        game.phase = turn.phase;
        game.selected = turn.selected;
        game.playedFromDraw = turn.playedFromDraw;
        game.penalty = turn.penalty;
        game.winner = turn.winner;
        game.dryPasses = turn.dryPasses;
        game.botWait = turn.botWait;
        game.reaction = saved.reaction;
        game.mode = saved.round.mode;
        game.standings.addAll(saved.round.standings);
        game.notice = saved.round.notice;
        var calls = saved.calls;
        game.clock = calls.clock;
        game.catchContext = saved.reaction == null ? calls.context : saved.reaction.prompt.id;
        game.pendingCatcher = calls.caller;
        game.pendingThrough = calls.through;
        game.attempted = calls.attempted;
        game.protection = calls.protection;
        for (int i = 0; i < game.memory.length; i++) game.memory[i] = calls.memory.get(i);
        game.message = saved.message;
        if (turn.phase == Phase.COLOR) {
            var hand = game.hands.get(turn.actor);
            if (!game.matches(hand.get(turn.selected), hand)) {
                if (legacyColor) game.cancelColor(turn.actor);
                else throw new IllegalArgumentException("Invalid saved color choice");
            }
        }
        if (legacyColor) game.message = game.active.label() + " is active.";
        return game;
    }

    private static void validate(Snapshot saved) {
        Turn turn = saved.turn;
        int seats = saved.hands.size();
        if (seats < 2 || seats > 4 || saved.discard.isEmpty() || turn.actor < 0 || turn.actor >= seats
                || Math.abs(turn.direction) != 1 || turn.active == null || turn.phase == null
                || turn.botWait < 1 || turn.botWait > 1200 || turn.dryPasses < 0 || turn.dryPasses > seats
                || turn.winner < -1 || turn.winner >= seats
                || saved.message.length() > 200) {
            throw new IllegalArgumentException("Invalid Color Relay round");
        }
        var ranking = saved.round.standings;
        boolean ranked = saved.round.mode == Mode.RANKING;
        if ((!ranked && (!ranking.isEmpty() || (turn.winner != -1 && turn.phase != Phase.FINISHED)))
                || (ranked && (ranking.stream().distinct().count() != ranking.size()
                || ranking.stream().anyMatch(seat -> seat < 0 || seat >= seats)
                || (ranking.isEmpty() ? turn.winner != -1 : turn.winner != ranking.getFirst())
                || (turn.phase == Phase.FINISHED ? ranking.size() != seats
                    : ranking.contains(turn.actor) || ranking.size() >= seats - 1)))) {
            throw new IllegalArgumentException("Invalid standings");
        }
        var notice = saved.round.notice;
        if (notice != null && (notice.catcher < 0 || notice.catcher >= seats || notice.caught < 0
                || notice.caught >= seats || (notice.outcome == CallOutcome.CAUGHT && notice.catcher == notice.caught) || notice.drawn < 0
                || notice.drawn > 2 || notice.ticks < 1 || notice.ticks > 90)) throw new IllegalArgumentException("Invalid catch notice");
        var calls = saved.calls;
        if (calls.clock < 0 || calls.caller < -1 || calls.caller >= seats || calls.attempted < 0 || calls.attempted > 15
                || calls.memory.size() != 4 || calls.memory.stream().anyMatch(level -> level < 0 || level > 4)
                || (calls.caller >= 0 && (saved.reaction == null || calls.caller == saved.reaction.prompt.declarer
                    || calls.through < calls.clock || calls.through - calls.clock > 10))
                || (calls.protection != null && (saved.reaction != null || calls.protection.botCalls.size() != seats
                    || calls.protection.declarer < 0 || calls.protection.declarer >= seats
                    || calls.protection.through < calls.clock || calls.protection.through - calls.clock > 10))) {
            throw new IllegalArgumentException("Invalid call arbitration");
        }
        int[] actual = new int[RelayCard.FACE_COUNT];
        for (RelayCard card : saved.stock) actual[card.id()]++;
        for (RelayCard card : saved.discard) actual[card.id()]++;
        for (int i = 0; i < seats; i++) {
            var hand = saved.hands.get(i);
            if (ranked ? (hand.isEmpty() && !ranking.contains(i))
                    || (turn.phase != Phase.FINISHED && hand.isEmpty() != ranking.contains(i))
                    : hand.isEmpty() != (i == turn.winner)) throw new IllegalArgumentException("Invalid saved hand size");
            for (RelayCard card : hand) actual[card.id()]++;
        }
        // In-progress rounds keep the exact deck they were dealt with.
        boolean legacy = java.util.Arrays.stream(actual).sum() == RelayCard.LEGACY_DECK_SIZE;
        int[] expected = new int[RelayCard.FACE_COUNT];
        for (RelayCard card : RelayCard.deck(legacy)) expected[card.id()]++;
        if (!java.util.Arrays.equals(actual, expected)) throw new IllegalArgumentException("Invalid saved deck");
        RelayCard topCard = saved.discard.getLast();
        Kind top = topCard.kind();
        if (!topCard.needsColor() && top != Kind.NUMBER && topCard.color() != turn.active) {
            throw new IllegalArgumentException("Invalid saved active color");
        }
        int step = top == Kind.DRAW_TWO ? 2 : top == Kind.DRAW_FOUR ? 4 : 0;
        if (turn.penalty < 0 || (turn.penalty != 0
                && (step == 0 || turn.penalty % step != 0 || turn.phase == Phase.DRAWN || turn.phase == Phase.FINISHED))) {
            throw new IllegalArgumentException("Invalid saved draw stack");
        }
        var actingHand = saved.hands.get(turn.actor);
        boolean choosing = turn.phase == Phase.COLOR;
        boolean fromDraw = turn.phase == Phase.DRAWN || turn.playedFromDraw;
        if ((turn.playedFromDraw && !choosing)
                || (choosing && (turn.selected < 0 || turn.selected >= actingHand.size()
                || !actingHand.get(turn.selected).needsColor()))
                || (fromDraw && turn.selected != actingHand.size() - 1)
                || (!fromDraw && !choosing && turn.selected != -1)) {
            throw new IllegalArgumentException("Invalid saved turn selection");
        }
        if ((turn.phase == Phase.REACTION) != (saved.reaction != null)) {
            throw new IllegalArgumentException("Invalid saved reaction phase");
        }
        if (saved.reaction != null) {
            Prompt prompt = saved.reaction.prompt;
            List<Integer> delays = saved.reaction.botDelays;
            if (prompt.id == null || prompt.declarer < 0 || prompt.declarer >= seats
                    || saved.hands.get(prompt.declarer).size() != 1 || prompt.remaining <= 0
                    || prompt.duration < 2 || prompt.duration > 1210 || prompt.remaining > prompt.duration
                    || prompt.position < 0 || prompt.position >= PROMPT_POSITIONS || delays.size() != seats
                    || (!saved.reaction.botPositions.isEmpty() && saved.reaction.botPositions.size() != seats - 1)
                    || saved.reaction.botPositions.stream().anyMatch(position -> position < 0 || position >= PROMPT_POSITIONS)
                    || delays.getFirst() != -1 || delays.stream().anyMatch(delay -> delay < -1 || delay > 1200)) {
                throw new IllegalArgumentException("Invalid saved reaction timing");
            }
        }
    }
}
