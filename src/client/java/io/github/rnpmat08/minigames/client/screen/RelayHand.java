package io.github.rnpmat08.minigames.client.screen;

import io.github.rnpmat08.minigames.game.relay.ColorRelay;
import io.github.rnpmat08.minigames.game.relay.RelayCard;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/** Selection and display order both reference the original hand indexes. */
final class RelayHand {
    private static final Comparator<RelayCard> DISPLAY_ORDER =
            Comparator.comparing(RelayCard::color, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(RelayCard::kind)
                    .thenComparingInt(RelayCard::number);
    private final List<Integer> selected = new ArrayList<>();

    static List<Integer> display(List<RelayCard> hand, boolean sorted) {
        var indexes = IntStream.range(0, hand.size()).boxed();
        if (sorted) indexes = indexes.sorted(Comparator.comparing(hand::get, DISPLAY_ORDER));
        return indexes.toList();
    }

    void reset(int drawn) {
        selected.clear();
        if (drawn >= 0) selected.add(drawn);
    }

    void toggle(ColorRelay.View game, int index) {
        boolean drawn = game.phase() == ColorRelay.Phase.DRAWN;
        if (selected.remove(Integer.valueOf(index))) {
            if (drawn && index == game.drawnIndex()) selected.clear();
            return;
        }
        if (drawn && selected.isEmpty() && index != game.drawnIndex()) return;
        var card = game.hand().get(index);
        if (!selected.isEmpty() && (!(game.phase() == ColorRelay.Phase.PLAY || drawn) || game.penalty() != 0
                || (drawn && card.kind() != RelayCard.Kind.NUMBER)
                || !ColorRelay.batchMatches(game.hand().get(selected.getFirst()), card))) {
            if (drawn) return;
            selected.clear();
        }
        selected.add(index);
    }

    boolean playable(ColorRelay.View game) {
        return !selected.isEmpty() && game.legal().contains(selected.getFirst());
    }

    List<Integer> selection() { return List.copyOf(selected); }
    int badge(int index) { return selected.indexOf(index) + 1; }
}
