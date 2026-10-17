package com.shanhaii.dashpanels.reverser.content;

import com.shanhaii.dashpanels.reverser.index.ReverserBlockEntities;
import com.simibubi.create.content.kinetics.transmission.ClutchBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import org.jetbrains.annotations.Nullable;

/**
 * A Create clutch controlled by the three positions emitted by a train reverser.
 * Zero disconnects the output, ordinary non-zero signals transmit normally, and
 * full-strength redstone reverses the output shaft.
 */
public class ReverserClutchBlock extends ClutchBlock {
    public static final BooleanProperty REVERSED = BooleanProperty.create("reversed");

    public ReverserClutchBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(REVERSED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder.add(REVERSED));
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        return state == null ? null : stateForSignal(context.getLevel(), context.getClickedPos(), state);
    }

    @Override
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block changedBlock,
                                BlockPos changedPos, boolean isMoving) {
        if (level.isClientSide) {
            return;
        }
        BlockState updatedState = stateForSignal(level, pos, state);
        if (updatedState.equals(state)) {
            return;
        }

        // Redirection and disconnection both change the kinetic graph. Remove the old half-shaft
        // before publishing the state, then let the inherited scheduled tick attach the new one.
        detachKinetics(level, pos, true);
        level.setBlock(pos, updatedState, Block.UPDATE_ALL);
    }

    private static BlockState stateForSignal(Level level, BlockPos pos, BlockState state) {
        int signal = level.getBestNeighborSignal(pos);
        boolean disconnected = signal == 0;
        boolean reversed = signal == 15;
        return state.setValue(POWERED, disconnected).setValue(REVERSED, reversed);
    }

    @Override
    public BlockEntityType<? extends ReverserClutchBlockEntity> getBlockEntityType() {
        return ReverserBlockEntities.REVERSER_CLUTCH.get();
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        super.tick(state, level, pos, random);
    }
}
