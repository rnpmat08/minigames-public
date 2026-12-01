package io.github.rnpmat08.minigames.menu;

import io.github.rnpmat08.minigames.Minigames;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.inventory.MenuType;

public final class ModMenuTypes {
	public static final MenuType<GameTableMenu> GAME_TABLE = Registry.register(
			BuiltInRegistries.MENU, Minigames.id("game_table"),
			new MenuType<>(GameTableMenu::new, FeatureFlagSet.of()));

	public static final MenuType<PokerMenu> POKER_TABLE = Registry.register(
			BuiltInRegistries.MENU, Minigames.id("poker_table"),
			new MenuType<>(PokerMenu::new, FeatureFlagSet.of()));

	public static final MenuType<RelayMenu> RELAY_TABLE = Registry.register(
			BuiltInRegistries.MENU, Minigames.id("color_relay_table"),
			new MenuType<>(RelayMenu::new, FeatureFlagSet.of()));

	public static final MenuType<MusicManagerMenu> MUSIC_MANAGER = Registry.register(
			BuiltInRegistries.MENU, Minigames.id("music_manager"),
			new MenuType<>(MusicManagerMenu::new, FeatureFlagSet.of()));

	private ModMenuTypes() {
	}

	public static void initialize() {
		// Calling this loads the class and registers its menu type during startup.
	}
}
