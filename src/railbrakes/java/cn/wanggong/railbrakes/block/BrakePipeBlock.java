package cn.wanggong.railbrakes.block;

import cn.wanggong.railbrakes.PneumaticNetwork;
import cn.wanggong.railbrakes.api.PneumaticConnectable;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class BrakePipeBlock extends Block implements PneumaticConnectable {
    public static final BooleanProperty NORTH = BooleanProperty.create("north");
    public static final BooleanProperty EAST = BooleanProperty.create("east");
    public static final BooleanProperty SOUTH = BooleanProperty.create("south");
    public static final BooleanProperty WEST = BooleanProperty.create("west");
    public static final BooleanProperty UP = BooleanProperty.create("up");
    public static final BooleanProperty DOWN = BooleanProperty.create("down");
    private static final MapCodec<BrakePipeBlock> CODEC = simpleCodec(BrakePipeBlock::new);
    private static final VoxelShape CORE = Block.box(5, 5, 5, 11, 11, 11);

    public BrakePipeBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(NORTH, false).setValue(EAST, false).setValue(SOUTH, false)
                .setValue(WEST, false).setValue(UP, false).setValue(DOWN, false));
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(NORTH, EAST, SOUTH, WEST, UP, DOWN);
    }

    @Override
    public BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext context) {
        return updateConnections(context.getLevel(), context.getClickedPos(), defaultBlockState());
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        return updateConnections(level, pos, state);
    }

    private BlockState updateConnections(BlockGetter level, BlockPos pos, BlockState state) {
        for (Direction direction : Direction.values()) {
            state = state.setValue(property(direction), PneumaticNetwork.canConnect(level, pos, direction));
        }
        return state;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        VoxelShape shape = CORE;
        for (Direction direction : Direction.values()) {
            if (state.getValue(property(direction))) shape = Shapes.or(shape, arm(direction));
        }
        return shape;
    }

    private static BooleanProperty property(Direction direction) {
        return switch (direction) {
            case NORTH -> NORTH; case EAST -> EAST; case SOUTH -> SOUTH; case WEST -> WEST; case UP -> UP; case DOWN -> DOWN;
        };
    }

    private static VoxelShape arm(Direction direction) {
        return switch (direction) {
            case NORTH -> Block.box(5, 5, 0, 11, 11, 5); case EAST -> Block.box(11, 5, 5, 16, 11, 11);
            case SOUTH -> Block.box(5, 5, 11, 11, 11, 16); case WEST -> Block.box(0, 5, 5, 5, 11, 11);
            case UP -> Block.box(5, 11, 5, 11, 16, 11); case DOWN -> Block.box(5, 0, 5, 11, 5, 11);
        };
    }

    @Override public boolean railbrakes$acceptsPneumaticConnection(Direction side) { return true; }
}
