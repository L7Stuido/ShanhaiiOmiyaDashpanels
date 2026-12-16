package cn.wanggong.railbrakes.blockentity;

import cn.wanggong.railbrakes.AirBrakeNetwork;
import cn.wanggong.railbrakes.block.AirBrakeBlock;
import cn.wanggong.railbrakes.compat.DriveBySableRedstone;
import cn.wanggong.railbrakes.compat.DriveBySableFloatCompat;
import cn.wanggong.railbrakes.api.RailDataSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.BlockEntityType;

import java.util.function.Consumer;

/** Base node containing real-valued MR, BP, BC and auxiliary-reservoir state. */
public abstract class AirBrakeBlockEntity extends PneumaticEndpointBlockEntity implements RailDataSource {
    public static final double MR_MAX = 900.0;
    public static final double MR_NORMAL = 850.0;
    public static final double MR_COMPRESSOR_START = 780.0;
    public static final double BP_NORMAL = 500.0;
    public static final double BC_MAX = 400.0;
    private static final int CONTROL_RAY_LENGTH = 3;

    /** A single node can have only one primary pneumatic process audible at a time. */
    public enum PneumaticAudioState {
        NONE,
        MV_SERVICE,
        MV_RELEASE,
        SINGLE_RELEASE,
        EMERGENCY
    }

    protected double mrPressure;
    protected double bpPressure;
    protected double bcPressure;
    protected double auxiliaryPressure;
    protected double independentPressure;
    protected boolean muMode;
    protected boolean emergency;
    protected boolean compressorRunning;
    private int compressorSpeedMultiplier = 1;
    private int auxiliaryChargeSpeedMultiplier = 1;
    private int bpChargeSpeedMultiplier = 1;
    private int bcChargeSpeedMultiplier = 1;
    private PneumaticAudioState pneumaticAudioState = PneumaticAudioState.NONE;
    private int previousRedstone;
    // Display-only authoritative inputs. These are sent in update packets, never saved in world/blueprint NBT.
    private CompoundTag clientInputs = new CompoundTag();

    public int clientInput(final String channel) { return clientInputs.getInt(channel); }

    @Override
    public CompoundTag getUpdateTag(final HolderLookup.Provider registries) {
        final CompoundTag tag = super.getUpdateTag(registries);
        final CompoundTag inputs = new CompoundTag();
        inputs.putInt("auto", AirBrakeNetwork.autoCommand(this));
        inputs.putInt("independent", AirBrakeNetwork.independentCommand(this));
        inputs.putInt("role", AirBrakeNetwork.roleSignal(this));
        inputs.putInt("compressor", AirBrakeNetwork.compressorSignal(this));
        inputs.putInt("cut_in", AirBrakeNetwork.cutInSignal(this));
        inputs.putInt("emergency", AirBrakeNetwork.emergencySignal(this));
        tag.put("railbrakes:live_inputs", inputs);
        return tag;
    }
    private static Consumer<AirBrakeBlockEntity> clientTickHook = node -> { };
    private static Consumer<AirBrakeBlockEntity> clientRemovalHook = node -> { };

    protected AirBrakeBlockEntity(final BlockEntityType<?> type, final BlockPos pos, final BlockState state) {
        super(type, pos, state);
        // A newly installed vehicle starts discharged and must receive BP charge.
        this.auxiliaryPressure = 0;
    }

    public static void tick(final Level level, final BlockPos pos,
                            final BlockState state, final AirBrakeBlockEntity node) {
        if (!level.isClientSide) {
            AirBrakeNetwork.register(node);
            AirBrakeNetwork.tick(level);
            node.publishContinuousChannels(level);
        }
    }

    private void publishContinuousChannels(final Level level) {
        for (final String channel : railData$sourceChannels(level, worldPosition)) {
            DriveBySableFloatCompat.publish(level, worldPosition, channel,
                    railData$getValue(level, worldPosition, channel),
                    railData$getUnit(level, worldPosition, channel),
                    railData$getMaximum(level, worldPosition, channel));
        }
    }

    @Override
    public java.util.List<String> railData$sourceChannels(final Level level, final BlockPos pos) {
        final java.util.ArrayList<String> channels = new java.util.ArrayList<>();
        channels.add("MR");
        if (!isSingleValveOnly()) channels.add("BP");
        channels.add("BC");
        if (supportsIndependentPressureOutput()) channels.add("IBC");
        if (!isSingleValveOnly()) channels.add("AUX");
        return java.util.List.copyOf(channels);
    }

