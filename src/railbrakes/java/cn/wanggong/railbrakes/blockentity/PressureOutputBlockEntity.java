package cn.wanggong.railbrakes.blockentity;

import cn.wanggong.railbrakes.AirBrakeNetwork;
import cn.wanggong.railbrakes.PneumaticLinkManager;
import cn.wanggong.railbrakes.block.PneumaticEndpointBlock;
import cn.wanggong.railbrakes.registry.ModBlockEntities;
import cn.wanggong.railbrakes.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/** Stores a sampled pressure for one MR/BC/IBC/BP/AUX output block. */
public final class PressureOutputBlockEntity extends PneumaticEndpointBlockEntity {
    private static final int ALL_OUTPUT_FACES = (1 << Direction.values().length) - 1;
    private double pressure;
    private int previousSignal;
    private byte sourceType;
    /** Bitset of redstone-enabled faces. All four output faces start enabled. */
    private int enabledOutputFaces = ALL_OUTPUT_FACES;
    public PressureOutputBlockEntity(final BlockPos pos, final BlockState state) { super(ModBlockEntities.PRESSURE_OUTPUT.get(), pos, state); }
    public static void tick(final Level level, final BlockPos pos, final BlockState state, final PressureOutputBlockEntity output) {
        if (level.isClientSide) return;
        // Gauge panels share their vehicle's physical body with L_AIR/C_AIR, even when several
        // OUTPUT blocks are chained for a dashboard. This lookup intentionally does not need a pipe.
        AirBrakeBlockEntity source = AirBrakeNetwork.findAirInSamePhysicalBody(output);
        if (source == null) source = PneumaticLinkManager.findAdjacentAir(output, PneumaticEndpointBlock.getFront(state));
        if (source == null) source = PneumaticLinkManager.findAdjacentAir(output, PneumaticEndpointBlock.getBack(state));
        if (source == null) for (final Direction face : new Direction[]{PneumaticEndpointBlock.getFront(state), PneumaticEndpointBlock.getBack(state)}) {
            final var endpoints = PneumaticLinkManager.findAirEndpoints(output, face);
            if (!endpoints.isEmpty()) { source = endpoints.getFirst(); break; }
        }
        output.pressure = source == null ? 0 : switch (channel(state)) {
            case MR -> source.getMrPressure(); case BP -> source.getBpPressure(); case BC -> source.getBcPressure();
            case IBC -> source.supportsIndependentPressureOutput() ? source.getIndependentPressure() : 0;
            case AUX -> source.getAuxiliaryPressure();
        };
        output.sourceType = source == null ? 0
                : (byte) (source.isSingleValveOnly() ? 3 : source.isLocomotive() ? 1 : 2);
        final int signal = output.signalFor(state);
        if (signal != output.previousSignal || level.getGameTime() % 4 == 0) {
            output.previousSignal = signal;
            output.notifyRedstoneChanged();
            output.sync();
        }
    }
    public int signalFor(final BlockState state) {
        final double maximum = switch (channel(state)) { case MR -> AirBrakeBlockEntity.MR_MAX; case BP, AUX -> AirBrakeBlockEntity.BP_NORMAL; case BC, IBC -> AirBrakeBlockEntity.BC_MAX; };
        return Mth.clamp((int) Math.round(pressure / maximum * 15.0), 0, 15);
    }
    public boolean isRedstoneOutputEnabled(final Direction face) {
        return (enabledOutputFaces & (1 << face.ordinal())) != 0;
    }
    public boolean toggleRedstoneOutput(final Direction face) {
        enabledOutputFaces ^= 1 << face.ordinal();
        notifyRedstoneChanged();
        sync();
        return isRedstoneOutputEnabled(face);
    }
    /** Notify the blocks directly adjacent to this OUTPUT, which is how redstone re-samples its signal. */
    private void notifyRedstoneChanged() {
        if (level == null) return;
        level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
        level.updateNeighbourForOutputSignal(worldPosition, getBlockState().getBlock());
    }
    public double getPressure() { return pressure; }
    public int getSourceType() { return sourceType; }
    public String getChannelName() { return channel(getBlockState()).name(); }
    public static Channel channel(final BlockState state) {
        if (state.is(ModBlocks.MR_OUTPUT.get())) return Channel.MR;
        if (state.is(ModBlocks.BP_OUTPUT.get())) return Channel.BP;
        if (state.is(ModBlocks.IBC_OUTPUT.get())) return Channel.IBC;
        if (state.is(ModBlocks.AUX_OUTPUT.get())) return Channel.AUX;
        return Channel.BC;
    }
    public enum Channel { MR, BP, BC, IBC, AUX }
    @Override protected void saveAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("pressure", pressure);
        tag.putByte("source_type", sourceType);
        tag.putByte("enabled_output_faces", (byte) enabledOutputFaces);
    }
    @Override protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        pressure = tag.getDouble("pressure");
        sourceType = tag.getByte("source_type");
        // Old worlds had no per-face setting, so preserve their all-enabled behavior.
        enabledOutputFaces = tag.contains("enabled_output_faces")
                ? Byte.toUnsignedInt(tag.getByte("enabled_output_faces")) : ALL_OUTPUT_FACES;
    }
}
