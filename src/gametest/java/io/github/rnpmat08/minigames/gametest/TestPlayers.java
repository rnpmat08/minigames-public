package io.github.rnpmat08.minigames.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.GameType;

/**
 * Server players for GameTests, connected through an in-memory channel. This reproduces the behavior of
 * {@code GameTestHelper.makeMockServerPlayerInLevel()}, which Minecraft has deprecated for removal, so the
 * tests keep their current semantics. As in vanilla, {@link ServerPlayer#gameMode()} always reports Creative;
 * call {@code player.setGameMode(...)} to change how block breaking behaves.
 */
public final class TestPlayers {
    private TestPlayers() { }

    public static ServerPlayer create(GameTestHelper test) {
        var level = test.getLevel();
        var cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "test-mock-player"), false);
        var player = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation()) {
            @Override
            public GameType gameMode() {
                return GameType.CREATIVE;
            }
        };
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }
}
