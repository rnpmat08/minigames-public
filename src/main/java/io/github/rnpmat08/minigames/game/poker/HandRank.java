package io.github.rnpmat08.minigames.game.poker;

import java.util.List;

public final class HandRank {
    public enum Category {
        HIGH_CARD, ONE_PAIR, TWO_PAIR, THREE_OF_A_KIND, STRAIGHT, FLUSH,
        FULL_HOUSE, FOUR_OF_A_KIND, STRAIGHT_FLUSH, ROYAL_FLUSH
    }

    private HandRank() {
    }

    public static int evaluate(List<Card> cards) {
        int size = cards.size();
        if (size < 5 || size > 7) {
            throw new IllegalArgumentException("Expected five to seven distinct cards");
        }
        int[] counts = new int[15];
        int[] suits = new int[4];
        int ranks = 0;
        for (Card card : cards) {
            int bit = 1 << card.rank();
            int suit = card.suit().ordinal();
            if ((suits[suit] & bit) != 0) {
                throw new IllegalArgumentException("Expected five to seven distinct cards");
            }
            ranks |= bit;
            suits[suit] |= bit;
            counts[card.rank()]++;
        }

        int flush = 0;
        for (int suit : suits) {
            if (Integer.bitCount(suit) >= 5) {
                flush = suit;
                int high = straightHigh(suit);
                if (high == 14) return score(Category.ROYAL_FLUSH, high);
                if (high > 0) return score(Category.STRAIGHT_FLUSH, high);
            }
        }

        int four = group(counts, 4, 0);
        if (four > 0) return score(Category.FOUR_OF_A_KIND, four, highest(ranks & ~(1 << four)));
        int three = group(counts, 3, 0);
        int pair = group(counts, 2, three);
        if (three > 0 && pair > 0) return score(Category.FULL_HOUSE, three, pair);
        if (flush != 0) return withKickers(Category.FLUSH, flush, 5);
        int straight = straightHigh(ranks);
        if (straight > 0) return score(Category.STRAIGHT, straight);
        if (three > 0) return withKickers(Category.THREE_OF_A_KIND, ranks, 2, three);
        if (pair > 0) {
            int second = group(counts, 2, pair);
            if (second > 0) return withKickers(Category.TWO_PAIR, ranks, 1, pair, second);
            return withKickers(Category.ONE_PAIR, ranks, 3, pair);
        }
        return withKickers(Category.HIGH_CARD, ranks, 5);
    }

    public static Category category(int score) {
        return Category.values()[score >>> 20];
    }

    private static int group(int[] counts, int size, int excluded) {
        for (int rank = 14; rank >= 2; rank--) {
            if (rank != excluded && counts[rank] >= size) return rank;
        }
        return 0;
    }

    private static int straightHigh(int ranks) {
        if ((ranks & (1 << 14)) != 0) ranks |= 1 << 1;
        for (int high = 14; high >= 5; high--) {
            if (((ranks >>> (high - 4)) & 31) == 31) return high;
        }
        return 0;
    }

    private static int highest(int ranks) {
        return 31 - Integer.numberOfLeadingZeros(ranks);
    }

    private static int withKickers(Category category, int ranks, int kickerCount, int... groups) {
        int[] values = new int[groups.length + kickerCount];
        for (int i = 0; i < groups.length; i++) {
            values[i] = groups[i];
            ranks &= ~(1 << groups[i]);
        }
        for (int i = groups.length; i < values.length; i++) {
            values[i] = highest(ranks);
            ranks &= ~(1 << values[i]);
        }
        return score(category, values);
    }

    private static int score(Category category, int... values) {
        int score = category.ordinal() << 20;
        for (int i = 0; i < values.length; i++) {
            score |= values[i] << (16 - 4 * i);
        }
        return score;
    }
}
