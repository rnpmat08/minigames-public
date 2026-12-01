package io.github.rnpmat08.minigames.game.poker;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Random;

public final class Holdem {
    public static final int SMALL_BLIND = 10;
    public static final int BIG_BLIND = 20;
    public static final int DEFAULT_STACK = 1_000;
    public static final int MAX_STACK = 1_000_000;

    public enum Phase { PREFLOP, FLOP, TURN, RIVER, COMPLETE }
    public enum Action { CHECK, CALL, BET, RAISE, FOLD, ALL_IN }
    public enum Status { ACTIVE, FOLDED, ALL_IN, ELIMINATED }

    public record Options(int toCall, int minTarget, int maxTarget, boolean canRaise, int contestableAfterCall) {
    }

    public record SeatView(int stack, int streetChips, Status status, int payout, int returned,
                           List<Card> revealed, HandRank.Category showdownRank) {
    }

    // Contains unrevealed cards. Only the server's save code should use this representation.
    public record Snapshot(List<SeatSnapshot> seats, List<Card> deck, int cursor, List<Card> board,
                           int dealer, int smallBlind, int bigBlind, int actor, int currentBet, int lastRaise,
                           int handNumber, Phase phase, boolean showdown) {
        public Snapshot {
            seats = List.copyOf(seats);
            deck = List.copyOf(deck);
            board = List.copyOf(board);
        }
    }

    public record SeatSnapshot(int stack, int street, int committed, int actedAt, int payout, int returned,
                               Status status, List<Card> hole) {
        public SeatSnapshot {
            hole = List.copyOf(hole);
        }
    }

    private static final class Seat {
        int stack;
        int street;
        int committed;
        int actedAt;
        int payout;
        int returned;
        HandRank.Category showdownRank;
        Status status = Status.ACTIVE;
        final List<Card> hole = new ArrayList<>(2);

        Seat(int stack) {
            this.stack = stack;
        }
    }

    private final Seat[] seats;
    private final Random random;
    private final List<Card> board = new ArrayList<>(5);
    private List<Card> deck = List.of();
    private int cursor;
    private int dealer = -1;
    private int smallBlind;
    private int bigBlind;
    private int actor = -1;
    private int currentBet;
    private int lastRaise;
    private int handNumber;
    private Phase phase = Phase.COMPLETE;
    private boolean showdown;

    public Holdem(int botCount, int stack, Random random) {
        if (botCount < 1 || botCount > 3 || stack < BIG_BLIND * 5 || stack > MAX_STACK) {
            throw new IllegalArgumentException("Choose 1–3 bots and 100–1,000,000 starting chips");
        }
        this.random = Objects.requireNonNull(random);
        seats = new Seat[botCount + 1];
        Arrays.setAll(seats, index -> new Seat(stack));
    }

    public Snapshot snapshot() {
        var savedSeats = Arrays.stream(seats).map(seat -> new SeatSnapshot(seat.stack, seat.street,
                seat.committed, seat.actedAt, seat.payout, seat.returned, seat.status, seat.hole)).toList();
        return new Snapshot(savedSeats, deck, cursor, board, dealer, smallBlind, bigBlind,
                actor, currentBet, lastRaise, handNumber, phase, showdown);
    }

