package io.github.rnpmat08.minigames.block;

import com.mojang.serialization.MapCodec;
import io.github.rnpmat08.minigames.menu.GameTableMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.BlockHitResult;

/** A single-block table, ready for game interactions in a later step. */
public class GameTableBlock extends Block {
	public static final MapCodec<GameTableBlock> CODEC = simpleCodec(GameTableBlock::new);

	// In-game check: /give @s minigames:game_table, place it beside another block,
	// check the legs from every side, and stand on the tabletop. In Survival,
	// break it and check that one Game Table drops, then place that item again.
	// It is also available in Creative's Functional Blocks tab.
	// Model and shape coordinates use sixteenths of a block: 16 = one full block.
	// The appearance is assets/minigames/models/block/game_table.json. Change these boxes and the
	// model's elements together so selection and collision still match the model.
	private static final VoxelShape SHAPE = Shapes.or(
			Block.box(0, 12, 0, 16, 16, 16),
			Block.box(1, 0, 1, 4, 12, 4),
			Block.box(12, 0, 1, 15, 12, 4),
			Block.box(1, 0, 12, 4, 12, 15),
			Block.box(12, 0, 12, 15, 12, 15));

	public GameTableBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected MapCodec<? extends GameTableBlock> codec() {
		return CODEC;
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
			Player player, BlockHitResult hit) {
		// Only the server opens menus. Minecraft then tells this player's client
		// to display GameTableScreen; this class must never import client GUI code.
		if (player instanceof ServerPlayer serverPlayer) {
			serverPlayer.openMenu(new SimpleMenuProvider(
					(containerId, inventory, menuPlayer) -> new GameTableMenu(
							containerId, inventory, ContainerLevelAccess.create(level, pos)),
					Component.translatable("screen.minigames.game_table.title")));
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean moved) {
		TableBreaks.onRemoved(level, pos);
		super.affectNeighborsAfterRemoval(state, level, pos, moved);
	}

	// Recipe is deliberately deferred. Once we choose ingredients, add
	// data/minigames/recipe/game_table.json with result id minigames:game_table.
}
