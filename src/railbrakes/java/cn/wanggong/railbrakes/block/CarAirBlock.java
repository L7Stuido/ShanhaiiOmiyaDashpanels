package cn.wanggong.railbrakes.block;

import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import cn.wanggong.railbrakes.blockentity.CarAirBlockEntity;
import cn.wanggong.railbrakes.registry.ModBlockEntities;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

public final class CarAirBlock extends AirBrakeBlock {
    private static final MapCodec<CarAirBlock> CODEC = simpleCodec(CarAirBlock::new);
    public CarAirBlock(final BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends AirBrakeBlock> codec() { return CODEC; }

    @Override
    protected BlockEntityType<? extends AirBrakeBlockEntity> getAirType() {
        return ModBlockEntities.C_AIR_CI.get();
    }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
        return new CarAirBlockEntity(pos, state);
    }
}