    public static Holdem restore(Snapshot saved, Random random) {
        int size = saved.seats.size();
        require(size >= 2 && size <= 4, "Invalid saved seat count");
        require(saved.handNumber > 0 && saved.dealer >= 0 && saved.dealer < size
                && saved.smallBlind >= 0 && saved.smallBlind < size && saved.bigBlind >= 0 && saved.bigBlind < size
                && saved.dealer != saved.bigBlind && saved.smallBlind != saved.bigBlind,
                "Invalid saved positions");
        require(saved.deck.size() == 52 && new HashSet<>(saved.deck).size() == 52
                && saved.cursor >= 0 && saved.cursor <= 52, "Invalid saved deck");
        boolean complete = saved.phase == Phase.COMPLETE;
        int boardSize = saved.board.size();
        require(switch (saved.phase) {
            case PREFLOP -> boardSize == 0;
            case FLOP -> boardSize == 3;
            case TURN -> boardSize == 4;
            case RIVER -> boardSize == 5;
            case COMPLETE -> boardSize == 0 || boardSize >= 3 && boardSize <= 5;
        }, "Invalid saved board size");
        require(!saved.showdown || complete && boardSize == 5, "Invalid saved showdown");
        require(complete ? saved.actor == -1 && saved.currentBet == 0 : saved.actor >= 0 && saved.actor < size,
                "Invalid saved turn");
        require(saved.currentBet >= 0 && saved.currentBet <= MAX_STACK * size
                && saved.lastRaise >= BIG_BLIND && saved.lastRaise <= MAX_STACK * size, "Invalid saved bet");

        Holdem game = new Holdem(size - 1, DEFAULT_STACK, random);
        var dealt = new HashSet<>(saved.board);
        require(dealt.size() == boardSize, "Duplicate board card");
        int total = 0;
        int maxChips = MAX_STACK * size;
        for (int i = 0; i < size; i++) {
            SeatSnapshot source = saved.seats.get(i);
            require(source.stack >= 0 && source.stack <= maxChips
                    && source.street >= 0 && source.committed >= source.street && source.committed <= maxChips
                    && source.payout >= 0 && source.payout <= source.stack
                    && source.returned >= 0 && source.returned <= source.stack - source.payout,
                    "Invalid saved chip balance");
            require(complete ? source.committed == 0 : source.payout == 0 && source.returned == 0,
                    "Invalid saved commitments");
            require(source.actedAt >= -1 && source.actedAt <= maxChips, "Invalid saved betting history");
            require(source.hole.size() == (source.status == Status.ELIMINATED ? 0 : 2), "Invalid saved hole cards");
            for (Card card : source.hole) require(dealt.add(card), "Duplicate dealt card");
            Seat seat = game.seats[i];
            seat.stack = source.stack;
            seat.street = source.street;
            seat.committed = source.committed;
            seat.actedAt = source.actedAt;
            seat.payout = source.payout;
            seat.returned = source.returned;
            seat.status = source.status;
            seat.hole.addAll(source.hole);
            if (saved.showdown && isLive(seat)) seat.showdownRank = HandRank.category(evaluate(seat.hole, saved.board));
            total += seat.stack + seat.committed;
        }
        require(total >= BIG_BLIND * 5 * size && total <= maxChips && total % size == 0,
                "Invalid saved chip supply");
        require(saved.cursor == dealt.size() + Math.max(0, boardSize - 2)
                && new HashSet<>(saved.deck.subList(0, saved.cursor)).containsAll(dealt), "Invalid saved deck position");
        require(complete || game.seats[saved.actor].status == Status.ACTIVE, "Invalid saved acting seat");
        game.deck = saved.deck;
        game.cursor = saved.cursor;
        game.board.addAll(saved.board);
        game.dealer = saved.dealer;
        game.smallBlind = saved.smallBlind;
        game.bigBlind = saved.bigBlind;
        game.actor = saved.actor;
        game.currentBet = saved.currentBet;
        game.lastRaise = saved.lastRaise;
        game.handNumber = saved.handNumber;
        game.phase = saved.phase;
        game.showdown = saved.showdown;
        return game;
    }

    public boolean canStart() {
        return phase == Phase.COMPLETE && seats[0].stack > 0
                && Arrays.stream(seats).filter(seat -> seat.stack > 0).count() > 1;
    }

    public void startHand() {
        if (!canStart()) throw new IllegalStateException("Cannot start another hand");
        for (Seat seat : seats) {
            seat.status = seat.stack == 0 ? Status.ELIMINATED : Status.ACTIVE;
            seat.hole.clear();
            seat.street = seat.committed = seat.payout = seat.returned = 0;
            seat.actedAt = -1;
            seat.showdownRank = null;
        }
        int participants = liveCount();
        if (handNumber == 0) {
            dealer = nextLive(dealer);
            smallBlind = participants == 2 ? dealer : nextLive(dealer);
            bigBlind = nextLive(smallBlind);
        } else if (participants == 2) {
            bigBlind = nextLive(bigBlind);
            dealer = nextLive(bigBlind);
            smallBlind = dealer;
        } else {
            // The button and small blind can land on empty seats after an elimination.
            dealer = smallBlind;
            smallBlind = bigBlind;
            bigBlind = nextLive(bigBlind);
        }

        board.clear();
        deck = new ArrayList<>(Card.deck());
        Collections.shuffle(deck, random);
        cursor = 0;
        for (int round = 0; round < 2; round++) {
            int index = dealer;
            for (int dealt = 0; dealt < participants; dealt++) {
                index = nextLive(index);
                seats[index].hole.add(draw());
            }
        }
        if (isLive(seats[smallBlind])) {
            commit(seats[smallBlind], Math.min(SMALL_BLIND, seats[smallBlind].stack));
        }
        commit(seats[bigBlind], Math.min(BIG_BLIND, seats[bigBlind].stack));
        currentBet = BIG_BLIND;
        lastRaise = BIG_BLIND;
        phase = Phase.PREFLOP;
        showdown = false;
        handNumber++;
        advance(bigBlind);
    }

