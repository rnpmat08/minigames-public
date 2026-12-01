package io.github.rnpmat08.minigames.game.poker;

/** Positions relative to the center of the paired table, before rotating to block facing. */
public final class PokerSeating {
    public record Seat(float x, float z, float yaw) { }

    private PokerSeating() { }

    public static Seat squareSeat(int index, int count) {
        Seat seat = seat(index, count);
        return seat.x() == 0 ? seat : new Seat(Math.copySign(1.57f, seat.x()), 0, seat.yaw());
    }

    public static Seat seat(int index, int count) {
        if (count < 2 || count > 4 || index < 0 || index >= count) throw new IllegalArgumentException("Invalid seat");
        if (index == 0) return new Seat(0, 1.57f, 0);
        if (count == 2 || count == 4 && index == 2) return new Seat(0, -1.57f, 180);
        return index == 1 ? new Seat(-1.07f, 0, -90) : new Seat(1.07f, 0, 90);
    }
}
