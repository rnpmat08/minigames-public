package io.github.rnpmat08.minigames.menu;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.rnpmat08.minigames.Minigames;
import io.github.rnpmat08.minigames.game.relay.ColorRelay;
import io.github.rnpmat08.minigames.game.relay.RelayCard;
import io.github.rnpmat08.minigames.game.poker.PokerIdentity;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** Per-dimension save data. The codec and full snapshots are used exclusively on the server. */
final class RelayTableSessions extends SavedData {
    private static final Codec<RelayCard> CARD = Codec.intRange(0, RelayCard.FACE_COUNT - 1).xmap(RelayCard::fromId, RelayCard::id);
    private static final Codec<RelayCard.Color> COLOR = Codec.intRange(0, 3)
            .xmap(index -> RelayCard.Color.values()[index], RelayCard.Color::ordinal);
    private static final Codec<ColorRelay.Phase> PHASE = Codec.intRange(0, ColorRelay.Phase.values().length - 1)
            .xmap(index -> ColorRelay.Phase.values()[index], ColorRelay.Phase::ordinal);
    private static final Codec<ColorRelay.Turn> TURN = RecordCodecBuilder.create(builder -> builder.group(
            Codec.INT.fieldOf("actor").forGetter(ColorRelay.Turn::actor),
            Codec.INT.fieldOf("direction").forGetter(ColorRelay.Turn::direction),
            COLOR.fieldOf("active").forGetter(ColorRelay.Turn::active),
            PHASE.fieldOf("phase").forGetter(ColorRelay.Turn::phase),
            Codec.INT.fieldOf("selected").forGetter(ColorRelay.Turn::selected),
            Codec.BOOL.fieldOf("from_draw").forGetter(ColorRelay.Turn::playedFromDraw),
            Codec.LONG.fieldOf("penalty").forGetter(ColorRelay.Turn::penalty),
            Codec.INT.fieldOf("winner").forGetter(ColorRelay.Turn::winner),
            Codec.INT.fieldOf("dry_passes").forGetter(ColorRelay.Turn::dryPasses),
            Codec.INT.fieldOf("bot_wait").forGetter(ColorRelay.Turn::botWait)
    ).apply(builder, ColorRelay.Turn::new));
    private static final Codec<ColorRelay.Prompt> PROMPT = RecordCodecBuilder.create(builder -> builder.group(
            UUIDUtil.CODEC.fieldOf("id").forGetter(ColorRelay.Prompt::id),
            Codec.INT.fieldOf("declarer").forGetter(ColorRelay.Prompt::declarer),
            Codec.INT.fieldOf("position").forGetter(ColorRelay.Prompt::position),
            Codec.INT.fieldOf("remaining").forGetter(ColorRelay.Prompt::remaining),
            Codec.INT.fieldOf("duration").forGetter(ColorRelay.Prompt::duration)
    ).apply(builder, ColorRelay.Prompt::new));
    private static final Codec<ColorRelay.Reaction> REACTION = RecordCodecBuilder.create(builder -> builder.group(
            PROMPT.fieldOf("prompt").forGetter(ColorRelay.Reaction::prompt),
            Codec.INT.listOf(2, 4).fieldOf("bot_delays").forGetter(ColorRelay.Reaction::botDelays),
            Codec.intRange(0, ColorRelay.PROMPT_POSITIONS - 1).listOf(0, 3)
                    .optionalFieldOf("bot_positions", List.of()).forGetter(ColorRelay.Reaction::botPositions)
    ).apply(builder, ColorRelay.Reaction::new));
    private static final Codec<ColorRelay.CallOutcome> OUTCOME = Codec.intRange(0, ColorRelay.CallOutcome.values().length - 1)
            .xmap(index -> ColorRelay.CallOutcome.values()[index], ColorRelay.CallOutcome::ordinal);
    private static final Codec<ColorRelay.CatchNotice> NOTICE = RecordCodecBuilder.create(builder -> builder.group(
            UUIDUtil.CODEC.fieldOf("id").forGetter(ColorRelay.CatchNotice::id),
            Codec.INT.fieldOf("catcher").forGetter(ColorRelay.CatchNotice::catcher),
            Codec.INT.fieldOf("caught").forGetter(ColorRelay.CatchNotice::caught),
            Codec.INT.fieldOf("drawn").forGetter(ColorRelay.CatchNotice::drawn),
            Codec.INT.fieldOf("ticks").forGetter(ColorRelay.CatchNotice::ticks),
            OUTCOME.optionalFieldOf("outcome", ColorRelay.CallOutcome.CAUGHT).forGetter(ColorRelay.CatchNotice::outcome)
    ).apply(builder, ColorRelay.CatchNotice::new));
    private static final Codec<ColorRelay.Mode> MODE = Codec.intRange(0, ColorRelay.Mode.values().length - 1)
            .xmap(index -> ColorRelay.Mode.values()[index], ColorRelay.Mode::ordinal);
    private static final Codec<ColorRelay.Round> ROUND = RecordCodecBuilder.create(builder -> builder.group(
            MODE.fieldOf("mode").forGetter(ColorRelay.Round::mode),
            Codec.INT.listOf(0, 4).fieldOf("standings").forGetter(ColorRelay.Round::standings),
            NOTICE.optionalFieldOf("catch").forGetter(round -> Optional.ofNullable(round.notice()))
    ).apply(builder, (mode, standings, notice) -> new ColorRelay.Round(mode, standings, notice.orElse(null))));
    private static final Codec<ColorRelay.Protection> PROTECTION = RecordCodecBuilder.create(builder -> builder.group(
            Codec.INT.fieldOf("declarer").forGetter(ColorRelay.Protection::declarer),
            Codec.LONG.fieldOf("through").forGetter(ColorRelay.Protection::through),
            OUTCOME.fieldOf("outcome").forGetter(ColorRelay.Protection::outcome),
            Codec.LONG.listOf(2, 4).fieldOf("scheduled").forGetter(ColorRelay.Protection::botCalls)
    ).apply(builder, ColorRelay.Protection::new));
    private static final Codec<ColorRelay.Calls> CALLS = RecordCodecBuilder.create(builder -> builder.group(
            UUIDUtil.CODEC.fieldOf("context").forGetter(ColorRelay.Calls::context),
            Codec.LONG.fieldOf("clock").forGetter(ColorRelay.Calls::clock),
            Codec.INT.fieldOf("caller").forGetter(ColorRelay.Calls::caller),
            Codec.LONG.fieldOf("through").forGetter(ColorRelay.Calls::through),
            Codec.INT.fieldOf("attempted").forGetter(ColorRelay.Calls::attempted),
            PROTECTION.optionalFieldOf("protection").forGetter(calls -> Optional.ofNullable(calls.protection())),
            Codec.intRange(0, 4).listOf(4, 4).fieldOf("memory").forGetter(ColorRelay.Calls::memory)
    ).apply(builder, (context, clock, caller, through, attempted, protection, memory) ->
            new ColorRelay.Calls(context, clock, caller, through, attempted, protection.orElse(null), memory)));
    private static final Codec<ColorRelay.Snapshot> SNAPSHOT = RecordCodecBuilder.create(builder -> builder.group(
            CARD.listOf(0, RelayCard.DECK_SIZE).listOf(2, 4).fieldOf("hands").forGetter(ColorRelay.Snapshot::hands),
            CARD.listOf(0, RelayCard.DECK_SIZE).fieldOf("stock").forGetter(ColorRelay.Snapshot::stock),
            CARD.listOf(1, RelayCard.DECK_SIZE).fieldOf("discard").forGetter(ColorRelay.Snapshot::discard),
            TURN.fieldOf("turn").forGetter(ColorRelay.Snapshot::turn),
            REACTION.optionalFieldOf("reaction").forGetter(state -> Optional.ofNullable(state.reaction())),
            Codec.STRING.fieldOf("message").forGetter(ColorRelay.Snapshot::message),
            ROUND.optionalFieldOf("round", ColorRelay.Round.QUICK).forGetter(ColorRelay.Snapshot::round),
            CALLS.optionalFieldOf("calls", ColorRelay.Calls.EMPTY).forGetter(ColorRelay.Snapshot::calls)
    ).apply(builder, (hands, stock, discard, turn, reaction, message, round, calls) ->
            new ColorRelay.Snapshot(hands, stock, discard, turn, reaction.orElse(null), message, round, calls)));
    private static final Codec<ColorRelay> GAME = SNAPSHOT.comapFlatMap(snapshot -> {
        try {
            return DataResult.success(ColorRelay.restore(snapshot, new SecureRandom(), ColorRelay.Timing.DEFAULT));
        } catch (IllegalArgumentException exception) {
            return DataResult.error(exception::getMessage);
        }
    }, ColorRelay::snapshot);