    public Options options(int index) {
        if (index != actor || actor < 0) throw new IllegalArgumentException("Wait for your turn");
        Seat seat = seats[index];
        int target = seat.street + seat.stack;
        boolean canRaise = activeCount() > 1 && target > currentBet
                && (seat.actedAt < 0 || currentBet - seat.actedAt >= lastRaise);
        int toCall = Math.max(0, betToMatch(index) - seat.street);
        int commitment = seat.committed + Math.min(toCall, seat.stack);
        int contestable = Math.min(toCall, seat.stack);
        for (Seat other : seats) contestable += Math.min(other.committed, commitment);
        return new Options(toCall, currentBet + lastRaise, target, canRaise, contestable);
    }

    public void act(int index, Action action, int target) {
        Options options = options(index);
        Seat seat = seats[index];
        switch (action) {
            case FOLD -> seat.status = Status.FOLDED;
            case CHECK -> require(options.toCall == 0, "There is a wager to call");
            case CALL -> {
                require(options.toCall > 0, "There is no wager to call");
                commit(seat, Math.min(options.toCall, seat.stack));
            }
            case BET, RAISE -> {
                require(action == (currentBet == 0 ? Action.BET : Action.RAISE), "Incorrect wager action");
                wager(seat, options, target);
            }
            case ALL_IN -> {
                if (options.maxTarget > currentBet) {
                    wager(seat, options, options.maxTarget);
                } else {
                    require(options.toCall >= seat.stack, "Chips exceed the amount you can call");
                    commit(seat, seat.stack);
                }
            }
        }
        seat.actedAt = currentBet;
        advance(index);
    }

    private void wager(Seat seat, Options options, int target) {
        require(options.canRaise && target > currentBet && target <= options.maxTarget,
                "Wager is unavailable or exceeds your stack");
        require(target >= options.minTarget || target == options.maxTarget, "Wager is below the minimum");
        int increase = target - currentBet;
        if (increase >= lastRaise) lastRaise = increase;
        currentBet = target;
        commit(seat, target - seat.street);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }

    private void advance(int after) {
        actor = -1;
        while (liveCount() > 1) {
            int active = activeCount();
            for (int offset = 1; offset <= seats.length; offset++) {
                int index = (after + offset) % seats.length;
                Seat seat = seats[index];
                if (seat.status == Status.ACTIVE && (seat.street < betToMatch(index)
                        || (active > 1 && seat.actedAt < 0))) {
                    actor = index;
                    return;
                }
            }
            if (phase == Phase.RIVER) break;
            phase = Phase.values()[phase.ordinal() + 1];
            draw(); // Burn one card before exposing the next street.
            do {
                board.add(draw());
            } while (board.size() < 3);
            currentBet = 0;
            lastRaise = BIG_BLIND;
            for (Seat seat : seats) {
                seat.street = 0;
                seat.actedAt = -1;
            }
            after = dealer;
        }
        settle();
    }

    private int betToMatch(int index) {
        if (activeCount() > 1) return currentBet;
        int match = 0;
        for (int other = 0; other < seats.length; other++) {
            if (other != index) match = Math.max(match, seats[other].street);
        }
        return match;
    }

