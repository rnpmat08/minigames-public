package io.github.rnpmat08.minigames.client.music;

import io.github.rnpmat08.minigames.client.music.audio.LocalAudioBackend;
import io.github.rnpmat08.minigames.menu.GameTableMenu;
import io.github.rnpmat08.minigames.menu.MusicManagerMenu;
import io.github.rnpmat08.minigames.menu.PokerMenu;
import io.github.rnpmat08.minigames.menu.RelayMenu;
import java.util.Random;
import java.util.concurrent.Executor;
import net.minecraft.client.Minecraft;
import net.minecraft.world.inventory.AbstractContainerMenu;

/** Owns the single instance player and derives contexts from the actual client menu. */
public final class ClientMusic {
    private static MusicPlayer player;

    private ClientMusic() {}

    public static MusicPlayer player(Minecraft client) {
        if (player == null) {
            Executor guardedClient = action -> client.execute(() -> {
                if (player == null) return;
                observe(client);
                action.run();
            });
            player = new MusicPlayer(client.gameDirectory.toPath(), LocalAudioBackend.probe(),
                    LocalAudioBackend.transport(client, guardedClient), guardedClient, new Random());
        }
        observe(client);
        return player;
    }

    public static void tick(Minecraft client) {
        if (player != null || context(menu(client)) != MusicPlayer.Context.NONE) player(client).tick();
    }

    public static void disconnect() {
        if (player != null) player.observe(null, null, null, MusicPlayer.Context.NONE);
    }

    public static void close() {
        if (player == null) return;
        player.close();
        player = null;
    }

    /** True while an imported song or preview is loading or playing. Pausing it releases Minecraft's own music. */
    public static boolean holdsBackgroundMusic() {
        if (player == null) return false;
        var state = player.view().state();
        return state == LocalAudioTransport.State.PREPARING || state == LocalAudioTransport.State.PLAYING;
    }

    private static void observe(Minecraft client) {
        var menu = menu(client);
        player.observe(client.level, client.getConnection(), menu, context(menu));
    }

    private static AbstractContainerMenu menu(Minecraft client) {
        return client.player == null ? null : client.player.containerMenu;
    }

    private static MusicPlayer.Context context(AbstractContainerMenu menu) {
        if (menu instanceof MusicManagerMenu) return MusicPlayer.Context.MANAGER;
        return menu instanceof GameTableMenu || menu instanceof PokerMenu || menu instanceof RelayMenu
                ? MusicPlayer.Context.TABLE : MusicPlayer.Context.NONE;
    }
}
