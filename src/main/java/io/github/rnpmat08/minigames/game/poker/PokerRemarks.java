package io.github.rnpmat08.minigames.game.poker;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Random;

/** Receives public action and outcome events only. It has no access to a game or its cards. */
public final class PokerRemarks {
    public static final int CAPACITY = 24;
    public static final int VARIANTS = 4;
    public enum Event { CHECK, CALL, BET, RAISE, FOLD, ALL_IN, WIN, LOSS, REACT }
    public record Line(int sequence, int hand, int seat, Event event, int variant) { }

    private final Random random;
    private final ArrayDeque<Line> lines = new ArrayDeque<>();
    private final ArrayDeque<Integer> recent = new ArrayDeque<>();
    private int sequence;
    private int lastAction = -3;
    private int action;
    private int hand;

    public PokerRemarks(Random random) {
        this.random = random;
    }

    void beginHand(int hand) {
        this.hand = hand;
    }

    public void acted(int seat, Holdem.Action move, boolean allIn) {
        action++;
        if (seat > 0) {
            offer(seat, allIn ? Event.ALL_IN : Event.valueOf(move.name()), false);
        }
    }

    public void reacted(int seat) {
        offer(seat, Event.REACT, false);
    }

    public void result(int seat, boolean winner) {
        offer(seat, winner ? Event.WIN : Event.LOSS, true);
    }

    private void offer(int seat, Event event, boolean result) {
        if (seat < 1 || seat > 3 || action - lastAction < 2
                || random.nextDouble() >= (result ? 0.65 : event == Event.REACT ? 0.20 : 0.35)) return;
        int variant = random.nextInt(VARIANTS);
        while (recent.contains(event.ordinal() * VARIANTS + variant)) {
            variant = (variant + 1) % VARIANTS;
        }
        if (recent.size() == VARIANTS - 1) recent.removeFirst();
        recent.addLast(event.ordinal() * VARIANTS + variant);
        if (lines.size() == CAPACITY) lines.removeFirst();
        lines.addLast(new Line(++sequence, hand, seat, event, variant));
        lastAction = action;
    }

    public List<Line> lines() {
        return List.copyOf(lines);
    }
}
