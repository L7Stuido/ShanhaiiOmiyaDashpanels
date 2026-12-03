package cn.wanggong.railbrakes.block;

import cn.wanggong.railbrakes.blockentity.EndOfTrainDetectorBlockEntity;
import cn.wanggong.railbrakes.menu.EotDetectorMenu;
import cn.wanggong.railbrakes.registry.ModBlockEntities;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** Thin car-side EOT host: reads that car's BP and accepts a dump-valve command. */
public final class EndOfTrainDetectorBlock extends BaseEntityBlock {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private static final MapCodec<EndOfTrainDetectorBlock> CODEC = simpleCodec(EndOfTrainDetectorBlock::new);
    private static final VoxelShape NORTH = Block.box(5, 2, 0, 11, 13, 3);
    private static final VoxelShape SOUTH = Block.box(5, 2, 13, 11, 13, 16);
    private static final VoxelShape WEST = Block.box(0, 2, 5, 3, 13, 11);
    private static final VoxelShape EAST = Block.box(13, 2, 5, 16, 13, 11);
    private static final VoxelShape PROXY = Block.box(6, 4, 6, 10, 12, 10);

    public EndOfTrainDetectorBlock(final BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends EndOfTrainDetectorBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(final StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(final BlockPlaceContext context) {
        final Direction clicked = context.getClickedFace();
        final Direction attached = clicked.getAxis().isHorizontal()
                ? clicked.getOpposite()
                : context.getHorizontalDirection();
        return defaultBlockState().setValue(FACING, attached);
    }

    @Override
    public VoxelShape getShape(final BlockState state, final BlockGetter level, final BlockPos pos,
                               final CollisionContext context) {
        final Vec3 offset = detectorOffset(level, pos);
        return Shapes.or(PROXY, outlineFor(state).move(offset.x, offset.y, offset.z));
    }

    @Override
    public VoxelShape getCollisionShape(final BlockState state, final BlockGetter level, final BlockPos pos,
                                        final CollisionContext context) {
        final Vec3 offset = detectorOffset(level, pos);
        return outlineFor(state).move(offset.x, offset.y, offset.z);
    }

    @Override
    public RenderShape getRenderShape(final BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    public boolean hasAnalogOutputSignal(final BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(final BlockState state, final Level level, final BlockPos pos) {
        return level.getBlockEntity(pos) instanceof EndOfTrainDetectorBlockEntity detector
                ? detector.bpRedstone() : 0;
    }

    @Override
    protected ItemInteractionResult useItemOn(final ItemStack stack, final BlockState state, final Level level,
                                              final BlockPos pos, final Player player, final InteractionHand hand,
                                              final BlockHitResult hit) {
        if (!BpConnectorBlock.isWrench(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        openPositionMenu(level, pos, player);
        return ItemInteractionResult.SUCCESS;
    }

    public void openPositionMenu(final Level level, final BlockPos pos, final Player player) {
        if (level.isClientSide || !(player instanceof ServerPlayer serverPlayer)) return;
        if (!(level.getBlockEntity(pos) instanceof EndOfTrainDetectorBlockEntity detector)) return;
        serverPlayer.openMenu(new SimpleMenuProvider(
                (id, inventory, ignored) -> new EotDetectorMenu(id, inventory, detector),
                Component.translatable("gui.railbrakes.eot_detector.title")), pos);
    }

    public static VoxelShape outlineFor(final BlockState state) {
        return switch (state.getValue(FACING)) {
            case SOUTH -> SOUTH;
            case WEST -> WEST;
            case EAST -> EAST;
            default -> NORTH;
        };
    }

    public static Vec3 detectorOffset(final BlockGetter level, final BlockPos pos) {
        return level.getBlockEntity(pos) instanceof EndOfTrainDetectorBlockEntity detector
                ? detector.positionOffset() : Vec3.ZERO;
    }

    @Nullable
    public BlockHitResult clipTranslatedShape(final Level level, final BlockPos pos,
                                              final BlockState state, final Player player) {
        if (player == null) return null;
        final Vec3 start = player.getEyePosition(1.0F);
        final Vec3 end = start.add(player.getViewVector(1.0F).scale(6.0));
        return getShape(state, level, pos, CollisionContext.empty()).clip(start, end, pos);
    }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
        return new EndOfTrainDetectorBlockEntity(pos, state);
    }

    @Override
    @Nullable
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(final Level level, final BlockState state,
                                                                    final BlockEntityType<T> type) {
        if (level.isClientSide || type != ModBlockEntities.EOT_DETECTOR.get()) return null;
        return createTickerHelper(type, ModBlockEntities.EOT_DETECTOR.get(), EndOfTrainDetectorBlockEntity::tick);
    }
}
