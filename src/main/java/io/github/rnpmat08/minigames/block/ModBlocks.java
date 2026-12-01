package io.github.rnpmat08.minigames.block;

import io.github.rnpmat08.minigames.Minigames;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import java.util.function.Function;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

public final class ModBlocks {
	/** All tables take as long to mine as planks. */
	public static final float TABLE_HARDNESS = 2.0F;
	/** The ordinary Game Table keeps wood's blast resistance because it has no saved game. */
	public static final float TABLE_BLAST_RESISTANCE = 3.0F;
	/**
	 * Poker and Color Relay tables hold saved games, which any removal clears. Obsidian's resistance withstands
	 * TNT, creepers, beds, respawn anchors, end crystals and Wither explosions (power 7 needs about 30).
	 */
	public static final float SAVED_TABLE_BLAST_RESISTANCE = 1200.0F;

	public static final Block GAME_TABLE = registerTable("game_table", GameTableBlock::new, TABLE_BLAST_RESISTANCE);
	public static final PokerTableBlock POKER_TABLE = registerTable("poker_table", PokerTableBlock::new,
			SAVED_TABLE_BLAST_RESISTANCE);
	public static final RelayTableBlock RELAY_TABLE = registerTable("color_relay_table", RelayTableBlock::new,
			SAVED_TABLE_BLAST_RESISTANCE);
	/** A full wooden block that holds no data, so it keeps wood's hardness and blast resistance. */
	public static final MusicManagerBlock MUSIC_MANAGER = register("music_manager", MusicManagerBlock::new,
			BlockBehaviour.Properties.of().mapColor(MapColor.WOOD)
					.strength(TABLE_HARDNESS, TABLE_BLAST_RESISTANCE).sound(SoundType.WOOD));

	private ModBlocks() {
	}

	private static <T extends Block> T registerTable(String name, Function<BlockBehaviour.Properties, T> factory,
			float blastResistance) {
		return register(name, factory, BlockBehaviour.Properties.of()
				.mapColor(MapColor.WOOD)
				.strength(TABLE_HARDNESS, blastResistance)
				.sound(SoundType.WOOD)
				.noOcclusion());
	}

	private static <T extends Block> T register(String name, Function<BlockBehaviour.Properties, T> factory,
			BlockBehaviour.Properties properties) {
		var id = Minigames.id(name);
		ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, id);
		ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id);

		T block = factory.apply(properties.setId(blockKey));
		Registry.register(BuiltInRegistries.BLOCK, blockKey, block);
		Registry.register(BuiltInRegistries.ITEM, itemKey,
				new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
		return block;
	}

	public static void initialize() {
		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS)
				.register(entries -> {
					entries.accept(GAME_TABLE);
					entries.accept(POKER_TABLE);
					entries.accept(RELAY_TABLE);
					entries.accept(MUSIC_MANAGER);
				});
	}
}
