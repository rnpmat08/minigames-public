package io.github.rnpmat08.minigames.game.poker;

import java.util.List;
import java.util.Random;

import static io.github.rnpmat08.minigames.game.poker.Holdem.Action.*;

public final class PokerBot {
    public record Decision(Holdem.Action action, int target) {
    }

    private PokerBot() {
    }

    public static Decision decide(PokerEquity.Perspective view, int pot,
                                  int stack, int currentBet, Holdem.Options options, Random random) {
        boolean preflop = view.board().isEmpty();
        var estimate = preflop ? null : PokerEquity.estimate(view, 96, new Random(random.nextLong()));
        double strength = preflop ? openingStrength(view.hole()) - 0.08 * (view.opponents() - 1) : estimate.equity();
        strength += random.nextDouble(-0.10, 0.10);
        int call = Math.min(stack, options.toCall());
        double price = call == 0 ? 0 : (double) call / options.contestableAfterCall();
        // Allow a conservative margin for future betting. There is no further street on the river.
        double margin = view.board().size() < 5 ? 0.06 + 0.08 * call / stack : 0.02;
        if (call > 0 && strength < price + margin) {
            return new Decision(FOLD, 0);
        }
        double raiseThreshold = preflop ? 0.66 : 0.70 - 0.08 * view.opponents();
        boolean valueRaise = strength > raiseThreshold && (preflop || estimate.win() > raiseThreshold - 0.10)
                && random.nextDouble() < 0.60;
        boolean bluff = call <= Holdem.BIG_BLIND && random.nextDouble() < 0.04;
        if (options.canRaise() && (valueRaise || bluff)) {
            int target = options.minTarget();
            if (valueRaise) target = Math.max(target, currentBet + pot / 2);
            if (target <= options.maxTarget() && (valueRaise || target < options.maxTarget())) {
                return new Decision(currentBet == 0 ? BET : RAISE, target);
            }
            if (valueRaise && strength > 0.84) return new Decision(ALL_IN, 0);
        }
        return new Decision(call > 0 ? CALL : CHECK, 0);
    }

    private static double openingStrength(List<Card> hole) {
        Card first = hole.getFirst();
        Card second = hole.getLast();
        int high = Math.max(first.rank(), second.rank());
        int low = Math.min(first.rank(), second.rank());
        if (high == low) return 0.52 + high * 0.026;
        double suited = first.suit() == second.suit() ? 0.06 : 0;
        double connected = high - low <= 2 ? 0.05 : 0;
        return 0.08 + high * 0.026 + low * 0.014 + suited + connected;
    }
}
