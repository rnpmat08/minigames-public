package io.github.rnpmat08.minigames;

import io.github.rnpmat08.minigames.block.ModBlocks;
import io.github.rnpmat08.minigames.block.TableBreaks;
import io.github.rnpmat08.minigames.menu.ModMenuTypes;
import io.github.rnpmat08.minigames.menu.PokerPresentation;
import io.github.rnpmat08.minigames.menu.RelayNetwork;
import net.fabricmc.api.ModInitializer;

import net.minecraft.resources.Identifier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Minigames implements ModInitializer {
	public static final String MOD_ID = "minigames";

	// This logger is used to write text to the console and the log file.
	// It is considered best practice to use your mod id as the logger's name.
	// That way, it's clear which mod wrote info, warnings, and errors.
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		ModBlocks.initialize();
		ModMenuTypes.initialize();
		PokerPresentation.initialize();
		RelayNetwork.initialize();
		TableBreaks.initialize();
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
