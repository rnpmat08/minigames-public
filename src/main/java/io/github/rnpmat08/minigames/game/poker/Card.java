package io.github.rnpmat08.minigames.game.poker;

import java.util.ArrayList;
import java.util.List;

public record Card(int rank, Suit suit) {
    public enum Suit { CLUBS, DIAMONDS, HEARTS, SPADES }

    public Card {
        if (rank < 2 || rank > 14 || suit == null) {
            throw new IllegalArgumentException("Invalid card");
        }
    }

    public static List<Card> deck() {
        List<Card> cards = new ArrayList<>(52);
        for (Suit suit : Suit.values()) {
            for (int rank = 2; rank <= 14; rank++) {
                cards.add(new Card(rank, suit));
            }
        }
        return List.copyOf(cards);
    }
}
