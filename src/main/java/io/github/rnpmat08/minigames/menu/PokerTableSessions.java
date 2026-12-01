package io.github.rnpmat08.minigames.menu;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.rnpmat08.minigames.Minigames;
import io.github.rnpmat08.minigames.game.poker.Card;
import io.github.rnpmat08.minigames.game.poker.Holdem;
import io.github.rnpmat08.minigames.game.poker.PokerIdentity;
import io.github.rnpmat08.minigames.game.poker.PokerSession;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** Per-dimension, server-only state for games anchored to poker tables. */
final class PokerTableSessions extends SavedData {
    private static final List<Card> CARDS = Card.deck();
    private static final Codec<Card> CARD = Codec.intRange(0, CARDS.size() - 1).xmap(CARDS::get, CARDS::indexOf);
    private static final Codec<Holdem.Status> STATUS = Codec.intRange(0, Holdem.Status.values().length - 1)
            .xmap(index -> Holdem.Status.values()[index], Holdem.Status::ordinal);
    private static final Codec<Holdem.Phase> PHASE = Codec.intRange(0, Holdem.Phase.values().length - 1)
            .xmap(index -> Holdem.Phase.values()[index], Holdem.Phase::ordinal);
    private static final Codec<Holdem.SeatSnapshot> SEAT = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.fieldOf("stack").forGetter(Holdem.SeatSnapshot::stack),
            Codec.INT.fieldOf("street").forGetter(Holdem.SeatSnapshot::street),
            Codec.INT.fieldOf("committed").forGetter(Holdem.SeatSnapshot::committed),
            Codec.INT.fieldOf("acted_at").forGetter(Holdem.SeatSnapshot::actedAt),
            Codec.INT.fieldOf("payout").forGetter(Holdem.SeatSnapshot::payout),
            Codec.INT.fieldOf("returned").forGetter(Holdem.SeatSnapshot::returned),
            STATUS.fieldOf("status").forGetter(Holdem.SeatSnapshot::status),
            CARD.listOf(0, 2).fieldOf("hole").forGetter(Holdem.SeatSnapshot::hole)
    ).apply(instance, Holdem.SeatSnapshot::new));
    private static final Codec<Holdem.Snapshot> SNAPSHOT = RecordCodecBuilder.create(instance -> instance.group(
            SEAT.listOf(2, 4).fieldOf("seats").forGetter(Holdem.Snapshot::seats),
            CARD.listOf(52, 52).fieldOf("deck").forGetter(Holdem.Snapshot::deck),
            Codec.INT.fieldOf("cursor").forGetter(Holdem.Snapshot::cursor),
            CARD.listOf(0, 5).fieldOf("board").forGetter(Holdem.Snapshot::board),
            Codec.INT.fieldOf("dealer").forGetter(Holdem.Snapshot::dealer),
            Codec.INT.fieldOf("small_blind").forGetter(Holdem.Snapshot::smallBlind),
            Codec.INT.fieldOf("big_blind").forGetter(Holdem.Snapshot::bigBlind),
            Codec.INT.fieldOf("actor").forGetter(Holdem.Snapshot::actor),
            Codec.INT.fieldOf("current_bet").forGetter(Holdem.Snapshot::currentBet),
            Codec.INT.fieldOf("last_raise").forGetter(Holdem.Snapshot::lastRaise),
            Codec.INT.fieldOf("hand_number").forGetter(Holdem.Snapshot::handNumber),
            PHASE.fieldOf("phase").forGetter(Holdem.Snapshot::phase),
            Codec.BOOL.fieldOf("showdown").forGetter(Holdem.Snapshot::showdown)
    ).apply(instance, Holdem.Snapshot::new));
    private static final Codec<PokerSession> POKER = SNAPSHOT.comapFlatMap(saved -> {
        try {
            return DataResult.success(new PokerSession(Holdem.restore(saved, new Random()), new Random()));
        } catch (IllegalArgumentException exception) {
            return DataResult.error(exception::getMessage);
        }
    }, poker -> poker.game().snapshot());

    static final Codec<PokerIdentity> IDENTITY = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("name").forGetter(PokerIdentity::name),
            Codec.STRING.fieldOf("skin").forGetter(PokerIdentity::skin),
            Codec.BOOL.fieldOf("slim").forGetter(PokerIdentity::slim)
    ).apply(instance, PokerIdentity::new));

    record Session(BlockPos anchor, UUID owner, PokerSession poker, List<PokerIdentity> identities) {
        Session {
            identities = PokerIdentity.seats(poker.game().publicSeats().size() - 1, identities);
        }

        Session(BlockPos anchor, UUID owner, PokerSession poker) {
            this(anchor, owner, poker, List.of());
        }

        private static final Codec<Session> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BlockPos.CODEC.fieldOf("anchor").forGetter(Session::anchor),
                UUIDUtil.CODEC.fieldOf("owner").forGetter(Session::owner),
                POKER.fieldOf("poker").forGetter(Session::poker),
                IDENTITY.listOf(0, 3).optionalFieldOf("identities", List.of()).forGetter(Session::identities)
        ).apply(instance, Session::new));
    }

    static final Codec<PokerTableSessions> CODEC = Session.CODEC.listOf().fieldOf("tables").codec()
            .xmap(PokerTableSessions::new, data -> List.copyOf(data.tables.values()));
    // In 26.1 the loader requires a datafix type. Command storage preserves custom NBT fields.
    static final SavedDataType<PokerTableSessions> TYPE = new SavedDataType<>(
            Minigames.id("poker_sessions"), PokerTableSessions::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    private final Map<BlockPos, Session> tables = new HashMap<>();

    PokerTableSessions() {
    }

    private PokerTableSessions(List<Session> sessions) {
        for (Session session : sessions) tables.put(session.anchor(), session);
    }

    static PokerTableSessions get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TYPE);
    }

    static void onTableRemoved(ServerLevel level, BlockPos anchor) {
        PokerTableSessions data = level.getDataStorage().get(TYPE);
        if (data != null) data.remove(anchor);
    }

    Session get(BlockPos anchor) {
        return tables.get(anchor);
    }

    List<Session> nearby(BlockPos center) {
        return tables.values().stream().filter(session -> session.anchor().distSqr(center) <= 32 * 32)
                .sorted(java.util.Comparator.comparingDouble(session -> session.anchor().distSqr(center)))
                .limit(24).toList();
    }

    void put(Session session) {
        tables.put(session.anchor(), session);
        setDirty();
    }

    void remove(BlockPos anchor) {
        if (tables.remove(anchor) != null) setDirty();
    }
}
