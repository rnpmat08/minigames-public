package io.github.rnpmat08.minigames.game.relay;

import java.util.ArrayList;
import java.util.List;

public record RelayCard(Color color, Kind kind, int number) {
    public static final int DECK_SIZE = 108;
    public static final int FACE_COUNT = 54;
    static final int LEGACY_DECK_SIZE = 96;
    private static final int FIRST_NINE_ID = 50;
    public enum Color {
        RED("Red", 0xFFB64552), YELLOW("Yellow", 0xFFECB954),
        GREEN("Green", 0xFF3B8C69), BLUE("Blue", 0xFF477ABB);

        private final String label;
        private final int ink;

        Color(String label, int ink) {
            this.label = label;
            this.ink = ink;
        }

        public String label() { return label; }
        public int ink() { return ink; }
    }

    public enum Kind {
        NUMBER, SKIP, REVERSE, DRAW_TWO, CHOOSE_COLOR, DRAW_FOUR
    }

    public RelayCard {
        if (kind == null || (color == null) != (kind == Kind.CHOOSE_COLOR || kind == Kind.DRAW_FOUR)
                || (kind == Kind.NUMBER ? number < 0 || number > 9 : number != -1)) {
            throw new IllegalArgumentException("Invalid Color Relay card");
        }
    }

    public static RelayCard number(Color color, int number) {
        return new RelayCard(color, Kind.NUMBER, number);
    }

    public static RelayCard action(Color color, Kind kind) {
        return new RelayCard(color, kind, -1);
    }

    public boolean needsColor() { return color == null; }

    public String symbol() {
        return switch (kind) {
            case NUMBER -> Integer.toString(number);
            case SKIP -> "Skip";
            case REVERSE -> "Turn";
            case DRAW_TWO -> "+2";
            case CHOOSE_COLOR -> "Color";
            case DRAW_FOUR -> "+4";
        };
    }

    public String label() {
        return switch (kind) {
            case CHOOSE_COLOR -> "Color choice";
            case DRAW_FOUR -> "+4";
            case REVERSE -> color.label() + " Reverse";
            default -> color.label() + " " + symbol();
        };
    }

    public int id() {
        return switch (kind) {
            case CHOOSE_COLOR -> 48;
            case DRAW_FOUR -> 49;
            case NUMBER -> number == 9 ? FIRST_NINE_ID + color.ordinal() : color.ordinal() * 12 + number;
            case SKIP -> color.ordinal() * 12 + 9;
            case REVERSE -> color.ordinal() * 12 + 10;
            case DRAW_TWO -> color.ordinal() * 12 + 11;
        };
    }

    public static RelayCard fromId(int id) {
        if (id < 0 || id >= FACE_COUNT) throw new IllegalArgumentException("Invalid Color Relay card ID");
        if (id >= FIRST_NINE_ID) return number(Color.values()[id - FIRST_NINE_ID], 9);
        if (id >= 48) return action(null, id == 48 ? Kind.CHOOSE_COLOR : Kind.DRAW_FOUR);
        Color color = Color.values()[id / 12];
        return switch (id % 12) {
            case 9 -> action(color, Kind.SKIP);
            case 10 -> action(color, Kind.REVERSE);
            case 11 -> action(color, Kind.DRAW_TWO);
            default -> number(color, id % 12);
        };
    }

    public static List<RelayCard> deck() {
        return deck(false);
    }

    static List<RelayCard> deck(boolean legacy) {
        var cards = new ArrayList<RelayCard>(legacy ? LEGACY_DECK_SIZE : DECK_SIZE);
        for (int id = 0; id < (legacy ? FIRST_NINE_ID : FACE_COUNT); id++) {
            RelayCard card = fromId(id);
            int copies = switch (card.kind) {
                case NUMBER -> card.number == 0 ? 1 : 2;
                case REVERSE -> legacy ? 1 : 2;
                case SKIP, DRAW_TWO -> 2;
                case CHOOSE_COLOR, DRAW_FOUR -> 4;
            };
            for (int i = 0; i < copies; i++) cards.add(card);
        }
        return List.copyOf(cards);
    }
}
