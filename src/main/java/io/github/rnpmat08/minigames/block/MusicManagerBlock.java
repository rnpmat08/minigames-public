package io.github.rnpmat08.minigames.block;

import com.mojang.serialization.MapCodec;
import io.github.rnpmat08.minigames.menu.MusicManagerMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Opens the local music library. The block holds no data: each client's songs and playlists live in its own
 * Minecraft instance, so placing, breaking or blowing up the block never touches a library.
 */
public class MusicManagerBlock extends Block {
	public static final MapCodec<MusicManagerBlock> CODEC = simpleCodec(MusicManagerBlock::new);

	public MusicManagerBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected MapCodec<? extends MusicManagerBlock> codec() {
		return CODEC;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
			BlockHitResult hit) {
		// The server only opens a range-checked menu; the library and every file stay on the client.
		if (player instanceof ServerPlayer serverPlayer) {
			serverPlayer.openMenu(new SimpleMenuProvider(
					(containerId, inventory, menuPlayer) -> new MusicManagerMenu(
							containerId, inventory, ContainerLevelAccess.create(level, pos)),
					Component.translatable("screen.minigames.music_manager.title")));
		}
		return InteractionResult.SUCCESS;
	}
}
