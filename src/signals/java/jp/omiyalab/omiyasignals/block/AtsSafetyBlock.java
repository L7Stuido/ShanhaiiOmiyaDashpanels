package jp.omiyalab.omiyasignals.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

public class AtsSafetyBlock extends Block implements EntityBlock {
    private static final net.minecraft.world.phys.shapes.VoxelShape SHAPE = Block.box(0, 0, 1, 16, 15, 15);
    public static final BooleanProperty POWERED = BooleanProperty.create("powered");
    public AtsSafetyBlock(BlockBehaviour.Properties props) { super(props); registerDefaultState(stateDefinition.any().setValue(POWERED, false)); }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(POWERED); }
    @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos, net.minecraft.world.phys.shapes.CollisionContext context) { return SHAPE; }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new AtsSafetyBlockEntity(pos, state); }
    @Override public <T extends BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(Level level, BlockState state, net.minecraft.world.level.block.entity.BlockEntityType<T> type) {
        if (level.isClientSide || type != OmiyaBlocks.ATS_SAFETY_BE.get()) return null;
        return (lvl, p, st, be) -> AtsSafetyBlockEntity.tick(lvl, p, st, (AtsSafetyBlockEntity) be);
    }
    @Override public void tick(BlockState state, ServerLevel level, BlockPos pos, net.minecraft.util.RandomSource random) {
        if (level.getBlockEntity(pos) instanceof AtsSafetyBlockEntity be) AtsSafetyBlockEntity.tick(level, pos, state, be);
    }
    @Override public int getSignal(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos, net.minecraft.core.Direction dir) { return state.getValue(POWERED) ? 15 : 0; }
    @Override public boolean isSignalSource(BlockState state) { return true; }
    @Override public int getDirectSignal(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos, net.minecraft.core.Direction dir) { return state.getValue(POWERED) ? 15 : 0; }
}
