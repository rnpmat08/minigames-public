package io.github.rnpmat08.minigames.block;

import com.mojang.serialization.MapCodec;
import io.github.rnpmat08.minigames.menu.PokerMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class PokerTableBlock extends HorizontalDirectionalBlock {
    public static final BooleanProperty FAR_HALF = BooleanProperty.create("far_half");
    private static final MapCodec<PokerTableBlock> CODEC = simpleCodec(PokerTableBlock::new);
    private static final VoxelShape SHAPE = Shapes.or(
            box(0, 12, 0, 16, 15, 16), box(5, 0, 5, 11, 12, 11));

    public PokerTableBlock(Properties properties) {
        super(properties.pushReaction(PushReaction.BLOCK));
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(FAR_HALF, false));
    }

    @Override
    protected MapCodec<PokerTableBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, FAR_HALF);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction direction = context.getHorizontalDirection();
        BlockPos far = context.getClickedPos().relative(direction);
        Level level = context.getLevel();
        if (!level.isInWorldBounds(far) || !level.getWorldBorder().isWithinBounds(far)
                || !level.getBlockState(far).canBeReplaced(BlockPlaceContext.at(context, far, direction))) return null;
        BlockState state = defaultBlockState().setValue(FACING, direction);
        return level.isUnobstructed(state, far, CollisionContext.empty()) ? state : null;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack item) {
        if (level instanceof ServerLevel) {
            level.setBlock(pos.relative(state.getValue(FACING)), state.setValue(FAR_HALF, true), UPDATE_ALL);
        }
    }

    public boolean isComplete(Level level, BlockPos anchor) {
        BlockState state = level.getBlockState(anchor);
        return state.is(this) && !state.getValue(FAR_HALF)
                && matches(state, level.getBlockState(anchor.relative(partnerDirection(state))));
    }

    public boolean isLoadedComplete(Level level, BlockPos anchor) {
        if (!level.hasChunk(anchor.getX() >> 4, anchor.getZ() >> 4)) return false;
        BlockState state = level.getBlockState(anchor);
        if (!state.is(this) || state.getValue(FAR_HALF)) return false;
        BlockPos partner = anchor.relative(partnerDirection(state));
        return level.hasChunk(partner.getX() >> 4, partner.getZ() >> 4) && matches(state, level.getBlockState(partner));
    }

    BlockPos anchorOf(BlockState state, BlockPos pos) {
        return state.getValue(FAR_HALF) ? pos.relative(partnerDirection(state)) : pos;
    }

    private Direction partnerDirection(BlockState state) {
        Direction direction = state.getValue(FACING);
        return state.getValue(FAR_HALF) ? direction.getOpposite() : direction;
    }

    private boolean matches(BlockState state, BlockState partner) {
        return partner.is(this) && partner.getValue(FACING) == state.getValue(FACING)
                && partner.getValue(FAR_HALF) != state.getValue(FAR_HALF);
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean moved) {
        TableBreaks.onRemoved(level, pos);
        BlockPos anchor = anchorOf(state, pos);
        PokerMenu.removeSession(level, anchor);
        BlockPos partner = pos.relative(partnerDirection(state));
        if (matches(state, level.getBlockState(partner))) {
            level.removeBlock(partner, false);
        }
        super.affectNeighborsAfterRemoval(state, level, pos, moved);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
            Player player, BlockHitResult hit) {
        BlockPos partner = pos.relative(partnerDirection(state));
        if (player instanceof ServerPlayer serverPlayer && level instanceof ServerLevel serverLevel
                && matches(state, level.getBlockState(partner))) {
            BlockPos anchor = anchorOf(state, pos);
            serverPlayer.openMenu(new SimpleMenuProvider(
                    (id, inventory, owner) -> new PokerMenu(id, inventory, serverLevel, anchor),
                    Component.translatable("block.minigames.poker_table")));
        }
        return InteractionResult.SUCCESS;
    }
}
