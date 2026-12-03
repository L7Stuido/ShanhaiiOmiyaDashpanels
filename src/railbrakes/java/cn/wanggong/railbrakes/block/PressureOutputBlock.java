package cn.wanggong.railbrakes.block;

import cn.wanggong.railbrakes.blockentity.PressureOutputBlockEntity;
import cn.wanggong.railbrakes.registry.ModBlockEntities;
import cn.wanggong.railbrakes.registry.ModItems;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/** Pressure reader: redstone is emitted from the four non-pneumatic faces. */
public final class PressureOutputBlock extends PneumaticEndpointBlock {
    private static final MapCodec<PressureOutputBlock> CODEC = simpleCodec(PressureOutputBlock::new);
    public PressureOutputBlock(final BlockBehaviour.Properties properties) { super(properties); }
    @Override protected MapCodec<? extends PneumaticEndpointBlock> codec() { return CODEC; }
    @Override public boolean isSignalSource(final BlockState state) { return true; }
    @Override public int getSignal(final BlockState state, final BlockGetter level, final BlockPos pos, final Direction side) {
        if (isPneumaticPort(state, side)) return 0;
        return level.getBlockEntity(pos) instanceof PressureOutputBlockEntity output
                && output.isRedstoneOutputEnabled(side) ? output.signalFor(state) : 0;
    }
    @Override public int getDirectSignal(final BlockState state, final BlockGetter level, final BlockPos pos, final Direction side) { return getSignal(state, level, pos, side); }
    @Override protected ItemInteractionResult useItemOn(final ItemStack stack, final BlockState state, final Level level,
                                                        final BlockPos pos, final Player player,
                                                        final InteractionHand hand, final BlockHitResult hit) {
        final Direction face = hit.getDirection();
        // Keep the front/back faces available to the cutter's normal hose-cutting behavior.
        if (!stack.is(ModItems.CABLE_CUTTER.get()) || isPneumaticPort(state, face)) {
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }
        if (level.isClientSide) return ItemInteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof PressureOutputBlockEntity output)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }

        output.toggleRedstoneOutput(face);
        return ItemInteractionResult.SUCCESS;
    }
    @Override @Nullable public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) { return new PressureOutputBlockEntity(pos, state); }
    @Override @Nullable public <T extends BlockEntity> BlockEntityTicker<T> getTicker(final Level level, final BlockState state, final BlockEntityType<T> type) {
        if (level.isClientSide || type != ModBlockEntities.PRESSURE_OUTPUT.get()) return null;
        return createTickerHelper(type, ModBlockEntities.PRESSURE_OUTPUT.get(), PressureOutputBlockEntity::tick);
    }
}
