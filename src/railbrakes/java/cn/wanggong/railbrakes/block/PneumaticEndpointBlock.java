package cn.wanggong.railbrakes.block;

import cn.wanggong.railbrakes.PneumaticLinkManager;
import cn.wanggong.railbrakes.BpHose;
import cn.wanggong.railbrakes.api.PneumaticConnectable;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity;
import cn.wanggong.railbrakes.registry.ModItems;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** A horizontal block whose front and rear faces are pneumatic cable ports. */
public abstract class PneumaticEndpointBlock extends BaseEntityBlock implements PneumaticConnectable {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    protected PneumaticEndpointBlock(final BlockBehaviour.Properties properties) {
        super(properties);
        this.registerDefaultState(this.defaultBlockState().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected abstract MapCodec<? extends PneumaticEndpointBlock> codec();

    @Override
    protected void createBlockStateDefinition(final StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(final net.minecraft.world.item.context.BlockPlaceContext context) {
        return this.defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    public static Direction getFront(final BlockState state) {
        return state.getValue(FACING);
    }

    public static Direction getBack(final BlockState state) {
        return getFront(state).getOpposite();
    }

    public static Direction getLeft(final BlockState state) {
        return getFront(state).getCounterClockWise();
    }

    public static Direction getRight(final BlockState state) {
        return getFront(state).getClockWise();
    }

    public static boolean isPneumaticPort(final BlockState state, final Direction side) {
        return side == getFront(state) || side == getBack(state);
    }

    /** Physical hose point, including the recessed valve end of compact BPconnectors. */
    public static Vec3 cablePortPosition(final PneumaticEndpointBlockEntity endpoint, final Direction face) {
        final BlockState state = endpoint.getBlockState();
        final double distance = face == getFront(state) ? compactFrontDistance(state) : 0.5;
        final double yOffset = state.getBlock() instanceof CopycatBpConnectorBlock copycat
                && copycat.plate() == CopycatBpConnectorBlock.Plate.HALF ? 4.0 / 16.0 : 0;
        return Vec3.atCenterOf(endpoint.getBlockPos()).add(face.getStepX() * distance,
                face.getStepY() * distance + yOffset, face.getStepZ() * distance)
                .add(endpoint instanceof cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity connector
                        ? connector.positionOffset() : Vec3.ZERO);
    }

    /** Logical neighbours stay anchored to the placed block; model offsets only move hose points. */
    public static BlockPos connectedNeighbourPos(final PneumaticEndpointBlockEntity endpoint,
                                                  final Direction face) {
        return endpoint.getBlockPos().relative(face);
    }

    private static double compactFrontDistance(final BlockState state) {
        if (state.getBlock() instanceof CopycatBpConnectorBlock copycat) return switch (copycat.length()) {
            case LONG -> 0.5;
            case MEDIUM -> 2.0 / 16.0;
            case SHORT -> -4.0 / 16.0;
        };
        if (state.getBlock() instanceof MediumBpConnectorBlock) return 2.0 / 16.0;
        if (state.getBlock() instanceof ShortBpConnectorBlock) return -4.0 / 16.0;
        return 0.5;
    }

    @Override
    public boolean railbrakes$acceptsPneumaticConnection(final Direction side) {
        return side == Direction.NORTH || side == Direction.SOUTH;
    }

    @Override
    public RenderShape getRenderShape(final BlockState state) {
        return this instanceof BpConnectorBlock ? RenderShape.INVISIBLE : RenderShape.MODEL;
    }

    @Override
    protected void onRemove(final BlockState state, final Level level, final BlockPos pos,
                            final BlockState newState, final boolean moving) {
        // BlockEntity#setRemoved is also called when a chunk/sub-level unloads.
        // A cable must survive that lifecycle event and be restored from NBT when
        // the physical body is loaded again. Only a real block replacement or
        // destruction invalidates the saved endpoint links.
        if (!state.is(newState.getBlock())
                && level.getBlockEntity(pos) instanceof PneumaticEndpointBlockEntity endpoint) {
            PneumaticLinkManager.unlinkAll(endpoint);
        }
        super.onRemove(state, level, pos, newState, moving);
    }

    @Override
    protected ItemInteractionResult useItemOn(final ItemStack stack, final BlockState state, final Level level,
                                              final BlockPos pos, final Player player, final InteractionHand hand,
                                              final BlockHitResult hit) {
        if (!ModItems.isHose(stack)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (level.isClientSide) return ItemInteractionResult.SUCCESS;
        if (level.getBlockEntity(pos) instanceof PneumaticEndpointBlockEntity endpoint)
            return useHoseItem(endpoint, state, player, hand, hit);
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    private ItemInteractionResult useHoseItem(final PneumaticEndpointBlockEntity endpoint, final BlockState state,
                                              final Player player, final InteractionHand hand,
                                              final BlockHitResult hit) {
        final BlockPos pos = endpoint.getBlockPos();
        final ItemStack stack = player.getItemInHand(hand);
        if (!ModItems.isHose(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        Direction face = hit.getDirection();
        if (endpoint instanceof BpConnectorBlockEntity connector && !isPneumaticPort(state, face)) {
            final Direction front = getFront(state);
            final Direction back = getBack(state);
            final Vec3 clicked = BpHose.world(connector, hit.getLocation(), 1);
            final Vec3 frontPort = BpHose.world(connector, cablePortPosition(connector, front), 1);
            final Vec3 backPort = BpHose.world(connector, cablePortPosition(connector, back), 1);
            face = clicked.distanceToSqr(frontPort) <= clicked.distanceToSqr(backPort) ? front : back;
        }
        if (!isPneumaticPort(state, face)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        // The front of a BPconnector is a physical hose head. A hose item must
        // use the same holder/join path as an empty-hand interaction.
        if (endpoint instanceof BpConnectorBlockEntity connector && face == BpHose.face(connector)) {
            final BpConnectorBlockEntity held = BpHose.held(player);
            final boolean joining = held != null && held != connector;
            if (!BpHose.takeOrJoin(player, connector)) {
                player.displayClientMessage(Component.translatable("message.railbrakes.bp_hose_connect_failed"), true);
                return ItemInteractionResult.FAIL;
            }
            player.displayClientMessage(Component.translatable(joining
                    ? "message.railbrakes.bp_hose_connected" : "message.railbrakes.bp_hose_picked_up"), true);
            return ItemInteractionResult.SUCCESS;
        }
        PneumaticLinkManager.selectOrLink(player, endpoint, face,
                ModItems.isLinearHose(stack), stack.is(ModItems.HIDDEN_BRAKE_PIPE.get()));
        return ItemInteractionResult.SUCCESS;
    }

    /** Calls the normal hose-item interaction with a server-validated remote port hit. */
    public final net.minecraft.world.InteractionResult interactWithHoseItem(
            final Level level, final BlockPos pos, final Player player, final InteractionHand hand,
            final BlockHitResult hit) {
        if (level.isClientSide) return net.minecraft.world.InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof PneumaticEndpointBlockEntity endpoint))
            return net.minecraft.world.InteractionResult.PASS;
        return asInteractionResult(useHoseItem(endpoint, endpoint.getBlockState(), player, hand, hit));
    }

    /** Runs a validated remote hose click against the plot's authoritative endpoint instance. */
    public final net.minecraft.world.InteractionResult interactWithHoseItem(
            final PneumaticEndpointBlockEntity endpoint, final Player player, final InteractionHand hand,
            final BlockHitResult hit) {
        final Level level = endpoint.getLevel();
        if (level == null) return net.minecraft.world.InteractionResult.FAIL;
        return asInteractionResult(useHoseItem(endpoint, endpoint.getBlockState(), player, hand, hit));
    }

    private static net.minecraft.world.InteractionResult asInteractionResult(final ItemInteractionResult result) {
        if (result.consumesAction()) return net.minecraft.world.InteractionResult.SUCCESS;
        return result == ItemInteractionResult.FAIL
                ? net.minecraft.world.InteractionResult.FAIL : net.minecraft.world.InteractionResult.PASS;
    }
}
