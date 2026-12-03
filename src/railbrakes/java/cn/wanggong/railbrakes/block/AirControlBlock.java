package cn.wanggong.railbrakes.block;

import cn.wanggong.railbrakes.blockentity.AirControlBlockEntity;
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

/** Dedicated input module. Its front/rear faces align with the vehicle air-module row. */
public final class AirControlBlock extends PneumaticEndpointBlock {
    private static final MapCodec<AirControlBlock> CODEC = simpleCodec(AirControlBlock::new);
    public AirControlBlock(final BlockBehaviour.Properties properties) { super(properties); }
    @Override protected MapCodec<? extends PneumaticEndpointBlock> codec() { return CODEC; }
    @Override @Nullable public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) { return new AirControlBlockEntity(pos, state); }
    @Override @Nullable public <T extends BlockEntity> BlockEntityTicker<T> getTicker(final Level level, final BlockState state, final BlockEntityType<T> type) {
        if (level.isClientSide || type != ModBlockEntities.AIR_CONTROL.get()) return null;
        return createTickerHelper(type, ModBlockEntities.AIR_CONTROL.get(), AirControlBlockEntity::tick);
    }
}
