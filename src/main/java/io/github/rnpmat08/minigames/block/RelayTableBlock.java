package io.github.rnpmat08.minigames.block;

import com.mojang.serialization.MapCodec;
import io.github.rnpmat08.minigames.menu.RelayMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class RelayTableBlock extends Block {
    private static final MapCodec<RelayTableBlock> CODEC = simpleCodec(RelayTableBlock::new);
    private static final VoxelShape SHAPE = Shapes.or(
            box(0, 12, 0, 16, 15, 16), box(4, 2, 4, 12, 12, 12), box(2, 0, 2, 14, 2, 14));

    public RelayTableBlock(Properties properties) {
        super(properties.pushReaction(PushReaction.BLOCK));
    }

    @Override
    protected MapCodec<RelayTableBlock> codec() { return CODEC; }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                                BlockHitResult hit) {
        if (player instanceof ServerPlayer serverPlayer && level instanceof ServerLevel serverLevel && !player.isSpectator()) {
            serverPlayer.openMenu(new SimpleMenuProvider(
                    (id, inventory, owner) -> new RelayMenu(id, inventory, serverLevel, pos),
                    Component.translatable("block.minigames.color_relay_table")));
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean moved) {
        TableBreaks.onRemoved(level, pos);
        RelayMenu.removeTable(level, pos);
        super.affectNeighborsAfterRemoval(state, level, pos, moved);
    }
}
