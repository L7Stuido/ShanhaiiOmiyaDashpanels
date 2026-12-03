package jp.omiyalab.omiyasignals.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

public class OmiyaSignalBlock extends Block implements EntityBlock {
    private static final net.minecraft.world.phys.shapes.VoxelShape NORTH_SOUTH_SHAPE = Block.box(3, 0, 3.75, 13, 16, 12.25);
    private static final net.minecraft.world.phys.shapes.VoxelShape EAST_WEST_SHAPE = Block.box(3.75, 0, 3, 12.25, 16, 13);
    public static final IntegerProperty POWER = IntegerProperty.create("power", 0, 15);
    /** Horizontal direction the signal face points toward. */
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public OmiyaSignalBlock(BlockBehaviour.Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(POWER, 9));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(FACING, POWER); }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        // The signal face points at the player, matching vanilla wall-mounted
        // directional blocks and allowing east/west installations.
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite()).setValue(POWER, 9);
    }
    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotation().rotate(state.getValue(FACING)));
    }
    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }
    @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.ENTITYBLOCK_ANIMATED; }
    @Override public net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos, net.minecraft.world.phys.shapes.CollisionContext context) {
        return state.getValue(FACING).getAxis() == Direction.Axis.X ? EAST_WEST_SHAPE : NORTH_SOUTH_SHAPE;
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new OmiyaSignalBlockEntity(pos, state); }
    @Override public int getSignal(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos, net.minecraft.core.Direction dir) { return state.getValue(POWER); }
    @Override public boolean isSignalSource(BlockState state) { return true; }
    @Override public int getDirectSignal(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos, net.minecraft.core.Direction dir) { return state.getValue(POWER); }
    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.getBlockEntity(pos) instanceof OmiyaSignalBlockEntity be) {
            String binding = OmiyaBlocks.readBinding(stack);
            if (binding != null) be.setBinding(binding);
            level.scheduleTick(pos, this, 1);
        }
    }
    @Override public <T extends BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(Level level, BlockState state, net.minecraft.world.level.block.entity.BlockEntityType<T> type) {
        if (level.isClientSide || type != OmiyaBlocks.OMIYA_SIGNAL_BE.get()) return null;
        return (lvl, p, st, be) -> OmiyaSignalBlockEntity.tick(lvl, p, st, (OmiyaSignalBlockEntity) be);
    }
    @Override public void tick(BlockState state, ServerLevel level, BlockPos pos, net.minecraft.util.RandomSource random) {
        if (level.getBlockEntity(pos) instanceof OmiyaSignalBlockEntity be) OmiyaSignalBlockEntity.tick(level, pos, state, be);
    }
}
