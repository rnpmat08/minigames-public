package io.github.rnpmat08.minigames.block;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.github.rnpmat08.minigames.Minigames;
import io.github.rnpmat08.minigames.menu.PokerMenu;
import io.github.rnpmat08.minigames.menu.RelayMenu;
import io.netty.buffer.ByteBuf;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.level.block.state.BlockState;

/** Server-thread confirmation for player mining of game tables. */
public final class TableBreaks {
    private static final long CONFIRM_TICKS = 20 * 30;
    private static final String COMMAND = "minigames-table";
    private static final Map<ServerPlayer, Request> pending = new WeakHashMap<>();
    private static final Map<ServerPlayer, BlockPos> approved = new HashMap<>();

    public record Prompt(String token, Component table, boolean clearsSave) implements CustomPacketPayload {
        public static final Type<Prompt> TYPE = new Type<>(Minigames.id("break_table_prompt"));
        static final StreamCodec<RegistryFriendlyByteBuf, Prompt> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), Prompt::token, ComponentSerialization.TRUSTED_STREAM_CODEC, Prompt::table,
                ByteBufCodecs.BOOL, Prompt::clearsSave, Prompt::new);

        @Override public Type<Prompt> type() { return TYPE; }
    }

    public record Decision(String token, boolean breakTable) implements CustomPacketPayload {
        public static final Type<Decision> TYPE = new Type<>(Minigames.id("break_table_decision"));
        static final StreamCodec<ByteBuf, Decision> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), Decision::token, ByteBufCodecs.BOOL, Decision::breakTable, Decision::new);

        @Override public Type<Decision> type() { return TYPE; }
    }

    private record Request(ServerLevel level, BlockPos pos, BlockState state, long tick, String token, boolean creative) {
        boolean fresh(ServerPlayer player) {
            return player.level() == level && player.gameMode.isCreative() == creative
                    && level.getGameTime() - tick <= CONFIRM_TICKS;
        }
    }

    private TableBreaks() { }

    public static void initialize() {
        PayloadTypeRegistry.clientboundPlay().register(Prompt.TYPE, Prompt.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Decision.TYPE, Decision.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Decision.TYPE, (decision, context) -> {
            if (context.player().gameMode.isCreative()) complete(context.player(), decision.token, decision.breakTable);
        });
        PlayerBlockBreakEvents.BEFORE.register((world, actor, pos, state, entity) -> {
            if (!(world instanceof ServerLevel level) || !(actor instanceof ServerPlayer player)) return true;
            boolean creative = player.gameMode.isCreative();
            boolean poker = state.is(ModBlocks.POKER_TABLE);
            boolean relay = state.is(ModBlocks.RELAY_TABLE);
            if (!poker && !relay && !(creative && state.is(ModBlocks.GAME_TABLE))) return true;
            if (!canRemoveSavedTable(player, level, pos, state)) return false;
            if (!poker && !creative) return true;
            if (pos.equals(approved.get(player))) {
                approved.remove(player);
                return true;
            }
            Request previous = pending.get(player);
            if (previous != null && previous.fresh(player) && previous.pos.equals(pos) && previous.state.equals(state)) {
                return false;
            }
            long tick = level.getGameTime();
            String token = UUID.randomUUID().toString();
            pending.put(player, new Request(level, pos.immutable(), state, tick, token, creative));
            showPrompt(player, state, token, creative);
            return false;
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(Commands.literal(COMMAND)
                .then(Commands.literal("confirm").then(Commands.argument("request", StringArgumentType.word())
                        .executes(context -> complete(context.getSource().getPlayerOrException(),
                                StringArgumentType.getString(context, "request"), true))))
                .then(Commands.literal("cancel").then(Commands.argument("request", StringArgumentType.word())
                        .executes(context -> complete(context.getSource().getPlayerOrException(),
                                StringArgumentType.getString(context, "request"), false))))));
    }

    private static boolean canRemoveSavedTable(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state) {
        UUID owner = null;
        if (state.is(ModBlocks.POKER_TABLE)) {
            owner = PokerMenu.savedOwner(level, ModBlocks.POKER_TABLE.anchorOf(state, pos));
        } else if (state.is(ModBlocks.RELAY_TABLE)) {
            owner = RelayMenu.savedOwner(level, pos);
        }
        if (owner == null || owner.equals(player.getUUID())
                || level.getServer().getPlayerList().isOp(new NameAndId(player.getGameProfile()))) return true;
        player.sendSystemMessage(Component.translatable("dialog.minigames.break_table.not_owner"));
        return false;
    }

    private static void showPrompt(ServerPlayer player, BlockState state, String token, boolean creative) {
        var table = state.getBlock().getName();
        boolean clearsSave = !state.is(ModBlocks.GAME_TABLE);
        if (creative && ServerPlayNetworking.canSend(player, Prompt.TYPE)) {
            ServerPlayNetworking.send(player, new Prompt(token, table, clearsSave));
        } else {
            var message = Component.translatable("dialog.minigames.break_table.title", table).append(" ");
            if (clearsSave) message.append(Component.translatable("dialog.minigames.break_table.saved_game")).append(" ");
            player.sendSystemMessage(message.append(link("[Break table]", "confirm", token, ChatFormatting.RED))
                    .append("  ").append(link("[Keep table]", "cancel", token, ChatFormatting.GREEN)));
        }
    }

    private static Component link(String label, String action, String token, ChatFormatting color) {
        return Component.literal(label).withStyle(style -> style.withColor(color).withUnderlined(true)
                .withClickEvent(new ClickEvent.RunCommand("/" + COMMAND + " " + action + " " + token)));
    }

    private static int complete(ServerPlayer player, String token, boolean breakTable) {
        Request request = pending.get(player);
        ServerLevel level = player.level();
        if (request == null || !request.token.equals(token) || !request.fresh(player)) {
            player.sendSystemMessage(Component.literal("That table prompt expired. Try breaking the table again."));
            return 0;
        }
        pending.remove(player);
        if (!breakTable) {
            if (!request.creative) player.sendSystemMessage(Component.literal("Poker Table kept."));
            return 1;
        }
        if (!level.hasChunk(request.pos.getX() >> 4, request.pos.getZ() >> 4)
                || !player.isWithinBlockInteractionRange(request.pos, 0.0)
                || !player.mayInteract(level, request.pos) || player.isSpectator()
                || !level.getBlockState(request.pos).equals(request.state)) {
            player.sendSystemMessage(Component.literal("The table changed or is out of reach. Try breaking it again."));
            return 0;
        }
        if (!canRemoveSavedTable(player, level, request.pos, request.state)) return 0;
        approved.put(player, request.pos);
        try {
            return player.gameMode.destroyBlock(request.pos) ? 1 : 0;
        } finally {
            approved.remove(player);
        }
    }

    static void onRemoved(ServerLevel level, BlockPos pos) {
        if (!pending.isEmpty()) pending.values().removeIf(request -> request.level == level && request.pos.equals(pos));
    }
}