    @Override
    public double railData$getValue(final Level level, final BlockPos pos, final String channel) {
        final double value = switch (channel) {
            case "MR" -> getMrPressure();
            case "BP" -> getBpPressure();
            case "BC" -> getBcPressure();
            case "IBC" -> getIndependentPressure();
            case "AUX" -> getAuxiliaryPressure();
            default -> Double.NaN;
        };
        return Double.isFinite(value) ? value : 0.0;
    }

    @Override
    public double railData$getMaximum(final Level level, final BlockPos pos, final String channel) {
        return switch (channel) {
            case "MR" -> MR_MAX;
            case "BP", "AUX" -> BP_NORMAL;
            case "BC", "IBC" -> BC_MAX;
            default -> 1.0;
        };
    }

    @Override
    public String railData$getUnit(final Level level, final BlockPos pos, final String channel) {
        return switch (channel) {
            case "MR", "BP", "BC", "IBC", "AUX" -> "kPa";
            default -> "";
        };
    }

    /** Called by the client ticker after the client bootstrap installs its audio hook. */
    public static void clientTick(final Level level, final BlockPos pos,
                                  final BlockState state, final AirBrakeBlockEntity node) {
        if (level.isClientSide) clientTickHook.accept(node);
    }

    public static void installClientAudioHooks(final Consumer<AirBrakeBlockEntity> tickHook,
                                               final Consumer<AirBrakeBlockEntity> removalHook) {
        clientTickHook = tickHook;
        clientRemovalHook = removalHook;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        AirBrakeNetwork.register(this);
    }

    @Override
    public void setRemoved() {
        AirBrakeNetwork.unregister(this);
        if (this.level != null && this.level.isClientSide) clientRemovalHook.accept(this);
        super.setRemoved();
    }

    public int autoSignal() { return signalFromFace(Direction.UP); }

    public int independentSignal() { return signalFromFace(Direction.DOWN); }

    /**
     * Reads the three-block straight control zone extending from one face:
     * up/red, left/green, right/pink, and down/yellow in the control layout.
     */
    public int signalFromFace(final Direction face) {
        if (this.level == null) return 0;
        int strongest = 0;
        for (int distance = 1; distance <= CONTROL_RAY_LENGTH; distance++) {
            final BlockPos source = this.worldPosition.relative(face, distance);
            strongest = Math.max(strongest, readControlSource(source, face, distance == 1));
        }
        return strongest;
    }

    private int readControlSource(final BlockPos source, final Direction face, final boolean centre) {
        if (this.level == null) return 0;
        int signal = Math.max(this.level.getSignal(source, face), this.level.getDirectSignal(source, face));
        if (centre) signal = Math.max(signal, DriveBySableRedstone.signalAt(this.level, this.worldPosition, face));

        // DashPanel-style blocks may emit only from their configured output side.
        final BlockState state = this.level.getBlockState(source);
        for (final Direction outputSide : Direction.values()) {
            signal = Math.max(signal, state.getSignal(this.level, source, outputSide));
        }
        return Math.min(15, signal);
    }


    public int leftSignal() {
        return signalFromFace(AirBrakeBlock.getLeft(this.getBlockState()));
    }

    public int rightSignal() {
        return signalFromFace(AirBrakeBlock.getRight(this.getBlockState()));
    }

    public void applyBaseState(final double mr, final double bp, final double bc, final double auxiliary) {
        this.mrPressure = clamp(mr, 0, MR_MAX);
        this.bpPressure = clamp(bp, 0, BP_NORMAL);
        this.bcPressure = clamp(bc, 0, BC_MAX);
        this.auxiliaryPressure = clamp(auxiliary, 0, BP_NORMAL);
    }

    // Equivalent gauge pressures while FULL steam automatic driving owns the brakes.
    // A one-tick lease covers both possible server tick orders, never a reload.
    private long directUntil = Long.MIN_VALUE;
    private double directBrake;

    public void steamAutomaticBrake(long tick, double demand) {
        directUntil = tick + 1;
        directBrake = Math.clamp(demand, 0, 1);
        refreshSteamBrake(tick);
    }

    public void releaseSteamBrake() {
        directUntil = Long.MIN_VALUE;
    }

    public void refreshSteamBrake(long tick) {
        if (tick > directUntil) return;
        double fraction = emergency ? 1 : directBrake;
        setIndependentPressure(0);
        applyBaseState(mrPressure, BP_NORMAL - 150 * fraction, BC_MAX * fraction, auxiliaryPressure);
    }

