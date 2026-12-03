package cn.wanggong.railbrakes.blockentity;

import cn.wanggong.railbrakes.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** Notch-type automatic brake host. SV is ignored; SG/CP still apply. */
public final class AutoLocomotiveAirBlockEntity extends AirBrakeBlockEntity {
    public AutoLocomotiveAirBlockEntity(final BlockPos pos, final BlockState state) {
        super(ModBlockEntities.L_AUTO_MV.get(), pos, state);
    }

    @Override
    public boolean isLocomotive() {
        return true;
    }

    @Override
    public boolean isSteppedAutomatic() {
        return true;
    }

    @Override
    public boolean supportsIndependentPressureOutput() {
        return false;
    }
}
