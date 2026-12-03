package cn.wanggong.railbrakes.blockentity;

import cn.wanggong.railbrakes.AirBrakeNetwork;
import cn.wanggong.railbrakes.EndOfTrainNetwork;
import cn.wanggong.railbrakes.api.RailDataSink;
import cn.wanggong.railbrakes.api.RailDataSource;
import cn.wanggong.railbrakes.compat.DriveBySableFloatCompat;
import cn.wanggong.railbrakes.data.DataSources;
import cn.wanggong.railbrakes.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Car-side EOT host. Samples the nearest air node on the same Sable body and
 * exposes named source/sink channels for Drive-By-Sable and Dashpanels.
 */
public final class EndOfTrainDetectorBlockEntity extends BlockEntity implements RailDataSource, RailDataSink {
    private static final double VENT_THRESHOLD = 0.5;
    private static final int MAX_OFFSET = 64;
    private double bpPressure;
    private boolean online;
    private boolean commandedVent;
    private boolean ventRequested;
    private AirBrakeBlockEntity resolvedAir;
    private int offsetX;
    private int offsetY;
    private int offsetZ;
    private int yaw;
    private int pitch;

    public EndOfTrainDetectorBlockEntity(final BlockPos pos, final BlockState state) {
        super(ModBlockEntities.EOT_DETECTOR.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        EndOfTrainNetwork.register(this);
    }

    @Override
    public void setRemoved() {
        EndOfTrainNetwork.unregister(this);
        super.setRemoved();
    }

    public static void tick(final Level level, final BlockPos pos, final BlockState state,
                            final EndOfTrainDetectorBlockEntity detector) {
        if (level.isClientSide) return;
        detector.resolvedAir = AirBrakeNetwork.findAirInSamePhysicalBody(level, pos);
        final AirBrakeBlockEntity air = detector.resolvedAir;
        detector.online = air != null && !air.isRemoved();
        detector.bpPressure = detector.online ? air.getBpPressure() : 0;
        detector.ventRequested = detector.commandedVent || detector.localVentSignal(level, pos, state) >= 8;
        detector.publish();
        if (level.getGameTime() % 4 == 0) detector.sync();
        else detector.setChanged();
    }

    public AirBrakeBlockEntity resolvedAir() {
        return resolvedAir;
    }

    public boolean isVentRequested() {
        return ventRequested;
    }

    public int bpRedstone() {
        return Mth.clamp((int) Math.round(bpPressure / AirBrakeBlockEntity.BP_NORMAL * 15.0), 0, 15);
    }

    public void applyVentCommand(final double value) {
        commandedVent = Double.isFinite(value) && value >= VENT_THRESHOLD;
        ventRequested = commandedVent;
        setChanged();
    }

    public boolean applyVentSignal(final int signal) {
        applyVentCommand(signal / 15.0);
        return true;
    }

    public int offsetX() { return offsetX; }
    public int offsetY() { return offsetY; }
    public int offsetZ() { return offsetZ; }
    public int yaw() { return yaw; }
    public int pitch() { return pitch; }

    public Vec3 positionOffset() {
        return new Vec3(offsetX / 64.0, offsetY / 64.0, offsetZ / 64.0);
    }

    public void setPose(final int x, final int y, final int z, final int yawDegrees, final int pitchDegrees) {
        final int clampedX = clampOffset(x);
        final int clampedY = clampOffset(y);
        final int clampedZ = clampOffset(z);
        final int clampedYaw = wrapDegrees(yawDegrees);
        final int clampedPitch = Math.max(-90, Math.min(90, pitchDegrees));
        if (offsetX == clampedX && offsetY == clampedY && offsetZ == clampedZ
                && yaw == clampedYaw && pitch == clampedPitch) return;
        offsetX = clampedX;
        offsetY = clampedY;
        offsetZ = clampedZ;
        yaw = clampedYaw;
        pitch = clampedPitch;
        sync();
        if (level != null) {
            final BlockState state = getBlockState();
            level.sendBlockUpdated(worldPosition, state, state, 3);
        }
    }

    public void adjustPose(final int axis, final int amount) {
        switch (axis) {
            case 0 -> setPose(offsetX + amount, offsetY, offsetZ, yaw, pitch);
            case 1 -> setPose(offsetX, offsetY + amount, offsetZ, yaw, pitch);
            case 2 -> setPose(offsetX, offsetY, offsetZ + amount, yaw, pitch);
            case 3 -> setPose(offsetX, offsetY, offsetZ, yaw + amount * 5, pitch);
            case 4 -> setPose(offsetX, offsetY, offsetZ, yaw, pitch + amount * 5);
            default -> { }
        }
    }

    public void resetPose() {
        setPose(0, 0, 0, 0, 0);
    }

    private static int clampOffset(final int value) {
        return Math.max(-MAX_OFFSET, Math.min(MAX_OFFSET, value));
    }

    private static int wrapDegrees(final int value) {
        int wrapped = value % 360;
        if (wrapped > 180) wrapped -= 360;
        if (wrapped < -180) wrapped += 360;
        return wrapped;
    }

    private int localVentSignal(final Level level, final BlockPos pos, final BlockState state) {
        final Direction attached = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        int strongest = 0;
        for (final Direction side : Direction.values()) {
            if (side == attached) continue;
            strongest = Math.max(strongest, level.getSignal(pos.relative(side), side));
            strongest = Math.max(strongest, level.getDirectSignal(pos.relative(side), side));
        }
        return Math.min(15, strongest);
    }

    private void publish() {
        if (level == null) return;
        for (final String channel : railData$sourceChannels(level, worldPosition)) {
            DriveBySableFloatCompat.publish(level, worldPosition, channel,
                    railData$getValue(level, worldPosition, channel),
                    railData$getUnit(level, worldPosition, channel),
                    railData$getMaximum(level, worldPosition, channel));
        }
    }

    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    @Override
    public List<String> railData$sourceChannels(final Level level, final BlockPos pos) {
        return DataSources.eotSourceChannels();
    }

    @Override
    public double railData$getValue(final Level level, final BlockPos pos, final String channel) {
        return switch (channel) {
            case DataSources.EOT_BP -> bpPressure;
            case DataSources.EOT_OK -> online ? 1.0 : 0.0;
            case DataSources.EOT_VENT -> ventRequested ? 1.0 : 0.0;
            default -> 0.0;
        };
    }

    @Override
    public double railData$getMaximum(final Level level, final BlockPos pos, final String channel) {
        return switch (channel) {
            case DataSources.EOT_BP -> AirBrakeBlockEntity.BP_NORMAL;
            default -> 1.0;
        };
    }

    @Override
    public String railData$getUnit(final Level level, final BlockPos pos, final String channel) {
        return DataSources.EOT_BP.equals(channel) ? "kPa" : "";
    }

    @Override
    public List<String> railData$sinkChannels(final Level level, final BlockPos pos) {
        return DataSources.eotSinkChannels();
    }

    @Override
    public boolean railData$applyValue(final Level level, final BlockPos pos, final String channel,
                                       final double value, final String unit, final double sourceMaximum) {
        if (!DataSources.EOT_VENT.equals(channel)) return false;
        applyVentCommand(value);
        return true;
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(final HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    protected void saveAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("eot_bp", bpPressure);
        tag.putBoolean("eot_online", online);
        tag.putBoolean("eot_vent", commandedVent);
        tag.putInt("position_offset_x", offsetX);
        tag.putInt("position_offset_y", offsetY);
        tag.putInt("position_offset_z", offsetZ);
        tag.putInt("yaw", yaw);
        tag.putInt("pitch", pitch);
    }

    @Override
    protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        bpPressure = tag.getDouble("eot_bp");
        online = tag.getBoolean("eot_online");
        commandedVent = tag.getBoolean("eot_vent");
        ventRequested = commandedVent;
        offsetX = clampOffset(tag.getInt("position_offset_x"));
        offsetY = clampOffset(tag.getInt("position_offset_y"));
        offsetZ = clampOffset(tag.getInt("position_offset_z"));
        yaw = wrapDegrees(tag.getInt("yaw"));
        pitch = Math.max(-90, Math.min(90, tag.getInt("pitch")));
    }
}
