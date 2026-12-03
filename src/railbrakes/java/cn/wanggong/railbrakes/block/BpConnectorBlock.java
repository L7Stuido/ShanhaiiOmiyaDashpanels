package cn.wanggong.railbrakes.block;

import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import cn.wanggong.railbrakes.registry.ModItems;
import cn.wanggong.railbrakes.registry.ModSounds;
import cn.wanggong.railbrakes.registry.ModBlockEntities;
import cn.wanggong.railbrakes.menu.BpConnectorMenu;
import net.minecraft.tags.ItemTags;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.network.chat.Component;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

public class BpConnectorBlock extends PneumaticEndpointBlock {
    private static final MapCodec<BpConnectorBlock> CODEC = simpleCodec(BpConnectorBlock::new);
    public static final BooleanProperty OPEN = BooleanProperty.create("open");
    private static final VoxelShape NORTH_SOUTH_SHAPE = box(6, 6, 0, 10, 10, 16);
    private static final VoxelShape EAST_WEST_SHAPE = box(0, 6, 6, 16, 10, 10);

    public BpConnectorBlock(final BlockBehaviour.Properties properties) {
        super(properties);
        this.registerDefaultState(this.defaultBlockState().setValue(OPEN, false));
    }

    @Override
    protected MapCodec<? extends PneumaticEndpointBlock> codec() { return CODEC; }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
        return new BpConnectorBlockEntity(pos, state);
    }

    @Override
    @Nullable
    public <T extends BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(
            final Level level, final BlockState state, final net.minecraft.world.level.block.entity.BlockEntityType<T> type) {
        if (type != ModBlockEntities.BP_CONNECTOR.get()) return null;
        return level.isClientSide
                ? createTickerHelper(type, ModBlockEntities.BP_CONNECTOR.get(), BpConnectorBlockEntity::clientTick)
                : createTickerHelper(type, ModBlockEntities.BP_CONNECTOR.get(), BpConnectorBlockEntity::serverTick);
    }

    @Override
    protected void createBlockStateDefinition(final StateDefinition.Builder<net.minecraft.world.level.block.Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(OPEN);
    }

    @Override
    protected ItemInteractionResult useItemOn(final ItemStack stack, final BlockState state, final Level level,
                                              final BlockPos pos, final Player player, final InteractionHand hand,
                                              final BlockHitResult hit) {
        if (stack.getItem() instanceof cn.wanggong.railbrakes.item.CableCutterItem) {
            if(level.isClientSide)return ItemInteractionResult.SUCCESS;
            if(cn.wanggong.railbrakes.PneumaticLinkManager.cutAt((BpConnectorBlockEntity)level.getBlockEntity(pos),hit.getDirection())) {
                stack.hurtAndBreak(1,player,net.minecraft.world.entity.LivingEntity.getSlotForHand(hand));return ItemInteractionResult.SUCCESS;
            }
            return ItemInteractionResult.FAIL;
        }
        // Brake-pipe linking must work while the cock is shut, so it keeps the base interaction.
        if (ModItems.isHose(stack)) return super.useItemOn(stack, state, level, pos, player, hand, hit);
        if (isValveHit(level, state, pos, hit, player)) {
            if (level.isClientSide) return ItemInteractionResult.SUCCESS;
            level.setBlock(pos, state.cycle(OPEN), 3);
            level.playSound(null, pos, ModSounds.BP_VALVE_TOGGLE.get(), SoundSource.BLOCKS, 0.8F, 1.0F);
            return ItemInteractionResult.SUCCESS;
        }
        if (isWrench(stack)) {
            openPositionMenu(level, pos, player);
            return ItemInteractionResult.SUCCESS;
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    public static boolean isWrench(final ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.is(ItemTags.create(ResourceLocation.fromNamespaceAndPath("c", "tools/wrench")))
                || stack.is(ItemTags.create(ResourceLocation.fromNamespaceAndPath("c", "tools/wrenches")))
                || stack.is(ItemTags.create(ResourceLocation.fromNamespaceAndPath("forge", "tools/wrench")))
                || stack.is(ItemTags.create(ResourceLocation.fromNamespaceAndPath("forge", "tools/wrenches")))) return true;
        final var key = stack.getItemHolder().unwrapKey();
        return key.isPresent() && key.get().location().getPath().toLowerCase(java.util.Locale.ROOT).contains("wrench");
    }

    public void openPositionMenu(final Level level, final BlockPos pos, final Player player) {
        if (level.isClientSide || !(player instanceof ServerPlayer serverPlayer)) return;
        if (!(level.getBlockEntity(pos) instanceof BpConnectorBlockEntity connector)) return;
        serverPlayer.openMenu(new SimpleMenuProvider(
                (id, inventory, ignored) -> new BpConnectorMenu(id, inventory, connector),
                Component.translatable("gui.railbrakes.bp_connector.title")), pos);
    }

    @Override
    protected VoxelShape getShape(final BlockState state, final BlockGetter level,
                                  final BlockPos pos, final CollisionContext context) {
        final Vec3 offset = connectorOffset(level, pos);
        return Shapes.or(shapeFor(state), valveShape(state)).move(offset.x, offset.y, offset.z);
    }

    @Override
    protected VoxelShape getCollisionShape(final BlockState state, final BlockGetter level,
                                           final BlockPos pos, final CollisionContext context) {
        final Vec3 offset = connectorOffset(level, pos);
        return shapeFor(state).move(offset.x, offset.y, offset.z);
    }

    protected static VoxelShape shapeFor(final BlockState state) {
        final Direction facing = getFront(state);
        return facing.getAxis() == Direction.Axis.Z ? NORTH_SOUTH_SHAPE : EAST_WEST_SHAPE;
    }

    protected static Vec3 connectorOffset(final BlockGetter level, final BlockPos pos) {
        final BlockEntity entity = level.getBlockEntity(pos);
        return entity instanceof BpConnectorBlockEntity connector ? connector.positionOffset() : Vec3.ZERO;
    }

    protected boolean isValveHit(final Level level, final BlockState state, final BlockPos pos, final BlockHitResult hit) {
        final Vec3 offset = connectorOffset(level, pos);
        final Vec3 local = hit.getLocation().subtract(Vec3.atLowerCornerOf(pos)).subtract(offset);
        // Use the same rotated handle as the outline, including half-plate height.
        return valveShape(state).bounds().inflate(1e-6).contains(local);
    }

    /** The shared picker supplies an actual translated surface hit, never an anchor proxy. */
    protected boolean isValveHit(final Level level, final BlockState state, final BlockPos pos,
                                 final BlockHitResult hit, final Player player) {
        return isValveHit(level, state, pos, hit);
    }

    /** Called only after the server has revalidated the displayed connector hit. */
    public final net.minecraft.world.InteractionResult interactAt(Level level, BlockPos pos, Player player,
                                                                 InteractionHand hand, BlockHitResult hit) {
        var state=level.getBlockState(pos);
        var result=useItemOn(player.getItemInHand(hand),state,level,pos,player,hand,hit);
        if(result.consumesAction())return net.minecraft.world.InteractionResult.SUCCESS;
        if(result==ItemInteractionResult.FAIL)return net.minecraft.world.InteractionResult.FAIL;
        return useWithoutItem(state,level,pos,player,hit);
    }

    /** Local-space handle, rotated with the block model in exact quarter turns. */
    protected VoxelShape valveShape(final BlockState state) {
        return rotateValve(state, box(6, 9, 0, 12, 12, 3));
    }

    protected static VoxelShape rotateValve(BlockState state, VoxelShape north) {
        var b = north.bounds();
        return switch (getFront(state)) {
            case EAST -> Shapes.box(1-b.maxZ, b.minY, b.minX, 1-b.minZ, b.maxY, b.maxX);
            case SOUTH -> Shapes.box(1-b.maxX, b.minY, 1-b.maxZ, 1-b.minX, b.maxY, 1-b.minZ);
            case WEST -> Shapes.box(b.minZ, b.minY, 1-b.maxX, b.maxZ, b.maxY, 1-b.minX);
            default -> north;
        };
    }
}
