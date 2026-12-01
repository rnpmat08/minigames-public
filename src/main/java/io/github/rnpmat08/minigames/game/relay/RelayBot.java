package io.github.rnpmat08.minigames.game.relay;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;
import java.util.random.RandomGenerator;

import static io.github.rnpmat08.minigames.game.relay.RelayCard.Color;

/** Decisions use only this bot's hand, its legal indexes, and public turn information. */
final class RelayBot {
    private RelayBot() { }

    static List<Integer> choose(List<RelayCard> hand, List<Integer> legal, Color active, boolean drawn,
                                boolean stacking, int nextCount, IntUnaryOperator skipTargetCount, int reverseCount,
                                RandomGenerator random) {
        List<Integer> choice = List.of();
        double best = Double.NEGATIVE_INFINITY;
        for (int index : legal) {
            RelayCard card = hand.get(index);
            var single = List.of(index);
            double score = score(hand, single, active, nextCount, skipTargetCount, reverseCount) + random.nextDouble();
            if (score > best) {
                best = score;
                choice = single;
            }
            if (stacking || (drawn && card.kind() != RelayCard.Kind.NUMBER)) continue;
            var matching = new ArrayList<Integer>();
            for (int other = 0; other < hand.size(); other++) {
                if (other != index && ColorRelay.batchMatches(card, hand.get(other))) matching.add(other);
            }
            // For each possible final color and size, use hand order for the middle cards.
            for (int last : matching) {
                var move = new ArrayList<>(List.of(index));
                var middle = matching.iterator();
                while (move.size() < ColorRelay.MAX_BATCH) {
                    move.add(last);
                    score = score(hand, move, active, nextCount, skipTargetCount, reverseCount) + random.nextDouble();
                    if (score > best) {
                        best = score;
                        choice = List.copyOf(move);
                    }
                    move.removeLast();
                    if (!middle.hasNext()) break;
                    int other = middle.next();
                    if (other != last) move.add(other);
                }
            }
        }
        return choice;
    }

    private static double score(List<RelayCard> hand, List<Integer> move, Color active,
                                int nextCount, IntUnaryOperator skipTargetCount, int reverseCount) {
        if (move.size() == hand.size()) return 1000;
        var last = hand.get(move.getLast());
        var remaining = new ArrayList<>(hand);
        move.stream().sorted(java.util.Comparator.reverseOrder()).forEach(index -> remaining.remove(index.intValue()));
        Color color = last.needsColor() ? preferredColor(remaining, active) : last.color();
        int skipCount = last.kind() == RelayCard.Kind.SKIP ? skipTargetCount.applyAsInt(move.size()) : -1;
        boolean keepsTurn = skipCount == 0
                || last.kind() == RelayCard.Kind.REVERSE && move.size() % 2 != 0 && reverseCount == 0;
        if (keepsTurn && canFinishNext(remaining, last, color)) return 500 + move.size();
        double score = 5 * move.size() + 2.5 * Math.min(4, countColor(remaining, color))
                + 0.35 * playability(remaining, last, color);
        int[] numbers = new int[10];
        int reverses = 0;
        for (var card : remaining) {
            if (card.kind() == RelayCard.Kind.NUMBER && ++numbers[card.number()] > 1) score += 0.8;
            if (card.kind() == RelayCard.Kind.REVERSE && ++reverses > 1) score += 1;
        }
        return score + switch (last.kind()) {
            case NUMBER -> 0;
            case SKIP -> skipCount == 0 ? 7 : (nextCount <= 2 ? 8 : 2) - (skipCount <= 2 ? 3 : 0);
            case REVERSE -> move.size() % 2 == 0 ? 0 : reverseCount == 0 ? 7 : nextCount <= 2 && reverseCount > 2 ? 8 : 2;
            case DRAW_TWO -> nextCount <= 2 ? 8 : 3;
            case CHOOSE_COLOR -> remaining.size() <= 1 ? 5 : -8;
            case DRAW_FOUR -> nextCount <= 2 ? 8 : -2;
        };
    }

    private static boolean canFinishNext(List<RelayCard> hand, RelayCard top, Color active) {
        if (hand.size() > ColorRelay.MAX_BATCH) return false;
        for (var first : hand) {
            if (canFollow(first, hand, top, active)
                    && (hand.size() == 1 || hand.stream().filter(card -> ColorRelay.batchMatches(first, card)).count() == hand.size())) {
                return true;
            }
        }
        return false;
    }

    private static boolean canFollow(RelayCard card, List<RelayCard> hand, RelayCard top, Color active) {
        if (top.kind() == RelayCard.Kind.DRAW_TWO || top.kind() == RelayCard.Kind.DRAW_FOUR) {
            if (card.kind() != top.kind()) return false;
        }
        if (card.kind() == RelayCard.Kind.DRAW_FOUR) return countColor(hand, active) == 0;
        return card.kind() == RelayCard.Kind.CHOOSE_COLOR || card.color() == active
                || card.kind() == top.kind() && (card.kind() != RelayCard.Kind.NUMBER || card.number() == top.number());
    }

    private static double playability(List<RelayCard> remaining, RelayCard top, Color active) {
        boolean[] colors = new boolean[Color.values().length];
        int diversity = 0;
        int connected = 0;
        int legalFollowers = 0;
        int wilds = 0;
        int actions = 0;
        for (int index = 0; index < remaining.size(); index++) {
            var card = remaining.get(index);
            if (card.needsColor()) {
                wilds++;
            } else if (!colors[card.color().ordinal()]) {
                colors[card.color().ordinal()] = true;
                diversity++;
            }
            if (card.kind() != RelayCard.Kind.NUMBER && !card.needsColor()) actions++;
            if (canFollow(card, remaining, top, active)) legalFollowers++;
            for (int otherIndex = 0; otherIndex < remaining.size(); otherIndex++) {
                var other = remaining.get(otherIndex);
                if (index != otherIndex && (card.color() != null && card.color() == other.color()
                        || card.kind() == other.kind() && (card.kind() != RelayCard.Kind.NUMBER || card.number() == other.number()))) {
                    connected++;
                    break;
                }
            }
        }
        double endgame = remaining.size() <= 3 ? 1.5 : 1;
        return endgame * (2.5 * Math.min(3, legalFollowers) + 1.7 * Math.min(3, connected)
                + 2.5 * Math.min(2, wilds) + 0.55 * Math.min(3, actions)) + 0.7 * diversity;
    }

    static Color preferredColor(List<RelayCard> hand, Color active) {
        Color best = active;
        for (Color color : Color.values()) {
            if (countColor(hand, color) > countColor(hand, best)) best = color;
        }
        return best;
    }

    private static int countColor(List<RelayCard> hand, Color color) {
        int count = 0;
        for (RelayCard card : hand) if (card.color() == color) count++;
        return count;
    }
}
