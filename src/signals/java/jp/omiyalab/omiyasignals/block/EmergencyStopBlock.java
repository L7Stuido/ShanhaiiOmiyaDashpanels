package jp.omiyalab.omiyasignals.block;

import jp.omiyalab.omiyasignals.SignalRuntimeAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import com.mojang.serialization.MapCodec;

public class EmergencyStopBlock extends Block implements EntityBlock {
    public static final MapCodec<EmergencyStopBlock> CODEC = simpleCodec(EmergencyStopBlock::new);
    public static final BooleanProperty ACTIVE = BooleanProperty.create("active");
    public EmergencyStopBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(ACTIVE, false));
    }
    @Override public MapCodec<EmergencyStopBlock> codec() { return CODEC; }
    @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EmergencyStopBlockEntity(pos, state);
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(ACTIVE); }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Block.box(1, 0, 1, 15, state.getValue(ACTIVE) ? 8 : 10, 15);
    }
    @Override public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, net.minecraft.world.phys.BlockHitResult hit) {
        if (level.isClientSide || !(level instanceof ServerLevel server)) return InteractionResult.SUCCESS;
        boolean active = SignalRuntimeAccess.provider().toggleEmergency(server, pos);
        level.setBlock(pos, state.setValue(ACTIVE, active), 3);
        player.displayClientMessage(net.minecraft.network.chat.Component.literal(active ? "紧急停止已触发（100m范围）" : "紧急停止已复位"), true);
        return InteractionResult.CONSUME;
    }
    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement, boolean moving) {
        // A removed button must only clear its old record. Calling toggle here
        // could accidentally create a new emergency stop when block state and
        // saved data had already drifted apart. Clear even when ACTIVE is false
        // so stale records cannot survive a replacement or a move.
        if (!state.is(replacement.getBlock()) && level instanceof ServerLevel server)
            SignalRuntimeAccess.provider().clearEmergency(server, pos);
        super.onRemove(state, level, pos, replacement, moving);
    }
}
