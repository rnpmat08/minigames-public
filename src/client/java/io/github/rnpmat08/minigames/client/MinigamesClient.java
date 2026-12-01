package io.github.rnpmat08.minigames.client;

import io.github.rnpmat08.minigames.block.TableBreaks;
import io.github.rnpmat08.minigames.client.music.ClientMusic;
import io.github.rnpmat08.minigames.client.poker.SkinLibrary;
import io.github.rnpmat08.minigames.client.poker.PokerWorldScene;
import io.github.rnpmat08.minigames.client.screen.GameTableScreen;
import io.github.rnpmat08.minigames.client.screen.MusicManagerScreen;
import io.github.rnpmat08.minigames.client.screen.PokerScreen;
import io.github.rnpmat08.minigames.client.screen.RelayScreen;
import io.github.rnpmat08.minigames.menu.ModMenuTypes;
import io.github.rnpmat08.minigames.menu.PokerMenu;
import io.github.rnpmat08.minigames.menu.PokerPresentation;
import io.github.rnpmat08.minigames.menu.RelayMenu;
import io.github.rnpmat08.minigames.menu.RelayNetwork;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.network.chat.Component;

public class MinigamesClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		MenuScreens.register(ModMenuTypes.GAME_TABLE, GameTableScreen::new);
		MenuScreens.register(ModMenuTypes.POKER_TABLE, PokerScreen::new);
		MenuScreens.register(ModMenuTypes.RELAY_TABLE, RelayScreen::new);
		MenuScreens.register(ModMenuTypes.MUSIC_MANAGER, MusicManagerScreen::new);
		ClientPlayNetworking.registerGlobalReceiver(TableBreaks.Prompt.TYPE, (prompt, context) -> {
			var client = context.client();
			var previous = client.screen;
			client.setScreen(new ConfirmScreen(confirmed -> {
				ClientPlayNetworking.send(new TableBreaks.Decision(prompt.token(), confirmed));
				client.setScreen(previous);
			}, Component.translatable("dialog.minigames.break_table.title", prompt.table()),
					prompt.clearsSave() ? Component.translatable("dialog.minigames.break_table.saved_game") : Component.empty(),
					Component.translatable("dialog.minigames.break_table.confirm"),
					Component.translatable("dialog.minigames.break_table.cancel")));
		});
		ClientPlayNetworking.registerGlobalReceiver(RelayNetwork.State.TYPE, (state, context) -> {
			if (context.player().containerMenu instanceof RelayMenu menu) {
				menu.setState(state);
				if (context.client().screen instanceof RelayScreen screen && screen.getMenu() == menu) screen.refreshState();
			}
		});
		ClientPlayNetworking.registerGlobalReceiver(PokerPresentation.MenuState.TYPE, (state, context) -> {
			if (context.player().containerMenu instanceof PokerMenu menu) menu.setPresentation(state);
		});
		ClientPlayNetworking.registerGlobalReceiver(PokerPresentation.Scenes.TYPE,
				(state, context) -> PokerWorldScene.receive(context.client(), state));
		ClientPlayNetworking.registerGlobalReceiver(RelayNetwork.Scenes.TYPE,
				(state, context) -> PokerWorldScene.receiveRelay(context.client(), state.scene()));
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> SkinLibrary.refresh(client));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			PokerWorldScene.clear();
			ClientMusic.disconnect();
		});
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			SkinLibrary.tick(client);
			PokerWorldScene.tick(client);
			ClientMusic.tick(client);
		});
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
			SkinLibrary.release(client);
			ClientMusic.close();
		});
		LevelRenderEvents.END_EXTRACTION.register(PokerWorldScene::extract);
		LevelRenderEvents.COLLECT_SUBMITS.register(PokerWorldScene::submit);
	}
}
