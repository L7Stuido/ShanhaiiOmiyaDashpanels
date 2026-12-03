package cn.wanggong.railbrakes.block;

import cn.wanggong.railbrakes.blockentity.CopycatBpConnectorBlockEntity;
import cn.wanggong.railbrakes.registry.ModItems;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * A BPconnector with a Copycat-style decorative backing plate. The stored material is visual only:
 * this block remains the sole block state and block entity at its position.
 */
public abstract class CopycatBpConnectorBlock extends BpConnectorBlock {
    public enum Length { LONG, MEDIUM, SHORT }
    public enum Plate { FULL, HALF }

    private static final VoxelShape LONG_Z = box(6, 6, 0, 10, 10, 16);
    private static final VoxelShape LONG_X = box(0, 6, 6, 16, 10, 10);

    private static final VoxelShape MEDIUM_NORTH_END = box(6, 6, 0, 10, 10, 10);
    private static final VoxelShape MEDIUM_SOUTH_END = box(6, 6, 6, 10, 10, 16);
    private static final VoxelShape MEDIUM_EAST_END = box(6, 6, 6, 16, 10, 10);
    private static final VoxelShape MEDIUM_WEST_END = box(0, 6, 6, 10, 10, 10);

    private static final VoxelShape SHORT_NORTH_END = box(6, 6, 0, 10, 10, 4);
    private static final VoxelShape SHORT_SOUTH_END = box(6, 6, 12, 10, 10, 16);
    private static final VoxelShape SHORT_EAST_END = box(12, 6, 6, 16, 10, 10);
    private static final VoxelShape SHORT_WEST_END = box(0, 6, 6, 4, 10, 10);

    private final Length length;
    private final Plate plate;

    protected CopycatBpConnectorBlock(final BlockBehaviour.Properties properties, final Length length,
                                      final Plate plate) {
        super(properties);
        this.length = length;
        this.plate = plate;
    }

    public final Length length() {
        return length;
    }

