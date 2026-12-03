package cn.wanggong.railbrakes.block;

import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import cn.wanggong.railbrakes.blockentity.LocomotiveAirBlockEntity;
import cn.wanggong.railbrakes.registry.ModBlockEntities;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

public final class LocomotiveAirBlock extends AirBrakeBlock {
    private static final MapCodec<LocomotiveAirBlock> CODEC = simpleCodec(LocomotiveAirBlock::new);
    public LocomotiveAirBlock(final BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends AirBrakeBlock> codec() { return CODEC; }

    @Override
    protected BlockEntityType<? extends AirBrakeBlockEntity> getAirType() {
        return ModBlockEntities.L_AIR_MV.get();
    }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
        return new LocomotiveAirBlockEntity(pos, state);
    }
}
