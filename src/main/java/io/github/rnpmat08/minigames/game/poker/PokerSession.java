package io.github.rnpmat08.minigames.game.poker;

import java.util.List;
import java.util.Random;

/** Runs server-side turns until the human can act or the hand is complete. */
public final class PokerSession {
    private final Holdem game;
    private final Random botRandom;
    private final PokerRemarks remarks;
    /**
     * Each seat's latest public action this hand, for the table display. It is not saved, so a reopened
     * world shows no labels until seats act again. It holds only the action and the chips it moved.
     */
    private final LastAction[] lastActions = new LastAction[4];

    /**
     * A public action and its chips: the amount added for a call or an all-in, the street total for a bet
     * or raise, and zero for a check or fold. A bet, raise or call that uses a whole stack is an all-in.
     */
    public record LastAction(Holdem.Action action, int amount) { }

    public PokerSession(int bots, int chips, Random deckRandom, Random botRandom) {
        this(new Holdem(bots, chips, deckRandom), botRandom);
    }

    public PokerSession(Holdem game, Random botRandom) {
        this(game, botRandom, new PokerRemarks(new Random()));
    }

    PokerSession(Holdem game, Random botRandom, PokerRemarks remarks) {
        this.game = game;
        this.botRandom = botRandom;
        this.remarks = remarks;
        remarks.beginHand(game.handNumber());
    }

    public Holdem game() {
        return game;
    }

    public void startHand() {
        game.startHand();
        java.util.Arrays.fill(lastActions, null);
        remarks.beginHand(game.handNumber());
        playBots();
    }

    public void act(Holdem.Action action, int target) {
        apply(0, action, target);
        if ((action == Holdem.Action.BET || action == Holdem.Action.RAISE || action == Holdem.Action.ALL_IN)
                && game.actor() > 0) remarks.reacted(game.actor());
        playBots();
    }

    public List<PokerRemarks.Line> remarks() {
        return remarks.lines();
    }

    /** The seat's latest action this hand, or null before it has acted. */
    public LastAction lastAction(int seat) {
        return seat >= 0 && seat < lastActions.length ? lastActions[seat] : null;
    }

    private void apply(int seat, Holdem.Action action, int target) {
        var options = game.options(seat);
        int stack = game.publicSeats().get(seat).stack();
        boolean allIn = switch (action) {
            case ALL_IN -> true;
            case BET, RAISE -> options.maxTarget() == target;
            case CALL -> options.toCall() >= stack;
            default -> false;
        };
        var last = allIn ? new LastAction(Holdem.Action.ALL_IN, stack) : switch (action) {
            case CALL -> new LastAction(action, options.toCall());
            case BET, RAISE -> new LastAction(action, target);
            default -> new LastAction(action, 0);
        };
        game.act(seat, action, target);
        lastActions[seat] = last; // Recorded only after the engine accepts the action.
        if (game.phase() == Holdem.Phase.COMPLETE) {
            var seats = game.publicSeats();
            for (int bot = 1; bot < seats.size(); bot++) {
                var result = seats.get(bot);
                if (result.showdownRank() != null) remarks.result(bot, result.payout() > 0);
            }
        }
        remarks.acted(seat, action, allIn);
    }

    private void playBots() {
        while (game.actor() > 0) {
            int actor = game.actor();
            var options = game.options(actor);
            var view = new PokerEquity.Perspective(game.hole(actor), game.board(), game.opponents(actor));
            var decision = PokerBot.decide(view, game.pot(),
                    game.publicSeats().get(actor).stack(), game.currentBet(), options, botRandom);
            apply(actor, decision.action(), decision.target());
        }
    }
}
