package io.github.rnpmat08.minigames.client.poker;

import io.github.rnpmat08.minigames.game.poker.PokerRemarks;
import java.util.ArrayDeque;
import java.util.List;

/** Keeps the most recent public remarks and reveals at most one every two seconds. */
public final class PokerDialogueQueue {
    private static final int PENDING_LIMIT = 6;
    private static final int PAUSE_TICKS = 40;
    private final ArrayDeque<PokerRemarks.Line> pending = new ArrayDeque<>();
    private final ArrayDeque<PokerRemarks.Line> visible = new ArrayDeque<>();
    private int received;
    private int wait;
    private int lastRead;

    public void update(List<PokerRemarks.Line> incoming, boolean show) {
        if (!show) {
            visible.clear();
            pending.clear();
            wait = 0;
            lastRead = received;
        }
        for (var line : incoming) {
            if (line.sequence() <= received) continue;
            received = line.sequence();
            if (show && valid(line)) {
                if (pending.size() == PENDING_LIMIT) pending.removeFirst();
                pending.addLast(line);
            }
        }
    }

    public void restore(List<PokerRemarks.Line> history, boolean show) {
        for (var line : history) {
            if (line.sequence() <= received) continue;
            received = line.sequence();
            if (show && valid(line)) append(line);
        }
        markRead();
    }

    private static boolean valid(PokerRemarks.Line line) {
        return line.hand() > 0 && line.seat() >= 1 && line.seat() <= 3
                && line.variant() >= 0 && line.variant() < PokerRemarks.VARIANTS;
    }

    private void append(PokerRemarks.Line line) {
        if (visible.size() == PokerRemarks.CAPACITY) visible.removeFirst();
        visible.addLast(line);
    }

    public void tick() {
        if (wait > 0) wait--;
        if (wait != 0 || pending.isEmpty()) return;
        append(pending.removeFirst());
        wait = PAUSE_TICKS;
    }

    public List<PokerRemarks.Line> lines() { return List.copyOf(visible); }

    public void markRead() {
        if (!visible.isEmpty()) lastRead = visible.getLast().sequence();
    }

    public int unread() {
        return (int) visible.stream().filter(line -> line.sequence() > lastRead).count();
    }

    public void clear() {
        pending.clear();
        visible.clear();
        received = wait = lastRead = 0;
    }
}
