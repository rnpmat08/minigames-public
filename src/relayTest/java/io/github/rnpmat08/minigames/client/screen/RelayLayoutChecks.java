package io.github.rnpmat08.minigames.client.screen;

import io.github.rnpmat08.minigames.game.relay.ColorRelay;
import io.github.rnpmat08.minigames.game.relay.RelayCard;
import java.util.HashSet;
import java.util.List;

import static io.github.rnpmat08.minigames.game.relay.RelayCard.Color.*;
import static io.github.rnpmat08.minigames.game.relay.RelayCard.Kind.*;

public final class RelayLayoutChecks {
    private RelayLayoutChecks() { }

    public static void verify() {
        var reversedDeck = RelayCard.deck().reversed();
        var expected = new java.util.ArrayList<RelayCard>();
        for (var color : RelayCard.Color.values()) {
            for (int number = 0; number <= 9; number++) {
                expected.add(RelayCard.number(color, number));
                if (number != 0) expected.add(RelayCard.number(color, number));
            }
            for (var kind : List.of(SKIP, REVERSE, DRAW_TWO)) {
                expected.add(RelayCard.action(color, kind));
                expected.add(RelayCard.action(color, kind));
            }
        }
        for (var kind : List.of(CHOOSE_COLOR, DRAW_FOUR)) {
            for (int i = 0; i < 4; i++) expected.add(RelayCard.action(null, kind));
        }
        var order = RelayHand.display(reversedDeck, true);
        if (!order.stream().map(reversedDeck::get).toList().equals(expected)) {
            throw new AssertionError("Every card face must have its specified display order");
        }
        for (int i = 1; i < order.size(); i++) {
            if (expected.get(i).equals(expected.get(i - 1)) && order.get(i) < order.get(i - 1)) {
                throw new AssertionError("Identical faces must keep their original index order");
            }
        }
        for (int width : new int[]{252, 312, 336}) {
            for (int height : new int[]{184, 212, 216}) {
                RelayLayout layout = new RelayLayout(width, height);
                if (layout.handCardHeight() < 12 || layout.handTop() + layout.handCardHeight() + 3 > layout.selectionStatusY()
                        || layout.selectionStatusY() + 9 >= layout.y(192)) {
                    throw new AssertionError("Hand, badge, selection status or footer overlap");
                }
                var locations = new HashSet<RelayLayout.Hit>();
                for (int position = 0; position < ColorRelay.PROMPT_POSITIONS; position++) {
                    var hit = layout.prompt(position);
                    if (hit.x() < layout.bayX() || hit.x() + hit.width() > width - 9
                            || hit.y() < layout.y(75) || hit.y() + hit.height() > layout.y(112)
                            || !hit.contains(hit.x() + hit.width() / 2, hit.y() + hit.height() / 2)
                            || hit.contains(hit.x() + hit.width(), hit.y())) {
                        throw new AssertionError("Reaction hit target escaped its activity bay");
                    }
                    locations.add(hit);
                }
                if (locations.size() < 100) throw new AssertionError("Too few distinct pixel positions");
                int centerX = layout.bayX() + 75;
                if (locations.stream().anyMatch(hit -> hit.contains(centerX, layout.y(82))
                        || hit.contains(centerX, layout.y(100)))) throw new AssertionError("Fixed central click can hit a prompt");
                int first = layout.firstCardX(layout.handCapacity());
                int end = first + (layout.handCapacity() - 1) * RelayLayout.CARD_STEP + RelayLayout.CARD_WIDTH;
                if (first < 28 || end > width - 28) throw new AssertionError("Hand overlaps scrolling controls");
            }
        }
        var cards = List.of(RelayCard.action(null, DRAW_FOUR), RelayCard.number(BLUE, 5), RelayCard.action(RED, SKIP),
                RelayCard.number(RED, 5), RelayCard.number(RED, 2), RelayCard.number(GREEN, 5),
                RelayCard.action(null, CHOOSE_COLOR), RelayCard.number(RED, 5));
        var selected = new RelayHand();
        var game = new ColorRelay.View(cards, List.of(8, 7), List.of(3, 7), cards.get(3), RED, 0, 1,
                ColorRelay.Phase.PLAY, -1, 0, -1, null, "", 1, 0, 0, ColorRelay.Round.QUICK, ColorRelay.Calls.INITIAL, 80, 1);
        selected.toggle(game, 3);
        selected.toggle(game, 1);
        selected.toggle(game, 5);
        if (!RelayHand.display(cards, false).equals(List.of(0, 1, 2, 3, 4, 5, 6, 7))
                || !RelayHand.display(cards, true).equals(List.of(4, 3, 7, 2, 5, 1, 6, 0))
                || selected.badge(5) != 3 || !selected.playable(game)) throw new AssertionError("Sort or selection order");
        selected.toggle(game, 1);
        if (!selected.selection().equals(List.of(3, 5)) || selected.badge(5) != 2) {
            throw new AssertionError("Deselection did not preserve sequence");
        }
    }
}
