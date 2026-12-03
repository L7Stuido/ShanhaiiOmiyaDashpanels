package cn.wanggong.railbrakes.block;

import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import cn.wanggong.railbrakes.block.BpConnectorBlock;
import cn.wanggong.railbrakes.menu.AirBrakeConfigMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.block.state.StateDefinition;
import org.jetbrains.annotations.Nullable;

/** Shared block shell for the locomotive and vehicle pneumatic nodes. */
public abstract class AirBrakeBlock extends PneumaticEndpointBlock {

    protected AirBrakeBlock(final BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    protected abstract MapCodec<? extends AirBrakeBlock> codec();

    @Override
    protected void onRemove(final BlockState state, final Level level, final BlockPos pos,
                            final BlockState newState, final boolean moved) {
        if (!state.is(newState.getBlock())) {
            level.updateNeighborsAt(pos, this);
        }
        super.onRemove(state, level, pos, newState, moved);
    }

    protected abstract BlockEntityType<? extends AirBrakeBlockEntity> getAirType();

    @Override
    @Nullable
    public abstract BlockEntity newBlockEntity(BlockPos pos, BlockState state);

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (!BpConnectorBlock.isWrench(stack)) return super.useItemOn(stack, state, level, pos, player, hand, hit);
        if (level.isClientSide()) return ItemInteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof AirBrakeBlockEntity node) || !node.isLocomotive())
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        openBrakeConfigMenu(level, pos, player);
        return ItemInteractionResult.SUCCESS;
    }

    private void openBrakeConfigMenu(Level level, BlockPos pos, Player player) {
        if (!(player instanceof ServerPlayer serverPlayer)
                || !(level.getBlockEntity(pos) instanceof AirBrakeBlockEntity node) || !node.isLocomotive()) return;
        serverPlayer.openMenu(new SimpleMenuProvider(
                (id, inventory, ignored) -> new AirBrakeConfigMenu(id, inventory, node),
                Component.translatable("gui.railbrakes.air_brake.title")), pos);
    }

    @Override
    @Nullable
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(final Level level, final BlockState state,
                                                                   final BlockEntityType<T> type) {
        if (type != this.getAirType()) return null;
        return (BlockEntityTicker<T>) (level.isClientSide
                ? (BlockEntityTicker<AirBrakeBlockEntity>) AirBrakeBlockEntity::clientTick
                : (BlockEntityTicker<AirBrakeBlockEntity>) AirBrakeBlockEntity::tick);
    }
}
