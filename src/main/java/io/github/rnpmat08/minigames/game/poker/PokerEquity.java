package io.github.rnpmat08.minigames.game.poker;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

public final class PokerEquity {
    public record Perspective(List<Card> hole, List<Card> board, int opponents) {
        public Perspective {
            hole = List.copyOf(hole);
            board = List.copyOf(board);
            var known = new HashSet<>(hole);
            known.addAll(board);
            if (hole.size() != 2 || (board.size() != 0 && (board.size() < 3 || board.size() > 5))
                    || known.size() != hole.size() + board.size() || opponents < 1 || opponents > 3) {
                throw new IllegalArgumentException("Invalid player perspective");
            }
        }
    }

    public record Estimate(double win, double tie, double equity) {
    }

    private PokerEquity() {
    }

    public static Estimate estimate(Perspective view, int samples, Random random) {
        if (samples < 1) throw new IllegalArgumentException("At least one sample is required");
        List<Card> remaining = new ArrayList<>(Card.deck());
        remaining.removeAll(view.hole);
        remaining.removeAll(view.board);
        int missing = 5 - view.board.size();
        int pairs = remaining.size() * (remaining.size() - 1) / 2;
        if (missing == 0 && view.opponents == 1 && samples >= pairs) {
            return exactHeadsUpRiver(view, remaining, pairs);
        }
        int draws = missing + 2 * view.opponents;
        int wins = 0;
        int ties = 0;
        double shares = 0;
        for (int sample = 0; sample < samples; sample++) {
            // The first draws of a partial Fisher-Yates shuffle form a uniform sample.
            for (int i = 0; i < draws; i++) {
                int next = random.nextInt(i, remaining.size());
                Card card = remaining.set(i, remaining.get(next));
                remaining.set(next, card);
            }
            List<Card> board = new ArrayList<>(view.board);
            board.addAll(remaining.subList(0, missing));
            int score = Holdem.evaluate(view.hole, board);
            int equal = 1;
            boolean beaten = false;
            for (int i = missing; i < draws; i += 2) {
                int opponent = Holdem.evaluate(remaining.subList(i, i + 2), board);
                if (opponent > score) {
                    beaten = true;
                    break;
                }
                if (opponent == score) equal++;
            }
            if (!beaten) {
                if (equal == 1) wins++;
                else ties++;
                shares += 1.0 / equal;
            }
        }
        return new Estimate((double) wins / samples, (double) ties / samples, shares / samples);
    }

    private static Estimate exactHeadsUpRiver(Perspective view, List<Card> remaining, int pairs) {
        int score = Holdem.evaluate(view.hole, view.board);
        int wins = 0;
        int ties = 0;
        for (int first = 0; first < remaining.size(); first++) {
            for (int second = first + 1; second < remaining.size(); second++) {
                int opponent = Holdem.evaluate(List.of(remaining.get(first), remaining.get(second)), view.board);
                if (score > opponent) wins++;
                else if (score == opponent) ties++;
            }
        }
        return new Estimate((double) wins / pairs, (double) ties / pairs, (wins + 0.5 * ties) / pairs);
    }
}
