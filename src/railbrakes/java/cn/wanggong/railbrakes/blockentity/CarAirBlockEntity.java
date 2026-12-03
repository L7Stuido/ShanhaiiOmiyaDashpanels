package cn.wanggong.railbrakes.blockentity;

import cn.wanggong.railbrakes.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Car brake node.  It has no main or auxiliary reservoir: its brake cylinder
 * follows brake-pipe pressure directly. External shut-off cocks are BPconnector blocks.
 */
public final class CarAirBlockEntity extends AirBrakeBlockEntity {
    public CarAirBlockEntity(final BlockPos pos, final BlockState state) {
        super(ModBlockEntities.C_AIR_CI.get(), pos, state);
        // A newly placed, uncharged car is fully braked until its BP is charged.
        applyBaseState(0, 0, BC_MAX, 0);
    }

    @Override
    public double getMrPressure() { return 0; }

    @Override
    public double getAuxiliaryPressure() { return 0; }

    @Override
    protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        // Migrate old C_AIR saves which stored locomotive-style MR/AUX state.
        applyBaseState(0, getBpPressure(), getBcPressure(), 0);
    }
}
