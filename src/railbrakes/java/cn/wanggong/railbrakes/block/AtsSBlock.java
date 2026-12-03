package cn.wanggong.railbrakes.block;

import cn.wanggong.railbrakes.blockentity.AtsSBlockEntity;
import cn.wanggong.railbrakes.registry.ModBlockEntities;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** Redstone-pulse ATS-S warning state machine. */
public final class AtsSBlock extends NotchModuleBlock {
    private static final MapCodec<AtsSBlock> CODEC = simpleCodec(AtsSBlock::new);

    public AtsSBlock(final BlockBehaviour.Properties properties) { super(properties); }

    @Override protected MapCodec<? extends NotchModuleBlock> codec() { return CODEC; }

    @Override @Nullable public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
        return new AtsSBlockEntity(pos, state);
    }

    @Override @Nullable public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            final Level level, final BlockState state, final BlockEntityType<T> type) {
        if (type != ModBlockEntities.ATS_S.get()) return null;
        return createTickerHelper(type, ModBlockEntities.ATS_S.get(), AtsSBlockEntity::tick);
    }
}
