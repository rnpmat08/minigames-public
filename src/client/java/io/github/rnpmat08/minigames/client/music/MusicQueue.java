package io.github.rnpmat08.minigames.client.music;

import io.github.rnpmat08.minigames.client.music.MusicPreferences.Repeat;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Frozen playlist order plus the current shuffle cycle and actual listening history. */
final class MusicQueue {
    private static final int MAX_HISTORY = 1000;
    private final Random random;
    private final List<UUID> members;
    private final Set<UUID> valid;
    private final List<UUID> remaining = new ArrayList<>();
    private final List<UUID> history = new ArrayList<>();
    private int historyIndex = -1;
    private boolean shuffled;

    MusicQueue(List<UUID> members, boolean shuffled, Random random) {
        this.members = List.copyOf(members);
        this.valid = new HashSet<>(members);
        this.random = random;
        setShuffled(shuffled, null);
    }

    void setShuffled(boolean shuffle, UUID current) {
        if (shuffled == shuffle) return;
        shuffled = shuffle;
        remaining.clear();
        history.clear();
        historyIndex = -1;
        if (shuffle) {
            remaining.addAll(members);
            remaining.retainAll(valid);
            remaining.remove(current);
            if (valid.contains(current)) played(current);
        }
    }

    void retain(Set<UUID> valid) {
        this.valid.retainAll(valid);
        remaining.retainAll(this.valid);
    }

    boolean contains(UUID song) {
        return valid.contains(song);
    }

    void played(UUID song) {
        if (!shuffled || !valid.contains(song)) return;
        remaining.remove(song);
        if (historyIndex >= 0 && history.get(historyIndex).equals(song)) return;
        history.subList(historyIndex + 1, history.size()).clear();
        if (history.size() == MAX_HISTORY) history.removeFirst();
        history.add(song);
        historyIndex = history.size() - 1;
    }

    UUID next(UUID current, Repeat repeat, Set<UUID> excluded) {
        if (!shuffled) return ordered(current, repeat, excluded, 1);
        while (historyIndex < history.size() - 1) {
            UUID next = history.get(++historyIndex);
            if (valid.contains(next) && !excluded.contains(next)) return next;
        }
        remaining.removeAll(excluded);
        if (remaining.isEmpty() && repeat == Repeat.ALL) {
            remaining.addAll(members);
            remaining.retainAll(valid);
            remaining.removeAll(excluded);
        }
        if (remaining.isEmpty()) return null;
        int index = random.nextInt(remaining.size());
        if (remaining.size() > 1 && remaining.get(index).equals(current)) {
            index = (index + 1) % remaining.size();
        }
        return remaining.remove(index);
    }

    UUID previous(UUID current, Repeat repeat, Set<UUID> excluded) {
        if (!shuffled) return ordered(current, repeat, excluded, -1);
        while (historyIndex > 0) {
            UUID previous = history.get(--historyIndex);
            if (valid.contains(previous) && !excluded.contains(previous)) return previous;
        }
        return null;
    }

    private UUID ordered(UUID current, Repeat repeat, Set<UUID> excluded, int step) {
        if (members.isEmpty()) return null;
        int index = (current == null ? -1 : members.indexOf(current)) + step;
        for (int i = 0; i < members.size(); i++, index += step) {
            if (index < 0 || index >= members.size()) {
                if (repeat != Repeat.ALL) return null;
                index = Math.floorMod(index, members.size());
            }
            UUID candidate = members.get(index);
            if (valid.contains(candidate) && !excluded.contains(candidate)) return candidate;
        }
        return null;
    }
}
