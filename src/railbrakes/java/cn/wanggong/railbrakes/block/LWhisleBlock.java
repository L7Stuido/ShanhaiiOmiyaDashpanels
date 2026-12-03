package cn.wanggong.railbrakes.block;

import cn.wanggong.railbrakes.blockentity.WhistleBlockEntity;
import cn.wanggong.railbrakes.registry.ModBlockEntities;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/** Long whistle, powered while redstone and auxiliary air are available. */
public final class LWhisleBlock extends NotchModuleBlock {
    private static final MapCodec<LWhisleBlock> CODEC = simpleCodec(LWhisleBlock::new);
    public LWhisleBlock(final BlockBehaviour.Properties properties) { super(properties); }
    @Override protected MapCodec<? extends NotchModuleBlock> codec() { return CODEC; }
    @Override @Nullable public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
        return new WhistleBlockEntity(pos, state);
    }
    @Override
    protected ItemInteractionResult useItemOn(final ItemStack stack, final BlockState state, final Level level,
                                              final BlockPos pos, final Player player, final InteractionHand hand,
                                              final BlockHitResult hit) {
        return WhistleBlockEntity.useWrench(stack, level, pos, player, hand);
    }
    @Override @Nullable public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            final Level level, final BlockState state, final BlockEntityType<T> type) {
        if (type != ModBlockEntities.WHISTLE.get()) return null;
        return createTickerHelper(type, ModBlockEntities.WHISTLE.get(), WhistleBlockEntity::tick);
    }
}