    // Runtime lease only. Rebuilt by a manual FULL consist on each controller tick.
    private long manualTrainUntil = Long.MIN_VALUE;
    public void manualTrain(long tick) { manualTrainUntil = tick + 1; }
    public boolean manualTrain() {
        return getLevel() != null && getLevel().getGameTime() <= manualTrainUntil;
    }

    public double getMrPressure() { return mrPressure; }
    public double getBpPressure() { return bpPressure; }
    public double getBcPressure() { return bcPressure; }
    public double getAuxiliaryPressure() { return auxiliaryPressure; }
    public void consumeAuxiliaryPressure(final double amount) {
        if (amount <= 0) return;
        auxiliaryPressure = clamp(auxiliaryPressure - amount, 0, BP_NORMAL);
        setChanged();
    }
    public double getIndependentPressure() { return independentPressure; }
    public boolean isMuMode() { return muMode; }
    public boolean isEmergency() { return emergency; }
    public boolean isCompressorRunning() { return compressorRunning; }
    public int compressorSpeedMultiplier() { return compressorSpeedMultiplier; }
    public int auxiliaryChargeSpeedMultiplier() { return auxiliaryChargeSpeedMultiplier; }
    public int bpChargeSpeedMultiplier() { return bpChargeSpeedMultiplier; }
    public int bcChargeSpeedMultiplier() { return bcChargeSpeedMultiplier; }
    public PneumaticAudioState getPneumaticAudioState() { return pneumaticAudioState; }
    /** Kept for callers compiled against the former independent-brake audio API. */
    public boolean isMvApplyAudioActive() { return pneumaticAudioState == PneumaticAudioState.MV_SERVICE; }
    public boolean isLocomotive() { return this instanceof LocomotiveAirBlockEntity; }

    /** True for an isolated locomotive brake unit driven exclusively by L_AIR_SV. */
    public boolean isSingleValveOnly() { return false; }

    /** True for L_AUTO_MV: B1-B7 target BP, SV ignored. */
    public boolean isSteppedAutomatic() { return false; }

    /** Whether an IBC_OUTPUT may expose this node's independent-brake circuit. */
    public boolean supportsIndependentPressureOutput() { return true; }

    public void setIndependentPressure(final double pressure) { independentPressure = clamp(pressure, 0, BC_MAX); }
    public void setMuMode(final boolean enabled) { muMode = enabled; }
    public void setEmergency(final boolean active) { emergency = active; }
    public void setCompressorRunning(final boolean active) { compressorRunning = active; }
    public void setCompressorSpeedMultiplier(final int multiplier) {
        final int clamped = Mth.clamp(multiplier, 1, 10);
        if (compressorSpeedMultiplier == clamped) return;
        compressorSpeedMultiplier = clamped;
        sync();
    }
    public void setAuxiliaryChargeSpeedMultiplier(final int multiplier) {
        final int clamped = Mth.clamp(multiplier, 1, 10);
        if (auxiliaryChargeSpeedMultiplier == clamped) return;
        auxiliaryChargeSpeedMultiplier = clamped;
        sync();
    }
    public void setBpChargeSpeedMultiplier(final int multiplier) {
        final int clamped = Mth.clamp(multiplier, 1, 10);
        if (bpChargeSpeedMultiplier == clamped) return;
        bpChargeSpeedMultiplier = clamped;
        sync();
    }
    public void setBcChargeSpeedMultiplier(final int multiplier) {
        final int clamped = Mth.clamp(multiplier, 1, 10);
        if (bcChargeSpeedMultiplier == clamped) return;
        bcChargeSpeedMultiplier = clamped;
        sync();
    }

    public void copyChargeSpeedSettingsFrom(final AirBrakeBlockEntity source) {
        boolean changed = false;
        if (compressorSpeedMultiplier != source.compressorSpeedMultiplier) {
            compressorSpeedMultiplier = source.compressorSpeedMultiplier;
            changed = true;
        }
        if (auxiliaryChargeSpeedMultiplier != source.auxiliaryChargeSpeedMultiplier) {
            auxiliaryChargeSpeedMultiplier = source.auxiliaryChargeSpeedMultiplier;
            changed = true;
        }
        if (bpChargeSpeedMultiplier != source.bpChargeSpeedMultiplier) {
            bpChargeSpeedMultiplier = source.bpChargeSpeedMultiplier;
            changed = true;
        }
        if (bcChargeSpeedMultiplier != source.bcChargeSpeedMultiplier) {
            bcChargeSpeedMultiplier = source.bcChargeSpeedMultiplier;
            changed = true;
        }
        if (changed) sync();
    }
    public void setPneumaticAudioState(final PneumaticAudioState state) {
        pneumaticAudioState = state == null ? PneumaticAudioState.NONE : state;
    }

