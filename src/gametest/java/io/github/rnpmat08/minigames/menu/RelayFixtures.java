package io.github.rnpmat08.minigames.menu;

import io.github.rnpmat08.minigames.game.relay.ColorRelay;
import io.github.rnpmat08.minigames.game.relay.RelayCard;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import static io.github.rnpmat08.minigames.game.relay.ColorRelay.Phase.PLAY;
import static io.github.rnpmat08.minigames.game.relay.RelayCard.Color.*;
import static io.github.rnpmat08.minigames.game.relay.RelayCard.Kind.*;
import static io.github.rnpmat08.minigames.game.relay.RelayCard.action;
import static io.github.rnpmat08.minigames.game.relay.RelayCard.number;

public final class RelayFixtures {
    private static final ColorRelay.Delay MISS = new ColorRelay.Delay(1, 1, 1);
    static final ColorRelay.Timing TIMING = new ColorRelay.Timing(120, 32, MISS, MISS, 4, false);

    /** The longest valid names: 16 wide Latin letters and 16 wide CJK characters. */
    public static final String LONG_LATIN = "MMMMMMMMMMMMMMMM";
    public static final String LONG_CJK = "龍".repeat(16);
    private static final List<io.github.rnpmat08.minigames.game.poker.PokerIdentity> LONG_NAMES = List.of(
            new io.github.rnpmat08.minigames.game.poker.PokerIdentity(LONG_LATIN, "", false),
            new io.github.rnpmat08.minigames.game.poker.PokerIdentity(LONG_CJK, "", false));

    private RelayFixtures() { }

    /** A long-named bot's LAST CARD reaction window while another long-named bot's catch notice is still showing. */
    public static void installLongNameReaction(ServerLevel level, BlockPos table, UUID owner) {
        var turn = new ColorRelay.Turn(2, 1, RED, ColorRelay.Phase.REACTION, -1, false, 0, -1, 0, 1200);
        var reaction = new ColorRelay.Reaction(new ColorRelay.Prompt(UUID.randomUUID(), 1, 0, 1200, 1200),
                List.of(-1, -1, -1), List.of());
        var notice = new ColorRelay.CatchNotice(UUID.randomUUID(), 2, 1, 2, 90, ColorRelay.CallOutcome.CAUGHT);
        installLongNames(level, table, owner, turn, number(RED, 4), reaction, notice);
    }

    /** A long-named bot must answer a +2 stack while a long-named bot's false-catch notice is showing. */
    public static void installLongNamePenalty(ServerLevel level, BlockPos table, UUID owner) {
        var turn = new ColorRelay.Turn(1, 1, RED, PLAY, -1, false, 2, -1, 0, 1200);
        var notice = new ColorRelay.CatchNotice(UUID.randomUUID(), 2, 2, 2, 90, ColorRelay.CallOutcome.FALSE_CATCH);
        installLongNames(level, table, owner, turn, action(RED, DRAW_TWO), null, notice);
    }

    private static void installLongNames(ServerLevel level, BlockPos table, UUID owner, ColorRelay.Turn turn,
                                         RelayCard top, ColorRelay.Reaction reaction, ColorRelay.CatchNotice notice) {
        List<RelayCard> human = List.of(number(BLUE, 5), number(GREEN, 7));
        List<RelayCard> first = List.of(number(YELLOW, 3));
        List<RelayCard> second = List.of(number(GREEN, 2), number(BLUE, 1), number(YELLOW, 9));
        var stock = new ArrayList<>(RelayCard.deck());
        stock.remove(top);
        for (var hand : List.of(human, first, second)) hand.forEach(stock::remove);
        var snapshot = new ColorRelay.Snapshot(List.of(human, first, second), stock, List.of(top), turn, reaction,
                "Long-name fixture.", new ColorRelay.Round(ColorRelay.Mode.QUICK, List.of(), notice));
        RelayTableSessions.get(level).put(new RelayTableSessions.Session(table, owner,
                ColorRelay.restore(snapshot, new Random(61), TIMING), LONG_NAMES));
    }

    public static void playFirstCard(ServerPlayer player) {
        var menu = (RelayMenu) player.containerMenu;
        var state = menu.frame(player);
        if (!menu.accept(player, new RelayNetwork.Command(state.menu(), state.binding(), state.revision(),
                RelayNetwork.Action.PLAY, 0, null, List.of(), List.of()))) {
            throw new AssertionError("The server did not accept the fixture card");
        }
    }