    private void settle() {
        showdown = liveCount() > 1;
        int[] scores = new int[seats.length];
        for (int i = 0; i < seats.length; i++) {
            if (isLive(seats[i])) {
                scores[i] = showdown ? evaluate(seats[i].hole, board) : 1;
                if (showdown) seats[i].showdownRank = HandRank.category(scores[i]);
            }
        }

        int lower = 0;
        while (true) {
            int upper = Integer.MAX_VALUE;
            for (Seat seat : seats) {
                if (seat.committed > lower) upper = Math.min(upper, seat.committed);
            }
            if (upper == Integer.MAX_VALUE) break;

            int contributors = 0;
            Seat onlyContributor = null;
            int best = 0;
            int winners = 0;
            for (int i = 0; i < seats.length; i++) {
                if (seats[i].committed < upper) continue;
                contributors++;
                onlyContributor = seats[i];
                if (scores[i] > best) {
                    best = scores[i];
                    winners = 1;
                } else if (scores[i] == best && best > 0) {
                    winners++;
                }
            }

            int amount = (upper - lower) * contributors;
            if (contributors == 1) {
                onlyContributor.returned += amount;
            } else {
                if (winners == 0) throw new IllegalStateException("Pot has no eligible winner");
                int remainder = amount % winners;
                // Odd chips go clockwise from the dealer's left.
                for (int offset = 1; offset <= seats.length; offset++) {
                    int i = (dealer + offset) % seats.length;
                    if (seats[i].committed >= upper && scores[i] == best) {
                        seats[i].payout += amount / winners + (remainder > 0 ? 1 : 0);
                        if (remainder > 0) remainder--;
                    }
                }
            }
            lower = upper;
        }
        for (Seat seat : seats) {
            seat.stack += seat.payout + seat.returned;
            seat.committed = seat.street = 0;
        }
        currentBet = 0;
        phase = Phase.COMPLETE;
    }

    static int evaluate(List<Card> hole, List<Card> board) {
        List<Card> cards = new ArrayList<>(7);
        cards.addAll(hole);
        cards.addAll(board);
        return HandRank.evaluate(cards);
    }

    private Card draw() {
        return deck.get(cursor++);
    }

    private void commit(Seat seat, int amount) {
        seat.stack -= amount;
        seat.street += amount;
        seat.committed += amount;
        if (seat.stack == 0) seat.status = Status.ALL_IN;
    }

    private static boolean isLive(Seat seat) {
        return seat.status == Status.ACTIVE || seat.status == Status.ALL_IN;
    }

    private int nextLive(int after) {
        int index = after;
        do {
            index = (index + 1) % seats.length;
        } while (!isLive(seats[index]));
        return index;
    }

    private int liveCount() {
        return (int) Arrays.stream(seats).filter(Holdem::isLive).count();
    }

    private int activeCount() {
        return (int) Arrays.stream(seats).filter(seat -> seat.status == Status.ACTIVE).count();
    }

    public int actor() { return actor; }
    public int dealer() { return dealer; }
    public int smallBlind() { return seats[smallBlind].status == Status.ELIMINATED ? -1 : smallBlind; }
    public int bigBlind() { return bigBlind; }
    public int currentBet() { return currentBet; }
    public int handNumber() { return handNumber; }
    public Phase phase() { return phase; }
    public int pot() { return Arrays.stream(seats).mapToInt(seat -> seat.committed).sum(); }
    /** Matched chips committed above the smallest live all-in contribution. */
    public int sidePotChips() {
        int cap = Arrays.stream(seats).filter(seat -> seat.status == Status.ALL_IN)
                .mapToInt(seat -> seat.committed).min().orElse(Integer.MAX_VALUE);
        int total = 0;
        int largest = 0;
        int secondLargest = 0;
        for (Seat seat : seats) {
            int excess = Math.max(0, seat.committed - cap);
            total += excess;
            if (excess >= largest) {
                secondLargest = largest;
                largest = excess;
            } else {
                secondLargest = Math.max(secondLargest, excess);
            }
        }
        return total - (largest - secondLargest);
    }

    public int opponents(int viewer) { return liveCount() - (isLive(seats[viewer]) ? 1 : 0); }
    public List<Card> board() { return List.copyOf(board); }
    public List<Card> hole(int viewer) { return List.copyOf(seats[viewer].hole); }

    public List<SeatView> publicSeats() {
        return Arrays.stream(seats).map(seat -> new SeatView(seat.stack, seat.street, seat.status,
                seat.payout, seat.returned, showdown && isLive(seat) ? List.copyOf(seat.hole) : List.of(),
                seat.showdownRank))
                .toList();
    }
}
