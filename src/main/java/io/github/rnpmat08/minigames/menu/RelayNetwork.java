package io.github.rnpmat08.minigames.menu;

import io.github.rnpmat08.minigames.Minigames;
import io.github.rnpmat08.minigames.block.ModBlocks;
import io.github.rnpmat08.minigames.game.relay.ColorRelay;
import io.github.rnpmat08.minigames.game.relay.RelayCard;
import io.github.rnpmat08.minigames.game.poker.PokerIdentity;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public final class RelayNetwork {
    public enum Action { BOTS, START, PLAY, DRAW, PASS, COLOR, CANCEL_COLOR, DECLARE, CATCH, SETUP, BATCH, SEAT, MODE, PROFILES }

    public record Scenes(PokerPresentation.Scenes scene) implements CustomPacketPayload {
        public static final Type<Scenes> TYPE = new Type<>(Minigames.id("relay_scenes"));
        public static final StreamCodec<FriendlyByteBuf, Scenes> CODEC =
                PokerPresentation.Scenes.CODEC.map(Scenes::new, Scenes::scene);

        @Override public Type<Scenes> type() { return TYPE; }
    }

    public record Command(int menu, UUID binding, long revision, Action action, int argument, UUID event,
                          List<Integer> batch, List<PokerIdentity> profiles)
            implements CustomPacketPayload {
        public Command {
            batch = List.copyOf(batch);
            profiles = List.copyOf(profiles);
        }

        public Command(int menu, UUID binding, long revision, Action action, int argument, UUID event, List<Integer> batch) {
            this(menu, binding, revision, action, argument, event, batch, List.of());
        }

        public Command(int menu, UUID binding, long revision, Action action, int argument, UUID event) {
            this(menu, binding, revision, action, argument, event, List.of());
        }

        public static final Type<Command> TYPE = new Type<>(Minigames.id("relay_command_v5"));
        public static final StreamCodec<FriendlyByteBuf, Command> CODEC = StreamCodec.of((buf, command) -> {
            buf.writeVarInt(command.menu);
            buf.writeUUID(command.binding);
            buf.writeVarLong(command.revision);
            buf.writeEnum(command.action);
            buf.writeVarInt(command.argument);
            writeOptionalUuid(buf, command.event);
            buf.writeByte(command.batch.size());
            command.batch.forEach(buf::writeVarInt);
            PokerPresentation.writeBots(buf, command.profiles);
        }, buf -> new Command(buf.readVarInt(), buf.readUUID(), buf.readVarLong(), buf.readEnum(Action.class),
                buf.readVarInt(), buf.readBoolean() ? buf.readUUID() : null,
                readList(buf, ColorRelay.MAX_BATCH, FriendlyByteBuf::readVarInt), PokerPresentation.readBots(buf)));

        @Override public Type<Command> type() { return TYPE; }
    }

    public record State(int menu, UUID binding, long revision, long catchRevision, int bots, boolean occupied, ColorRelay.View game,
                        List<PokerIdentity> profiles, boolean seated, ColorRelay.Mode mode)
            implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(Minigames.id("relay_state_v7"));
        public static final StreamCodec<FriendlyByteBuf, State> CODEC = StreamCodec.of((buf, state) -> {
            buf.writeVarInt(state.menu);
            buf.writeUUID(state.binding);
            buf.writeVarLong(state.revision);
            buf.writeVarLong(state.catchRevision);
            buf.writeByte(state.bots);
            buf.writeBoolean(state.occupied);
            buf.writeBoolean(state.game != null);
            if (state.game != null) writeView(buf, state.game);
            PokerPresentation.writeBots(buf, state.profiles);
            buf.writeBoolean(state.seated);
            buf.writeEnum(state.mode);
        }, buf -> new State(buf.readVarInt(), buf.readUUID(), buf.readVarLong(), buf.readVarLong(), buf.readUnsignedByte(),
                buf.readBoolean(), buf.readBoolean() ? readView(buf) : null, PokerPresentation.readBots(buf),
                buf.readBoolean(), buf.readEnum(ColorRelay.Mode.class)));

        @Override public Type<State> type() { return TYPE; }
    }

    private RelayNetwork() { }

    private static void writeOptionalUuid(FriendlyByteBuf buf, UUID id) {
        buf.writeBoolean(id != null);
        if (id != null) buf.writeUUID(id);
    }

    private static void writeView(FriendlyByteBuf buf, ColorRelay.View view) {
        buf.writeByte(view.hand().size());
        view.hand().forEach(card -> buf.writeByte(card.id()));
        buf.writeByte(view.counts().size());
        view.counts().forEach(buf::writeByte);
        buf.writeByte(view.legal().size());
        view.legal().forEach(buf::writeByte);
        buf.writeByte(view.top().id());
        buf.writeEnum(view.active());
        buf.writeByte(view.actor());
        buf.writeByte(view.direction());
        buf.writeEnum(view.phase());
        buf.writeByte(view.drawnIndex());
        buf.writeVarLong(view.penalty());
        buf.writeByte(view.winner());
        ColorRelay.Prompt prompt = view.prompt();
        writeOptionalUuid(buf, prompt == null ? null : prompt.id());
        if (prompt != null) {
            buf.writeByte(prompt.declarer());
            buf.writeVarInt(prompt.position());
            buf.writeVarInt(prompt.remaining());
            buf.writeVarInt(prompt.duration());
        }
        buf.writeUtf(view.message(), 200);
        buf.writeByte(view.next());
        buf.writeByte(view.nextAfterSkip());
        buf.writeByte(view.nextAfterReverse());
        var round = view.round();
        buf.writeEnum(round.mode());
        buf.writeByte(round.standings().size());
        round.standings().forEach(buf::writeByte);
        var notice = round.notice();
        writeOptionalUuid(buf, notice == null ? null : notice.id());
        if (notice != null) {
            buf.writeByte(notice.catcher());
            buf.writeByte(notice.caught());
            buf.writeByte(notice.drawn());
            buf.writeByte(notice.ticks());
            buf.writeEnum(notice.outcome());
        }
        buf.writeUUID(view.catchContext());
        buf.writeByte(view.stockCount());
        buf.writeByte(view.discardCount());
    }

    private static ColorRelay.View readView(FriendlyByteBuf buf) {
        List<RelayCard> hand = readList(buf, RelayCard.DECK_SIZE, data -> RelayCard.fromId(data.readUnsignedByte()));
        List<Integer> counts = readList(buf, 4, data -> (int) data.readUnsignedByte());
        List<Integer> legal = readList(buf, RelayCard.DECK_SIZE, data -> (int) data.readUnsignedByte());
        RelayCard top = RelayCard.fromId(buf.readUnsignedByte());
        RelayCard.Color active = buf.readEnum(RelayCard.Color.class);
        int actor = buf.readUnsignedByte();
        int direction = buf.readByte();
        ColorRelay.Phase phase = buf.readEnum(ColorRelay.Phase.class);
        int drawn = buf.readByte();
        long penalty = buf.readVarLong();
        int winner = buf.readByte();
        ColorRelay.Prompt prompt = null;
        if (buf.readBoolean()) {
            prompt = new ColorRelay.Prompt(buf.readUUID(), buf.readUnsignedByte(), buf.readVarInt(),
                    buf.readVarInt(), buf.readVarInt());
        }
        return new ColorRelay.View(hand, counts, legal, top, active, actor, direction, phase, drawn, penalty,
                winner, prompt, buf.readUtf(200), buf.readByte(), buf.readByte(), buf.readByte(), readRound(buf),
                buf.readUUID(), buf.readUnsignedByte(), buf.readUnsignedByte());
    }

    private static ColorRelay.Round readRound(FriendlyByteBuf buf) {
        var mode = buf.readEnum(ColorRelay.Mode.class);
        List<Integer> standings = readList(buf, 4, data -> (int) data.readUnsignedByte());
        var notice = buf.readBoolean() ? new ColorRelay.CatchNotice(buf.readUUID(), buf.readUnsignedByte(),
                buf.readUnsignedByte(), buf.readUnsignedByte(), buf.readUnsignedByte(), buf.readEnum(ColorRelay.CallOutcome.class)) : null;
        return new ColorRelay.Round(mode, standings, notice);
    }

    private static <T> List<T> readList(FriendlyByteBuf buf, int limit, Function<FriendlyByteBuf, T> reader) {
        int count = buf.readUnsignedByte();
        if (count > limit) throw new IllegalArgumentException("Invalid Color Relay list length");
        List<T> list = new ArrayList<>(count);
        for (int index = 0; index < count; index++) list.add(reader.apply(buf));
        return list;
    }

    public static void initialize() {
        PayloadTypeRegistry.serverboundPlay().register(Command.TYPE, Command.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(State.TYPE, State.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Scenes.TYPE, Scenes.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Command.TYPE, (command, context) -> {
            if (context.player().containerMenu instanceof RelayMenu menu) menu.accept(context.player(), command);
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (handler.player.getVehicle() instanceof RelayChair chair) chair.release();
        });
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            for (var player : level.players()) {
                if (player.containerMenu instanceof RelayMenu menu) menu.tick(player);
                if (level.getGameTime() % 10 != 0 || !ServerPlayNetworking.canSend(player, Scenes.TYPE)) continue;
                var sessions = level.getDataStorage().get(RelayTableSessions.TYPE);
                var nearby = sessions == null ? List.<PokerPresentation.Scene>of()
                        : sessions.nearby(player.blockPosition()).stream()
                                .filter(session -> level.hasChunk(session.pos().getX() >> 4, session.pos().getZ() >> 4)
                                        && level.getBlockState(session.pos()).is(ModBlocks.RELAY_TABLE))
                                .map(session -> new PokerPresentation.Scene(session.pos(), session.owner(), session.profiles())).toList();
                ServerPlayNetworking.send(player, new Scenes(new PokerPresentation.Scenes(level.dimension().identifier(), nearby)));
            }
        });
    }
}
