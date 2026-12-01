package io.github.rnpmat08.minigames.menu;

import io.github.rnpmat08.minigames.Minigames;
import io.github.rnpmat08.minigames.block.ModBlocks;
import io.github.rnpmat08.minigames.game.poker.PokerIdentity;
import io.github.rnpmat08.minigames.game.poker.PokerRemarks;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;

/** Cosmetic packets carry bounded labels and content digests, with no file paths, images or cards. */
public final class PokerPresentation {
    private static final int MAX_SCENES = 24;

    private PokerPresentation() { }

    public record Setup(int menu, int revision, List<PokerIdentity> bots) implements CustomPacketPayload {
        public static final Type<Setup> TYPE = payloadType("poker_setup");
        public static final StreamCodec<FriendlyByteBuf, Setup> CODEC = StreamCodec.of(
                (buf, value) -> {
                    buf.writeVarInt(value.menu);
                    buf.writeVarInt(value.revision);
                    writeBots(buf, value.bots);
                }, buf -> new Setup(buf.readVarInt(), buf.readVarInt(), readBots(buf)));
        @Override public Type<Setup> type() { return TYPE; }
    }

    public record MenuState(int menu, int revision, List<PokerIdentity> bots, List<PokerRemarks.Line> remarks)
            implements CustomPacketPayload {
        public static final Type<MenuState> TYPE = payloadType("poker_presentation_v2");
        public static final StreamCodec<FriendlyByteBuf, MenuState> CODEC = StreamCodec.of(
                (buf, value) -> {
                    buf.writeVarInt(value.menu);
                    buf.writeVarInt(value.revision);
                    writeBots(buf, value.bots);
                    buf.writeVarInt(value.remarks.size());
                    for (var line : value.remarks) {
                        buf.writeVarInt(line.sequence());
                        buf.writeVarInt(line.hand());
                        buf.writeByte(line.seat());
                        buf.writeEnum(line.event());
                        buf.writeByte(line.variant());
                    }
                }, buf -> new MenuState(buf.readVarInt(), buf.readVarInt(), readBots(buf),
                        readList(buf, PokerRemarks.CAPACITY, data -> new PokerRemarks.Line(data.readVarInt(),
                                data.readVarInt(), data.readUnsignedByte(), data.readEnum(PokerRemarks.Event.class), data.readUnsignedByte()))));
        @Override public Type<MenuState> type() { return TYPE; }
    }

    public record Scene(BlockPos anchor, UUID owner, List<PokerIdentity> bots) { }

    public record Scenes(Identifier dimension, List<Scene> tables) implements CustomPacketPayload {
        public static final Type<Scenes> TYPE = payloadType("poker_scenes");
        public static final StreamCodec<FriendlyByteBuf, Scenes> CODEC = StreamCodec.of(
                (buf, value) -> {
                    buf.writeIdentifier(value.dimension);
                    buf.writeVarInt(value.tables.size());
                    for (Scene table : value.tables) {
                        buf.writeBlockPos(table.anchor);
                        buf.writeUUID(table.owner);
                        writeBots(buf, table.bots);
                    }
                }, buf -> new Scenes(buf.readIdentifier(), readList(buf, MAX_SCENES, data ->
                        new Scene(data.readBlockPos(), data.readUUID(), readBots(data)))));
        @Override public Type<Scenes> type() { return TYPE; }
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> payloadType(String path) {
        return new CustomPacketPayload.Type<>(Minigames.id(path));
    }

    static void writeBots(FriendlyByteBuf buf, List<PokerIdentity> bots) {
        buf.writeVarInt(bots.size());
        for (var bot : bots) {
            buf.writeUtf(bot.name(), PokerIdentity.NAME_LIMIT);
            buf.writeUtf(bot.skin(), PokerIdentity.SKIN_KEY_LENGTH);
            buf.writeBoolean(bot.slim());
        }
    }

    static List<PokerIdentity> readBots(FriendlyByteBuf buf) {
        return readList(buf, 3, data -> new PokerIdentity(data.readUtf(PokerIdentity.NAME_LIMIT),
                data.readUtf(PokerIdentity.SKIN_KEY_LENGTH), data.readBoolean()));
    }

    private static <T> List<T> readList(FriendlyByteBuf buf, int limit, Function<FriendlyByteBuf, T> read) {
        int count = buf.readVarInt();
        if (count < 0 || count > limit) throw new IllegalArgumentException("Invalid poker presentation list size");
        var result = new ArrayList<T>(count);
        for (int i = 0; i < count; i++) result.add(read.apply(buf));
        return List.copyOf(result);
    }

    public static void initialize() {
        PayloadTypeRegistry.serverboundPlay().register(Setup.TYPE, Setup.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(MenuState.TYPE, MenuState.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Scenes.TYPE, Scenes.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Setup.TYPE, (payload, context) -> {
            if (context.player().containerMenu instanceof PokerMenu menu) menu.stageSetup(context.player(), payload);
        });
        ServerTickEvents.END_LEVEL_TICK.register(PokerPresentation::syncScenes);
    }

    private static void syncScenes(ServerLevel level) {
        if (level.getGameTime() % 10 != 0 || level.players().isEmpty()) return;
        var sessions = level.getDataStorage().get(PokerTableSessions.TYPE);
        for (var player : level.players()) {
            if (!ServerPlayNetworking.canSend(player, Scenes.TYPE)) continue;
            var tables = sessions == null ? List.<Scene>of() : sessions.nearby(player.blockPosition()).stream()
                    .filter(session -> ModBlocks.POKER_TABLE.isLoadedComplete(level, session.anchor()))
                    .map(session -> new Scene(session.anchor(), session.owner(), session.identities())).toList();
            ServerPlayNetworking.send(player, new Scenes(level.dimension().identifier(), tables));
        }
    }
}
