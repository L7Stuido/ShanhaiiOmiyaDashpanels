package cn.wanggong.railbrakes.blockentity;

import cn.wanggong.railbrakes.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Compact single-unit brake host. It has an MR and an actual BC only: its
 * independent-brake control comes from L_AIR_SV on the same physical body.
 */
public final class SmallLocomotiveAirBlockEntity extends AirBrakeBlockEntity {
    public SmallLocomotiveAirBlockEntity(final BlockPos pos, final BlockState state) {
        super(ModBlockEntities.SMALL_L_AIR.get(), pos, state);
        applyBaseState(0, 0, 0, 0);
    }

    @Override
    public boolean isLocomotive() { return true; }

    @Override
    public boolean isSingleValveOnly() { return true; }

    @Override
    public boolean supportsIndependentPressureOutput() { return false; }

    /** This unit has no BP ports and may never join a pipe or manual hose network. */
    @Override
    public boolean isPneumaticPortOpen(final Direction face) { return false; }

    @Override
    public double getBpPressure() { return 0; }

    @Override
    public double getAuxiliaryPressure() { return 0; }

    @Override
    protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        // Discard any incompatible state if an old or edited save supplied it.
        applyBaseState(getMrPressure(), 0, getBcPressure(), 0);
    }
}
