package io.github.rnpmat08.minigames.client.screen;

import java.text.NumberFormat;
import java.util.Locale;

/** Presentation-only values. No deck, opponent hole cards, or server session belongs here. */
public final class PokerUi {
    // Poker cards are 2.5 by 3.5 inches: exactly 5:7 in both display sizes.
    public static final int CARD_WIDTH = 20, CARD_HEIGHT = 28, COMPACT_CARD_HEIGHT = 21, CARD_GAP = 4;

    public static int cardWidth(int height) { return height * CARD_WIDTH / CARD_HEIGHT; }
    public static int cardRowWidth(int count, int height) { return count * cardWidth(height) + (count - 1) * CARD_GAP; }
    private static final int[][] SUITS = {
            {28, 62, 28, 127, 127, 54, 8, 28, 62}, // clubs
            {8, 28, 62, 127, 127, 127, 62, 28, 8}, // diamonds
            {54, 127, 127, 127, 62, 62, 28, 8, 0}, // hearts
            {8, 28, 62, 127, 127, 54, 8, 28, 62} // spades
    };

    private PokerUi() { }

    public record Layout(int width, int height) {
        public int bodyTop() { return 40; }
        public int footerTop() { return height - 80; }
        public int bodyBottom() { return footerTop() - 4; }
        public int bodyHeight() { return bodyBottom() - bodyTop(); }
    }

    public static Layout layout(int screenWidth, int screenHeight) {
        return new Layout(Math.min(600, screenWidth - 12), Math.min(470, screenHeight - 12));
    }

    static int setupBotRow(int seat) { return 52 + seat * 25; }

    public static int amount(String text) {
        if (text.isEmpty() || text.length() > 7) return -1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) < '0' || text.charAt(i) > '9') return -1;
        }
        return Integer.parseInt(text);
    }

    public enum Validation { VALID, EMPTY, WHOLE_CHIPS, UNAVAILABLE, ABOVE_CURRENT, MINIMUM, MAXIMUM }
    public enum RaiseMode { BY, TO }

    public record Rect(int x, int y, int width, int height) {
        public int right() { return x + width; }
        public int bottom() { return y + height; }
        public boolean overlaps(Rect other) {
            return x < other.right() && right() > other.x && y < other.bottom() && bottom() > other.y;
        }
    }

    /** All coordinates are panel-relative; the primary view never needs a scroll offset. */
    public record Table(Layout layout) {
        public boolean compact() { return layout.width < 520 || layout.height < 420; }
        public int footerTop() { return layout.height - 42; }
        public Rect seat(int seat, int count) {
            if (seat < 0 || seat >= count || count < 2 || count > 4) throw new IllegalArgumentException("Invalid seat");
            int width = layout.width;
            if (compact()) {
                if (seat == 0) return new Rect(6, footerTop() - 36, width - 12, 34);
                int cell = (width - 16) / 3;
                int column = count == 2 ? 1 : count == 3 ? (seat == 1 ? 0 : 2) : seat - 1;
                return new Rect(6 + column * cell, 20, cell - 4, 78);
            }
            int seatWidth = 172, seatHeight = 88;
            if (seat == 0) return new Rect((width - seatWidth) / 2, footerTop() - seatHeight - 6, seatWidth, seatHeight);
            boolean top = count == 2 || count == 4 && seat == 2;
            if (top) return new Rect((width - seatWidth) / 2, 24, seatWidth, seatHeight);
            boolean left = seat == 1;
            return new Rect(left ? 10 : width - seatWidth - 10, 142, seatWidth, seatHeight);
        }
        public Rect board() {
            int height = compact() ? COMPACT_CARD_HEIGHT : CARD_HEIGHT;
            int width = cardRowWidth(5, height);
            return new Rect((layout.width - width) / 2,
                    compact() ? footerTop() - 64 : 186, width, height);
        }
        public Rect cards(int seat, int count) {
            Rect panel = seat(seat, count);
            int height = compact() ? COMPACT_CARD_HEIGHT : CARD_HEIGHT;
            int width = cardRowWidth(2, height);
            if (compact() && seat == 0) return new Rect(panel.x + 118 + (60 - width) / 2, panel.y + 5, width, height);
            return new Rect(panel.x + (panel.width - width) / 2, panel.y + 43, width, height);
        }
    }

    public record Wager(int current, int committed, int minimum, int maximum, boolean available) {
        public Validation validate(String text) {
            return validate(text, RaiseMode.TO);
        }

        public int target(String text, RaiseMode mode) {
            int value = amount(text);
            if (value < 0) return -1;
            long total = (long) value + (mode == RaiseMode.BY ? current : 0);
            return total > Integer.MAX_VALUE ? -1 : (int) total;
        }

        public int minimumInput(RaiseMode mode) { return minimum - (mode == RaiseMode.BY ? current : 0); }
        public int maximumInput(RaiseMode mode) { return maximum - (mode == RaiseMode.BY ? current : 0); }
        public int legalMinimumInput(RaiseMode mode) { return Math.min(minimumInput(mode), maximumInput(mode)); }

        public int sliderInput(double position, RaiseMode mode) {
            int min = legalMinimumInput(mode);
            return min + (int) Math.round(position * (maximumInput(mode) - min));
        }

        public double sliderPosition(int input, RaiseMode mode) {
            int min = legalMinimumInput(mode);
            int range = maximumInput(mode) - min;
            return range == 0 ? 0 : Math.clamp((double) (input - min) / range, 0, 1);
        }

        public Validation validate(String text, RaiseMode mode) {
            if (!available) return Validation.UNAVAILABLE;
            if (text.isEmpty()) return Validation.EMPTY;
            int target = target(text, mode);
            if (target < 0) return Validation.WHOLE_CHIPS;
            if (target <= current) return Validation.ABOVE_CURRENT;
            if (target > maximum) return Validation.MAXIMUM;
            if (target < minimum && target != maximum) return Validation.MINIMUM;
            return Validation.VALID;
        }

        public int additional(String text) { return amount(text) - committed; }
        public int additional(String text, RaiseMode mode) { return target(text, mode) - committed; }
        public boolean shortAllInOnly() { return maximum < minimum; }
    }

    public static String chips(int value) { return NumberFormat.getIntegerInstance(Locale.US).format(value); }

    public static String rank(int code) {
        if (code < 1 || code > 52) return "";
        int rank = (code - 1) % 13 + 2;
        return rank <= 10 ? Integer.toString(rank) : "JQKA".substring(rank - 11, rank - 10);
    }

    public static String symbol(int code) {
        return code < 1 || code > 52 ? "" : new String[] {"♣", "♦", "♥", "♠"}[(code - 1) / 13];
    }

    public static int cardColor(int code) {
        int suit = (code - 1) / 13;
        return suit == 1 || suit == 2 ? 0xffa62432 : 0xff202427;
    }

    public static boolean suitPixel(int code, int x, int y) {
        return code >= 1 && code <= 52 && x >= 0 && x < 7 && y >= 0 && y < 9
                && (SUITS[(code - 1) / 13][y] & (1 << (6 - x))) != 0;
    }
}
