package cn.wanggong.railbrakes.blockentity;

import cn.wanggong.railbrakes.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

public final class LocomotiveAirBlockEntity extends AirBrakeBlockEntity {
    private int previousMultiValveSignal;
    private boolean multiValveCutOut;

    public LocomotiveAirBlockEntity(final BlockPos pos, final BlockState state) {
        super(ModBlockEntities.L_AIR_MV.get(), pos, state);
    }

    /** The multi valve can only be cut out by moving from its handle-in detent to zero. */
    public void updateMultiValveInput(final int signal) {
        final boolean previousCutOut = multiValveCutOut;
        if (previousMultiValveSignal == 11 && signal == 0) multiValveCutOut = true;
        else if (signal != 0) multiValveCutOut = false;
        previousMultiValveSignal = signal;
        if (previousCutOut != multiValveCutOut) sync();
    }

    public boolean isMultiValveCutOut() { return multiValveCutOut; }

    @Override
    protected void saveAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("previous_multi_valve_signal", previousMultiValveSignal);
        tag.putBoolean("multi_valve_cut_out", multiValveCutOut);
    }

    @Override
    protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        previousMultiValveSignal = tag.getInt("previous_multi_valve_signal");
        multiValveCutOut = tag.getBoolean("multi_valve_cut_out");
    }
}