    public static void installRelay(ServerLevel level, BlockPos table, UUID owner) {
        RelayTableSessions.get(level).put(new RelayTableSessions.Session(table, owner, playableRound()));
    }

    public static void installFinish(ServerLevel level, BlockPos table, UUID owner) {
        var game = fixture(action(null, DRAW_FOUR), BLUE, 4, List.of(action(null, DRAW_FOUR)), List.of(number(GREEN, 2)));
        RelayTableSessions.get(level).put(new RelayTableSessions.Session(table, owner, game));
    }

    public static void installRanking(ServerLevel level, BlockPos table, UUID owner) {
        RelayTableSessions.get(level).put(new RelayTableSessions.Session(table, owner, rankingRound()));
    }

    static ColorRelay rankingRound() {
        var first = number(RED, 5);
        var second = number(RED, 2);
        var last = number(YELLOW, 8);
        var top = number(RED, 4);
        var stock = new ArrayList<>(RelayCard.deck());
        List.of(first, second, last, top).forEach(stock::remove);
        var turn = new ColorRelay.Turn(0, 1, RED, PLAY, -1, false, 0, -1, 0, TIMING.botMoveTicks());
        return ColorRelay.restore(new ColorRelay.Snapshot(List.of(List.of(first), List.of(second), List.of(last)),
                stock, List.of(top), turn, null, "Ranking fixture.",
                new ColorRelay.Round(ColorRelay.Mode.RANKING, List.of(), null)), new Random(78), TIMING);
    }

    public static void installDealtRound(ServerLevel level, BlockPos table, UUID owner) {
        var declaration = new ColorRelay.Delay(8, 8, 0);
        var game = ColorRelay.start(1, new Random(25), new ColorRelay.Timing(60, 6, declaration, MISS));
        RelayTableSessions.get(level).put(new RelayTableSessions.Session(table, owner, game));
    }

    static ColorRelay playableRound() {
        return fixture(number(RED, 5), RED, 0, List.of(number(BLUE, 5), action(BLUE, DRAW_TWO), number(GREEN, 7)),
                List.of(action(GREEN, DRAW_TWO), number(RED, 7), number(BLUE, 1)));
    }

    public static void installBatch(ServerLevel level, BlockPos table, UUID owner) {
        RelayTableSessions.get(level).put(new RelayTableSessions.Session(table, owner, batchRound()));
    }

    public static void installScrollableHand(ServerLevel level, BlockPos table, UUID owner) {
        var human = new ArrayList<RelayCard>();
        for (int value = 0; value < 9; value++) human.add(number(BLUE, value));
        human.add(number(RED, 7));
        var game = fixture(number(RED, 9), RED, 0, human, List.of(number(YELLOW, 2)));
        RelayTableSessions.get(level).put(new RelayTableSessions.Session(table, owner, game));
    }

    public static void installDrawnBatch(ServerLevel level, BlockPos table, UUID owner) {
        var game = batchRound();
        var saved = game.snapshot();
        var stock = new ArrayList<>(saved.stock());
        var opener = number(RED, 5);
        stock.remove(opener);
        stock.add(opener);
        game = ColorRelay.restore(new ColorRelay.Snapshot(saved.hands(), stock, saved.discard(),
                saved.turn(), null, saved.message()), new Random(52), TIMING);
        if (!game.draw(0)) throw new IllegalStateException("Fixture draw failed");
        RelayTableSessions.get(level).put(new RelayTableSessions.Session(table, owner, game));
    }

    static ColorRelay batchRound() {
        return fixture(number(RED, 4), RED, 0,
                List.of(number(BLUE, 5), action(null, CHOOSE_COLOR), number(RED, 5), number(GREEN, 5)),
                List.of(number(YELLOW, 2)));
    }

    private static ColorRelay fixture(RelayCard top, RelayCard.Color active, int stack, List<RelayCard> human,
                                      List<RelayCard> bot) {
        var stock = new ArrayList<>(RelayCard.deck());
        stock.remove(top);
        human.forEach(stock::remove);
        bot.forEach(stock::remove);
        var turn = new ColorRelay.Turn(0, 1, active, PLAY, -1, false, stack, -1, 0, TIMING.botMoveTicks());
        var snapshot = new ColorRelay.Snapshot(List.of(human, bot), stock, List.of(top), turn, null, "Game started.");
        return ColorRelay.restore(snapshot, new Random(52), TIMING);
    }
}