    /** Kept for callers compiled against the former independent-brake audio API. */
    public void setMvApplyAudioActive(final boolean active) {
        if (active) pneumaticAudioState = PneumaticAudioState.MV_SERVICE;
        else if (pneumaticAudioState == PneumaticAudioState.MV_SERVICE) pneumaticAudioState = PneumaticAudioState.NONE;
    }

    public int getMrRedstoneSignal() { return pressureSignal(mrPressure, MR_MAX); }
    public int getBpRedstoneSignal() { return pressureSignal(bpPressure, BP_NORMAL); }
    public int getBcRedstoneSignal() { return pressureSignal(bcPressure, BC_MAX); }
    public int getRedstoneSignal() { return getBcRedstoneSignal(); }

    public void markOutputChangedIfNeeded() {
        final int signal = getRedstoneSignal();
        if (signal != previousRedstone) {
            previousRedstone = signal;
            if (this.level != null) {
                this.level.updateNeighbourForOutputSignal(this.worldPosition, this.getBlockState().getBlock());
            }
        }
    }

    protected void saveAir(final CompoundTag tag) {
        tag.putDouble("mr", mrPressure);
        tag.putDouble("bp", bpPressure);
        tag.putDouble("bc", bcPressure);
        tag.putDouble("auxiliary", auxiliaryPressure);
        tag.putDouble("independent", independentPressure);
        tag.putBoolean("mu_mode", muMode);
        tag.putBoolean("emergency", emergency);
        tag.putBoolean("compressor_running", compressorRunning);
        tag.putInt("compressor_speed_multiplier", compressorSpeedMultiplier);
        tag.putInt("auxiliary_charge_speed_multiplier", auxiliaryChargeSpeedMultiplier);
        tag.putInt("bp_charge_speed_multiplier", bpChargeSpeedMultiplier);
        tag.putInt("bc_charge_speed_multiplier", bcChargeSpeedMultiplier);
        tag.putString("pneumatic_audio_state", pneumaticAudioState.name());
        // Retain the old tag for test worlds created before the audio-state migration.
        tag.putBoolean("mv_apply_audio_active", isMvApplyAudioActive());
    }

    protected void loadAir(final CompoundTag tag) {
        mrPressure = tag.getDouble("mr");
        bpPressure = tag.getDouble("bp");
        bcPressure = tag.getDouble("bc");
        auxiliaryPressure = tag.contains("auxiliary") ? tag.getDouble("auxiliary") : 0;
        independentPressure = tag.getDouble("independent");
        muMode = tag.getBoolean("mu_mode");
        emergency = tag.getBoolean("emergency");
        compressorRunning = tag.getBoolean("compressor_running");
        compressorSpeedMultiplier = Mth.clamp(tag.getInt("compressor_speed_multiplier"), 1, 10);
        auxiliaryChargeSpeedMultiplier = Mth.clamp(tag.getInt("auxiliary_charge_speed_multiplier"), 1, 10);
        bpChargeSpeedMultiplier = Mth.clamp(tag.getInt("bp_charge_speed_multiplier"), 1, 10);
        bcChargeSpeedMultiplier = Mth.clamp(tag.getInt("bc_charge_speed_multiplier"), 1, 10);
        if (tag.contains("pneumatic_audio_state")) {
            try {
                pneumaticAudioState = PneumaticAudioState.valueOf(tag.getString("pneumatic_audio_state"));
            } catch (final IllegalArgumentException ignored) {
                pneumaticAudioState = PneumaticAudioState.NONE;
            }
        } else {
            pneumaticAudioState = tag.getBoolean("mv_apply_audio_active")
                    ? PneumaticAudioState.MV_SERVICE : PneumaticAudioState.NONE;
        }
    }

    protected static double clamp(final double value, final double min, final double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int pressureSignal(final double pressure, final double maximum) {
        return Mth.clamp((int) Math.round(pressure / maximum * 15.0), 0, 15);
    }

    @Override
    protected void saveAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        saveAir(tag);
    }

    @Override
    protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        clientInputs = tag.getCompound("railbrakes:live_inputs").copy();
        loadAir(tag);
    }
}
