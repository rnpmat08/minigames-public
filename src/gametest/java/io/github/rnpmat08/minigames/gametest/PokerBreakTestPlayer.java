package io.github.rnpmat08.minigames.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;

/** Captures the real confirmation command sent in Survival chat. */
public final class PokerBreakTestPlayer extends ServerPlayer {
    private static final String CONFIRM = "/minigames-table confirm ";
    private String confirmation;

    private PokerBreakTestPlayer(ServerLevel level, CommonListenerCookie cookie) {
        super(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
    }

    public static PokerBreakTestPlayer join(ServerLevel level) {
        var profile = new GameProfile(UUID.randomUUID(), "poker-break-test");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new PokerBreakTestPlayer(level, cookie);
        var connection = new net.minecraft.network.Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    @Override
    public void sendSystemMessage(Component message) {
        message.visit((style, text) -> {
            if (style.getClickEvent() instanceof ClickEvent.RunCommand click && click.command().startsWith(CONFIRM)) {
                confirmation = click.command().substring(CONFIRM.length());
            }
            return Optional.empty();
        }, Style.EMPTY);
        super.sendSystemMessage(message);
    }

    public String takeConfirmation() {
        String token = confirmation;
        confirmation = null;
        return token;
    }
}
