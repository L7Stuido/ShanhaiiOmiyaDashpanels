package cn.wanggong.railbrakes.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A visually compact BPconnector; pneumatic ports and cock behavior match the full-length variant. */
public final class ShortBpConnectorBlock extends BpConnectorBlock {
    private static final MapCodec<ShortBpConnectorBlock> CODEC = simpleCodec(ShortBpConnectorBlock::new);
    private static final VoxelShape NORTH_END_SHAPE = box(6, 6, 0, 10, 10, 4);
    private static final VoxelShape SOUTH_END_SHAPE = box(6, 6, 12, 10, 10, 16);
    private static final VoxelShape EAST_END_SHAPE = box(12, 6, 6, 16, 10, 10);
    private static final VoxelShape WEST_END_SHAPE = box(0, 6, 6, 4, 10, 10);
    // The plain tail of the compact connector meets the rear block boundary.

    public ShortBpConnectorBlock(final BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends PneumaticEndpointBlock> codec() {
        return CODEC;
    }

    @Override
    protected VoxelShape getShape(final BlockState state, final BlockGetter level,
                                  final BlockPos pos, final CollisionContext context) {
        final Vec3 offset = connectorOffset(level, pos);
        return Shapes.or(shortShapeFor(state), valveShape(state)).move(offset.x, offset.y, offset.z);
    }

    @Override
    protected VoxelShape getCollisionShape(final BlockState state, final BlockGetter level,
                                           final BlockPos pos, final CollisionContext context) {
        final Vec3 offset = connectorOffset(level, pos);
        return shortShapeFor(state).move(offset.x, offset.y, offset.z);
    }

    private static VoxelShape shortShapeFor(final BlockState state) {
        return switch (getFront(state)) {
            case NORTH -> SOUTH_END_SHAPE;
            case SOUTH -> NORTH_END_SHAPE;
            case EAST -> WEST_END_SHAPE;
            case WEST -> EAST_END_SHAPE;
            default -> SOUTH_END_SHAPE;
        };
    }

    @Override
    protected VoxelShape valveShape(final BlockState state) {
        return rotateValve(state, box(6, 9, 12, 12, 12, 15));
    }
}
