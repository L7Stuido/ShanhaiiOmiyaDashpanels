package cn.wanggong.railbrakes.block;

import cn.wanggong.railbrakes.blockentity.HbBlockEntity;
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

/** Redstone-controlled ABB audio module. */
public final class HbBlock extends NotchModuleBlock {
    private static final MapCodec<HbBlock> CODEC = simpleCodec(HbBlock::new);

    public HbBlock(final BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends NotchModuleBlock> codec() {
        return CODEC;
    }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
        return new HbBlockEntity(pos, state);
    }

    @Override
    @Nullable
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(final Level level, final BlockState state,
                                                                    final BlockEntityType<T> type) {
        if (type != ModBlockEntities.HB.get()) return null;
        return createTickerHelper(type, ModBlockEntities.HB.get(), HbBlockEntity::tick);
    }
}