    record Session(BlockPos pos, UUID owner, ColorRelay game, List<PokerIdentity> profiles) {
        Session(BlockPos pos, UUID owner, ColorRelay game) {
            this(pos, owner, game, List.of());
        }

        Session {
            if (profiles.isEmpty()) {
                profiles = java.util.stream.IntStream.rangeClosed(1, game.botCount())
                        .mapToObj(seat -> new PokerIdentity(ColorRelay.name(seat), "", false)).toList();
            }
            profiles = PokerIdentity.seats(game.botCount(), profiles);
            game.setBotNames(profiles.stream().map(PokerIdentity::name).toList());
        }

        private static final Codec<Session> CODEC = RecordCodecBuilder.create(builder -> builder.group(
                BlockPos.CODEC.fieldOf("position").forGetter(Session::pos),
                UUIDUtil.CODEC.fieldOf("owner").forGetter(Session::owner),
                GAME.fieldOf("game").forGetter(Session::game),
                PokerTableSessions.IDENTITY.listOf(0, 3).optionalFieldOf("profiles", List.of()).forGetter(Session::profiles)
        ).apply(builder, Session::new));
    }

    record Setup(BlockPos pos, UUID owner, int bots, ColorRelay.Mode mode, List<PokerIdentity> profiles) {
        Setup { profiles = List.copyOf(profiles); }

