package cn.wanggong.railbrakes.block;

import cn.wanggong.railbrakes.blockentity.AutomaticNotchControllerBlockEntity;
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

/** Reads a target traction notch from its four control faces and reaches it one step at a time. */
public final class AutomaticNotchControllerBlock extends NotchModuleBlock {
    private static final MapCodec<AutomaticNotchControllerBlock> CODEC = simpleCodec(AutomaticNotchControllerBlock::new);

    public AutomaticNotchControllerBlock(final BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends NotchModuleBlock> codec() {
        return CODEC;
    }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
        return new AutomaticNotchControllerBlockEntity(pos, state);
    }

    @Override
    @Nullable
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(final Level level, final BlockState state,
                                                                    final BlockEntityType<T> type) {
        if (level.isClientSide || type != ModBlockEntities.AUTOMATIC_NOTCH_CONTROLLER.get()) return null;
        return createTickerHelper(type, ModBlockEntities.AUTOMATIC_NOTCH_CONTROLLER.get(),
                AutomaticNotchControllerBlockEntity::tick);
    }
}
