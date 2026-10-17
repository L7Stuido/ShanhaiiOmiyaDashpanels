package com.shanhaii.dashpanels.reverser.content;

import moth.boxxed.panels.api.panel.AbstractPanelBlock;
import moth.boxxed.panels.index.PanelShapes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

public class TransparentWallPanelBlock extends AbstractPanelBlock {
    private static final Map<Direction, VoxelShape> PANEL_SHAPES = PanelShapes.forHorizontal(new AABB(
            4.5 / 16.0, 6.5 / 16.0, 0.0,
            11.5 / 16.0, 9.5 / 16.0, 2.0 / 16.0
    ));

    public TransparentWallPanelBlock(Properties properties) {
        super(properties);
    }

    @Override
    public boolean isConnecting(LevelReader level, BlockPos pos, BlockState state, Direction face) {
        BlockPos otherPos = pos.relative(face);
        BlockState otherState = level.getBlockState(otherPos);
        Direction facing = state.getValue(FACING);

        if (otherState.getBlock() instanceof AbstractPanelBlock) {
            return otherState.getValue(FACING) == facing && face.getAxis() != facing.getAxis();
        }

        return face == facing.getOpposite();
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return PANEL_SHAPES.get(state.getValue(FACING));
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite())
                .setValue(SHAPE, Shape.SINGLE);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                     LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        return state.setValue(SHAPE, Shape.SINGLE);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos blockPos, BlockState blockState) {
        return new TransparentWallPanelBlockEntity(blockPos, blockState);
    }
}
