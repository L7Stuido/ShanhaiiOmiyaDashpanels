package cn.wanggong.railbrakes.block;

import cn.wanggong.railbrakes.blockentity.AtsSBlockEntity;
import cn.wanggong.railbrakes.blockentity.AtsSOutputBlockEntity;
import cn.wanggong.railbrakes.registry.ModBlockEntities;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** Redstone output for the ATS-S timeout state on the same Sable body. */
public final class AtsSOutputBlock extends NotchModuleBlock {
    private static final MapCodec<AtsSOutputBlock> CODEC = simpleCodec(AtsSOutputBlock::new);

    public AtsSOutputBlock(final BlockBehaviour.Properties properties) { super(properties); }

    @Override protected MapCodec<? extends NotchModuleBlock> codec() { return CODEC; }
    @Override public boolean isSignalSource(final BlockState state) { return true; }
    @Override public int getSignal(final BlockState state, final BlockGetter level, final BlockPos pos, final Direction side) {
        return level instanceof Level world ? AtsSBlockEntity.outputSignal(world, pos) : 0;
    }
    @Override public int getDirectSignal(final BlockState state, final BlockGetter level, final BlockPos pos, final Direction side) {
        return getSignal(state, level, pos, side);
    }

    @Override @Nullable public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
        return new AtsSOutputBlockEntity(pos, state);
    }

    @Override @Nullable public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            final Level level, final BlockState state, final BlockEntityType<T> type) {
        return null;
    }
}