        private static final Codec<Setup> CODEC = RecordCodecBuilder.create(builder -> builder.group(
                BlockPos.CODEC.fieldOf("position").forGetter(Setup::pos),
                UUIDUtil.CODEC.fieldOf("owner").forGetter(Setup::owner),
                Codec.intRange(1, 3).fieldOf("bots").forGetter(Setup::bots),
                MODE.fieldOf("mode").forGetter(Setup::mode),
                PokerTableSessions.IDENTITY.listOf(0, 3).fieldOf("profiles").forGetter(Setup::profiles)
        ).apply(builder, Setup::new));
    }

    private record SetupKey(BlockPos pos, UUID owner) { }

    static final Codec<RelayTableSessions> CODEC = RecordCodecBuilder.create(builder -> builder.group(
            Session.CODEC.listOf().fieldOf("tables").forGetter(data -> List.copyOf(data.tables.values())),
            Setup.CODEC.listOf().optionalFieldOf("setups", List.of()).forGetter(data -> List.copyOf(data.setups.values()))
    ).apply(builder, RelayTableSessions::new));
    static final SavedDataType<RelayTableSessions> TYPE = new SavedDataType<>(
            Minigames.id("color_relay_sessions"), RelayTableSessions::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    private final Map<BlockPos, Session> tables = new HashMap<>();
    private final Map<SetupKey, Setup> setups = new HashMap<>();

    private RelayTableSessions() { }

    private RelayTableSessions(List<Session> sessions, List<Setup> drafts) {
        for (Session session : sessions) tables.put(session.pos, session);
        for (Setup setup : drafts) setups.put(new SetupKey(setup.pos, setup.owner), setup);
    }

    static RelayTableSessions get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TYPE);
    }

    Session at(BlockPos pos) { return tables.get(pos); }
    Setup setup(BlockPos pos, UUID owner) { return setups.get(new SetupKey(pos, owner)); }

    void putSetup(Setup setup) {
        setups.put(new SetupKey(setup.pos, setup.owner), setup);
        setDirty();
    }

    void removeTable(BlockPos pos) {
        remove(pos);
        if (setups.keySet().removeIf(key -> key.pos.equals(pos))) setDirty();
    }

    List<Session> nearby(BlockPos center) {
        return tables.values().stream().filter(session -> session.pos().distSqr(center) <= 32 * 32)
                .sorted(java.util.Comparator.comparingDouble(session -> session.pos().distSqr(center)))
                .limit(24).toList();
    }

    void put(Session session) {
        tables.put(session.pos, session);
        setDirty();
    }

    void remove(BlockPos pos) {
        if (tables.remove(pos) != null) setDirty();
    }
}
