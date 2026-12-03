package cn.wanggong.railbrakes.blockentity;

import cn.wanggong.railbrakes.AirControlNetwork;
import cn.wanggong.railbrakes.AirControlNetwork.ControlChannel;
import cn.wanggong.railbrakes.AirBrakeNetwork;
import cn.wanggong.railbrakes.registry.ModBlockEntities;
import cn.wanggong.railbrakes.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/** A dedicated command block that accepts its strongest neighbouring redstone input. */
public final class AirControlBlockEntity extends PneumaticEndpointBlockEntity {
    private int inputSignal;
    private boolean singleValveCutOut;

    public AirControlBlockEntity(final BlockPos pos, final BlockState state) { super(ModBlockEntities.AIR_CONTROL.get(), pos, state); }

    @Override public void onLoad() {
        super.onLoad();
        AirControlNetwork.register(this);
    }

    @Override public void setRemoved() {
        AirControlNetwork.unregister(this);
        super.setRemoved();
    }

    public static void tick(final Level level, final BlockPos pos, final BlockState state, final AirControlBlockEntity controller) {
        if (level.isClientSide) return;
        final int strongest = AirBrakeNetwork.fourSideSignal(level, pos, state);
        final boolean wasCutOut = controller.singleValveCutOut;
        if (controller.channel() == ControlChannel.INDEPENDENT) {
            if (controller.inputSignal == 6 && strongest == 0) controller.singleValveCutOut = true;
            else if (strongest != 0) controller.singleValveCutOut = false;
        }
        if (controller.inputSignal != strongest || wasCutOut != controller.singleValveCutOut) {
            controller.inputSignal = strongest;
            controller.sync();
        }
    }

    public int inputSignal() { return inputSignal; }
    public boolean isSingleValveCutOut() { return singleValveCutOut; }

    public ControlChannel channel() {
        final BlockState state = getBlockState();
        if (state.is(ModBlocks.L_AIR_SV.get())) return ControlChannel.INDEPENDENT;
        if (state.is(ModBlocks.L_AIR_SG.get())) return ControlChannel.ROLE;
        if (state.is(ModBlocks.L_AIR_CP.get())) return ControlChannel.COMPRESSOR;
        if (state.is(ModBlocks.C_AIR_EV.get())) return ControlChannel.EMERGENCY;
        return ControlChannel.CUT_IN;
    }

    @Override
    protected void saveAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("input_signal", inputSignal);
        tag.putBoolean("single_valve_cut_out", singleValveCutOut);
    }

    @Override
    protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        inputSignal = tag.getInt("input_signal");
        singleValveCutOut = tag.getBoolean("single_valve_cut_out");
    }
}