    public final Plate plate() {
        return plate;
    }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
        return new CopycatBpConnectorBlockEntity(pos, state);
    }

    @Override
    protected VoxelShape getShape(final BlockState state, final BlockGetter level,
                                  final BlockPos pos, final CollisionContext context) {
        final Vec3 offset = connectorOffset(level, pos);
        final VoxelShape translated = Shapes.or(Shapes.or(bodyFor(state).move(0, connectorYOffset(), 0), valveShape(state)).move(offset.x, offset.y, offset.z),
                plateFor(state).move(offset.x, offset.y, offset.z));
        return translated;
    }

    @Override
    protected VoxelShape getCollisionShape(final BlockState state, final BlockGetter level,
                                           final BlockPos pos, final CollisionContext context) {
        final Vec3 offset = connectorOffset(level, pos);
        return Shapes.or(bodyFor(state).move(offset.x, offset.y + connectorYOffset(), offset.z),
                plateFor(state).move(offset.x, offset.y, offset.z));
    }

    @Override
    protected VoxelShape valveShape(final BlockState state) {
        int z = switch (length) { case LONG -> 0; case MEDIUM -> 6; case SHORT -> 12; };
        return rotateValve(state, box(6, 9, z, 12, 12, z+3)).move(0, connectorYOffset(), 0);
    }

    @Override
    protected ItemInteractionResult useItemOn(final ItemStack stack, final BlockState state, final Level level,
                                              final BlockPos pos, final Player player, final InteractionHand hand,
                                              final BlockHitResult hit) {
        // Brake-pipe selection must always retain the normal connector behavior.
        if (ModItems.isHose(stack)) return super.useItemOn(stack, state, level, pos, player, hand, hit);
        if (isWrench(stack)) {
            openPositionMenu(level, pos, player);
            return ItemInteractionResult.SUCCESS;
        }
        if (!(level.getBlockEntity(pos) instanceof CopycatBpConnectorBlockEntity copycat)) {
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }

        if (player.isShiftKeyDown() && stack.isEmpty() && copycat.hasCamouflage()) {
            if (!level.isClientSide) {
                final ItemStack returned = copycat.removeCamouflage();
                if (!returned.isEmpty() && !player.getInventory().add(returned)) {
                    Block.popResource(level, pos, returned);
                }
            }
            return ItemInteractionResult.SUCCESS;
        }

        final BlockState candidate = acceptedMaterial(level, pos, stack, getBack(state));
        if (candidate != null) {
            if (copycat.hasCamouflage()) {
                if (copycat.getCamouflageMaterial().is(candidate.getBlock())) {
                    if (!level.isClientSide) {
                        final BlockState cycled = cycleCopiedState(copycat.getCamouflageMaterial());
                        if (cycled != copycat.getCamouflageMaterial()) copycat.setCamouflageMaterial(cycled);
                    }
                    return ItemInteractionResult.SUCCESS;
                }
            } else {
                if (!level.isClientSide) {
                    copycat.setCamouflage(candidate, stack);
                    level.playSound(null, pos, candidate.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 0.8F, 0.9F);
                    if (!player.getAbilities().instabuild) stack.shrink(1);
                }
                return ItemInteractionResult.SUCCESS;
            }
        }

        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    protected InteractionResult useWithoutItem(final BlockState state, final Level level, final BlockPos pos,
                                               final Player player, final BlockHitResult hit) {
        if (level.getBlockEntity(pos) instanceof CopycatBpConnectorBlockEntity copycat
                && player.isShiftKeyDown() && copycat.hasCamouflage()) {
            if (!level.isClientSide) {
                final ItemStack returned = copycat.removeCamouflage();
                if (!returned.isEmpty() && !player.getInventory().add(returned)) Block.popResource(level, pos, returned);
            }
            return InteractionResult.SUCCESS;
        }
        if (isValveHit(level, state, pos, hit, player)) {
            if (!level.isClientSide) {
                level.setBlock(pos, state.cycle(OPEN), 3);
                level.playSound(null, pos, cn.wanggong.railbrakes.registry.ModSounds.BP_VALVE_TOGGLE.get(),
                        SoundSource.BLOCKS, 0.8F, 1.0F);
            }
            return InteractionResult.SUCCESS;
        }
        return super.useWithoutItem(state, level, pos, player, hit);
    }

    @Override
    public BlockState playerWillDestroy(final Level level, final BlockPos pos, final BlockState state,
                                        final Player player) {
        if (player.getAbilities().instabuild
                && level.getBlockEntity(pos) instanceof CopycatBpConnectorBlockEntity copycat) {
            copycat.discardCamouflage();
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    protected void onRemove(final BlockState state, final Level level, final BlockPos pos,
                            final BlockState newState, final boolean moving) {
        if (state.getBlock() != newState.getBlock() && !moving
                && level.getBlockEntity(pos) instanceof CopycatBpConnectorBlockEntity copycat
                && copycat.hasCamouflage()) {
            final ItemStack returned = copycat.removeCamouflage();
            if (!returned.isEmpty()) Block.popResource(level, pos, returned);
        }
        super.onRemove(state, level, pos, newState, moving);
    }

    @Override
    public float getDestroyProgress(final BlockState state, final Player player, final BlockGetter level,
                                    final BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof CopycatBpConnectorBlockEntity copycat
                && copycat.hasCamouflage()) {
            return copycat.getCamouflageMaterial().getDestroyProgress(player, level, pos);
        }
        return super.getDestroyProgress(state, player, level, pos);
    }

    @Override
    public SoundType getSoundType(final BlockState state, final LevelReader level, final BlockPos pos,
                                  @Nullable final Entity entity) {
        if (level.getBlockEntity(pos) instanceof CopycatBpConnectorBlockEntity copycat
                && copycat.hasCamouflage()) {
            return copycat.getCamouflageMaterial().getSoundType();
        }
        return super.getSoundType(state, level, pos, entity);
    }

    /** The same safe material subset used by Copycat blocks: no block entity and a full solid cube. */
    @Nullable
    private static BlockState acceptedMaterial(final Level level, final BlockPos pos, final ItemStack stack,
                                               final Direction backingDirection) {
        if (!(stack.getItem() instanceof BlockItem blockItem)) return null;
        final Block block = blockItem.getBlock();
        if (block instanceof CopycatBpConnectorBlock || block instanceof BpConnectorBlock
                || block instanceof EntityBlock || block == Blocks.AIR) return null;
        BlockState material = block.defaultBlockState();
        if (material.hasBlockEntity()) return null;
        final VoxelShape shape = material.getShape(level, pos);
        final VoxelShape collision = material.getCollisionShape(level, pos);
        if (shape.isEmpty() || collision.isEmpty() || !shape.bounds().equals(Shapes.block().bounds())
                || !collision.bounds().equals(Shapes.block().bounds())) return null;

        if (material.hasProperty(BlockStateProperties.FACING)) {
            material = material.setValue(BlockStateProperties.FACING, backingDirection);
        }
        if (material.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            material = material.setValue(BlockStateProperties.HORIZONTAL_FACING, backingDirection);
        }
        if (material.hasProperty(BlockStateProperties.AXIS)) {
            material = material.setValue(BlockStateProperties.AXIS, backingDirection.getAxis());
        }
        if (material.hasProperty(BlockStateProperties.HORIZONTAL_AXIS)) {
            material = material.setValue(BlockStateProperties.HORIZONTAL_AXIS, backingDirection.getAxis());
        }
        return material;
    }

    private static BlockState cycleCopiedState(final BlockState material) {
        if (material.hasProperty(BlockStateProperties.FACING)) return material.cycle(BlockStateProperties.FACING);
        if (material.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            return material.cycle(BlockStateProperties.HORIZONTAL_FACING);
        }
        if (material.hasProperty(BlockStateProperties.AXIS)) return material.cycle(BlockStateProperties.AXIS);
        if (material.hasProperty(BlockStateProperties.HORIZONTAL_AXIS)) {
            return material.cycle(BlockStateProperties.HORIZONTAL_AXIS);
        }
        if (material.hasProperty(BlockStateProperties.LIT)) return material.cycle(BlockStateProperties.LIT);
        return material;
    }

    private VoxelShape bodyFor(final BlockState state) {
        return switch (length) {
            case LONG -> getFront(state).getAxis() == Direction.Axis.Z ? LONG_Z : LONG_X;
            case MEDIUM -> switch (getFront(state)) {
                case NORTH -> MEDIUM_SOUTH_END;
                case SOUTH -> MEDIUM_NORTH_END;
                case EAST -> MEDIUM_WEST_END;
                case WEST -> MEDIUM_EAST_END;
                default -> MEDIUM_SOUTH_END;
            };
            case SHORT -> switch (getFront(state)) {
                case NORTH -> SHORT_SOUTH_END;
                case SOUTH -> SHORT_NORTH_END;
                case EAST -> SHORT_WEST_END;
                case WEST -> SHORT_EAST_END;
                default -> SHORT_SOUTH_END;
            };
        };
    }

    private VoxelShape plateFor(final BlockState state) {
        return switch (getBack(state)) {
            // Half plates are the upper horizontal half of the backing face. They span
            // the complete width and leave the lower half open, matching the Copycat
            // mounting style instead of the former centered vertical strip.
            case NORTH -> plate == Plate.FULL ? box(0, 0, 0, 16, 16, 2) : box(0, 8, 0, 16, 16, 2);
            case SOUTH -> plate == Plate.FULL ? box(0, 0, 14, 16, 16, 16) : box(0, 8, 14, 16, 16, 16);
            case EAST -> plate == Plate.FULL ? box(14, 0, 0, 16, 16, 16) : box(14, 8, 0, 16, 16, 16);
            case WEST -> plate == Plate.FULL ? box(0, 0, 0, 2, 16, 16) : box(0, 8, 0, 2, 16, 16);
            default -> box(0, 0, 14, 16, 16, 16);
        };
    }

    private double connectorYOffset() {
        return plate == Plate.HALF ? 4.0 / 16.0 : 0.0;
    }

    public static final class LongFull extends CopycatBpConnectorBlock {
        private static final MapCodec<LongFull> CODEC = simpleCodec(LongFull::new);
        public LongFull(final BlockBehaviour.Properties properties) { super(properties, Length.LONG, Plate.FULL); }
        @Override protected MapCodec<? extends PneumaticEndpointBlock> codec() { return CODEC; }
    }

    public static final class MediumFull extends CopycatBpConnectorBlock {
        private static final MapCodec<MediumFull> CODEC = simpleCodec(MediumFull::new);
        public MediumFull(final BlockBehaviour.Properties properties) { super(properties, Length.MEDIUM, Plate.FULL); }
        @Override protected MapCodec<? extends PneumaticEndpointBlock> codec() { return CODEC; }
    }

    public static final class ShortFull extends CopycatBpConnectorBlock {
        private static final MapCodec<ShortFull> CODEC = simpleCodec(ShortFull::new);
        public ShortFull(final BlockBehaviour.Properties properties) { super(properties, Length.SHORT, Plate.FULL); }
        @Override protected MapCodec<? extends PneumaticEndpointBlock> codec() { return CODEC; }
    }

    public static final class LongHalf extends CopycatBpConnectorBlock {
        private static final MapCodec<LongHalf> CODEC = simpleCodec(LongHalf::new);
        public LongHalf(final BlockBehaviour.Properties properties) { super(properties, Length.LONG, Plate.HALF); }
        @Override protected MapCodec<? extends PneumaticEndpointBlock> codec() { return CODEC; }
    }

    public static final class MediumHalf extends CopycatBpConnectorBlock {
        private static final MapCodec<MediumHalf> CODEC = simpleCodec(MediumHalf::new);
        public MediumHalf(final BlockBehaviour.Properties properties) { super(properties, Length.MEDIUM, Plate.HALF); }
        @Override protected MapCodec<? extends PneumaticEndpointBlock> codec() { return CODEC; }
    }

    public static final class ShortHalf extends CopycatBpConnectorBlock {
        private static final MapCodec<ShortHalf> CODEC = simpleCodec(ShortHalf::new);
        public ShortHalf(final BlockBehaviour.Properties properties) { super(properties, Length.SHORT, Plate.HALF); }
        @Override protected MapCodec<? extends PneumaticEndpointBlock> codec() { return CODEC; }
    }
}
