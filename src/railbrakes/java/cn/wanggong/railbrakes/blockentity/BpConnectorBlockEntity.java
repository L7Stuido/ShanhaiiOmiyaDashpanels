package cn.wanggong.railbrakes.blockentity;

import cn.wanggong.railbrakes.AirBrakeNetwork;
import cn.wanggong.railbrakes.block.BpConnectorBlock;
import cn.wanggong.railbrakes.block.BrakePipeBlock;
import cn.wanggong.railbrakes.block.PneumaticEndpointBlock;
import cn.wanggong.railbrakes.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.function.Consumer;

/**
 * Two-port endpoint used to route a manually placed pneumatic cable. Its front port carries
 * a cock valve: the cable remains mechanically connected while closed, but cannot pass air.
 */
public class BpConnectorBlockEntity extends PneumaticEndpointBlockEntity {
    public static final int MAX_OFFSET = 3 * 64;
    private static java.util.function.Function<BpConnectorBlockEntity, Vec3> offsetPreview = c -> null;
    public static void installOffsetPreview(java.util.function.Function<BpConnectorBlockEntity, Vec3> preview) { offsetPreview = preview; }
    private boolean valveLeakActive;
    private int hoseLength=cn.wanggong.railbrakes.BpHose.DEFAULT_LENGTH;
    private boolean hoseJoined;
    private SimurailCouplerReference simurailCouplerReference;
    private boolean simurailCouplingEnabled;
    private boolean automaticCouplingLinked;

    public record SimurailCouplerReference(BlockPos pos, @org.jetbrains.annotations.Nullable java.util.UUID subLevelId) { }

    public @org.jetbrains.annotations.Nullable SimurailCouplerReference simurailCouplerReference() {
        return simurailCouplerReference;
    }

    public boolean simurailCouplingEnabled() {
        return simurailCouplingEnabled;
    }

    public boolean automaticCouplingLinked() {
        return automaticCouplingLinked;
    }

    public void setSimurailCouplerReference(@org.jetbrains.annotations.Nullable SimurailCouplerReference reference) {
        simurailCouplerReference = reference;
        simurailCouplingEnabled = false;
        automaticCouplingLinked = false;
        sync();
    }

    public void clearSimurailCouplerReference() {
        simurailCouplerReference = null;
        simurailCouplingEnabled = false;
        automaticCouplingLinked = false;
        sync();
    }

    public boolean setSimurailCouplingEnabled(boolean enabled) {
        if (enabled && simurailCouplerReference == null) return false;
        if (simurailCouplingEnabled != enabled) {
            simurailCouplingEnabled = enabled;
            sync();
        }
        return true;
    }

    public void setAutomaticCouplingLinked(boolean linked) {
        if (automaticCouplingLinked == linked) return;
        automaticCouplingLinked = linked;
        sync();
    }
    public static final int MIN_CHAIN = 8, MAX_CHAIN = 192, DEFAULT_CHAIN = 48;
    private int chainUnits = DEFAULT_CHAIN;
    public int chainUnits() { return chainUnits; }
    public double chainLength() { return chainUnits / 64.; }
    public boolean setChainUnits(int value) {
        if (value < MIN_CHAIN || value > MAX_CHAIN) return false;
        if (value != chainUnits) { chainUnits = value; sync(); }
        return true;
    }
    private boolean rackEnabled;
    private final int[] rackOffset = new int[3];
    public boolean rackEnabled() { return rackEnabled; }
    public int rackOffset(int axis) { return rackOffset[axis]; }
    public Vec3 rackBase() {
        return cn.wanggong.railbrakes.block.PneumaticEndpointBlock.cablePortPosition(this, cn.wanggong.railbrakes.BpHose.face(this))
                .add(0, -hoseLength() * .65, 0);
    }
    public Vec3 rackAnchor() {
        return rackBase().add(rackOffset[0]/64., rackOffset[1]/64., rackOffset[2]/64.);
    }
    public void configureRack(int index, int value) {
        if (index == 0) rackEnabled = value != 0;
        else rackOffset[index-1] = clampOffset(value);
        sync();
    }
    private final cn.wanggong.railbrakes.BpHose.State hoseState=new cn.wanggong.railbrakes.BpHose.State();
    public cn.wanggong.railbrakes.BpHose.State hoseState(){return hoseState;}
    public double hoseLength(){return hoseLength/64.;}
    public int hoseLengthUnits(){return hoseLength;}
    public boolean hoseJoined(){return hoseJoined;}
    public void setHoseJoined(boolean value){hoseJoined=value;}
    public boolean setHoseLength(int value){
        if(value<cn.wanggong.railbrakes.BpHose.MIN_LENGTH||value>cn.wanggong.railbrakes.BpHose.MAX_LENGTH)return false;
        var peer=cn.wanggong.railbrakes.BpHose.peer(this);
        if(peer!=null&&cn.wanggong.railbrakes.BpHose.anchor(this,1).distanceTo(cn.wanggong.railbrakes.BpHose.anchor(peer,1))>value/64.+peer.hoseLength())return false;
        if(value!=hoseLength){hoseLength=value;sync();}return true;
    }
    @Override public void removeLink(Direction face){
        if(isValveSide(face)){hoseJoined=false;hoseState.holder=null;automaticCouplingLinked=false;}
        super.removeLink(face);
    }

    @Override public void setLink(Direction face, EndpointReference target) {
        if (isValveSide(face)) automaticCouplingLinked = false;
        super.setLink(face, target);
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries){
        var tag=super.getUpdateTag(registries);cn.wanggong.railbrakes.BpHose.writeRuntime(this,tag);return tag;
    }
    /** Local connector translation in sixty-fourths of a block. */
    private int offsetX;
    private int offsetY;
    private int offsetZ;
    private static Consumer<BpConnectorBlockEntity> clientTickHook = connector -> { };
    private static Consumer<BpConnectorBlockEntity> clientRemovalHook = connector -> { };

    public BpConnectorBlockEntity(final BlockPos pos, final BlockState state) {
        super(ModBlockEntities.BP_CONNECTOR.get(), pos, state);
    }

    /** A connector ticks only to keep the central pressure network and valve audio state current. */
    public static void serverTick(final Level level, final BlockPos pos, final BlockState state,
                                  final BpConnectorBlockEntity connector) {
        if (!level.isClientSide) { AirBrakeNetwork.tick(level); cn.wanggong.railbrakes.BpHose.tick(connector); }
    }

    public static void clientTick(final Level level, final BlockPos pos, final BlockState state,
                                  final BpConnectorBlockEntity connector) {
        if (level.isClientSide) clientTickHook.accept(connector);
    }

    public static void installClientAudioHooks(final Consumer<BpConnectorBlockEntity> tickHook,
                                               final Consumer<BpConnectorBlockEntity> removalHook) {
        clientTickHook = tickHook;
        clientRemovalHook = removalHook;
    }

    public boolean isValveOpen() {
        return getBlockState().hasProperty(BpConnectorBlock.OPEN)
                && getBlockState().getValue(BpConnectorBlock.OPEN);
    }

    public int offsetX() { return offsetX; }
    public int offsetY() { return offsetY; }
    public int offsetZ() { return offsetZ; }

    public Vec3 positionOffset() {
        if (getLevel() != null && getLevel().isClientSide()) {
            Vec3 preview = offsetPreview.apply(this);
            if (preview != null) return preview;
        }
        return new Vec3(offsetX / 64.0, offsetY / 64.0, offsetZ / 64.0);
    }

    public void setPositionOffset(final int x, final int y, final int z) {
        final int clampedX = clampOffset(x);
        final int clampedY = clampOffset(y);
        final int clampedZ = clampOffset(z);
        if (offsetX == clampedX && offsetY == clampedY && offsetZ == clampedZ) return;
        offsetX = clampedX;
        offsetY = clampedY;
        offsetZ = clampedZ;
        sync();
    }

    public void adjustPositionOffset(final int axis, final int amount) {
        setPositionOffset(offsetX + (axis == 0 ? amount : 0),
                offsetY + (axis == 1 ? amount : 0),
                offsetZ + (axis == 2 ? amount : 0));
    }

    private static int clampOffset(final int value) {
        return Math.max(-MAX_OFFSET, Math.min(MAX_OFFSET, value));
    }

    /** Synced server state used by the client-side emergency exhaust sound at the cock itself. */
    public boolean isValveLeakActive() {
        return valveLeakActive;
    }

    public void setValveLeakActive(final boolean active) {
        if (valveLeakActive == active) return;
        valveLeakActive = active;
        sync();
    }

    /** The front end of the long connector is the valve/coupler end. */
    public boolean isValveSide(final Direction face) {
        return face == PneumaticEndpointBlock.getFront(getBlockState());
    }

    /**
     * The rear port is the fixed vehicle-side connection. The front port is usable only after
     * the hand valve has been opened.
     */
    public boolean isPortOpen(final Direction face) {
        if (!PneumaticEndpointBlock.isPneumaticPort(getBlockState(), face)) return false;
        return !isValveSide(face) || isValveOpen();
    }

    @Override
    public boolean isPneumaticPortOpen(final Direction face) {
        return isPortOpen(face);
    }

    /** The internal route between the vehicle side and coupler side needs the valve open. */
    @Override
    public boolean allowsPneumaticTransit(final Direction incoming, final Direction outgoing) {
        return incoming != outgoing
                && PneumaticEndpointBlock.isPneumaticPort(getBlockState(), incoming)
                && PneumaticEndpointBlock.isPneumaticPort(getBlockState(), outgoing)
                && isValveOpen();
    }

    /** True only for a reciprocal, loaded manual cable link. */
    public boolean hasValidLink(final Direction face) {
        final EndpointReference reference = getLink(face);
        if (reference == null) return false;
        final PneumaticEndpointBlockEntity other = resolve(reference);
        if (other == null) return false;
        for (final Direction otherFace : other.getLinkedFaces()) {
            final EndpointReference reverse = other.getLink(otherFace);
            if (reverse != null && reverse.matches(this)) return true;
        }
        return false;
    }

    /**
     * Detects a hard-connected pipe or endpoint on the selected face. Manual cable links are
     * exposed separately by {@link #hasValidLink(Direction)} because they may span Sable bodies.
     */
    public boolean hasPneumaticNeighbour(final Direction face) {
        if (!PneumaticEndpointBlock.isPneumaticPort(getBlockState(), face)) return false;
        final Level level = getLevel();
        if (level == null) return false;
        final BlockPos adjacentPos = PneumaticEndpointBlock.connectedNeighbourPos(this, face);
        if (level.getBlockState(adjacentPos).getBlock() instanceof BrakePipeBlock) return true;
        final BlockEntity adjacent = level.getBlockEntity(adjacentPos);
        return adjacent instanceof PneumaticEndpointBlockEntity endpoint
                && endpoint != this
                // A closed cock is still a physically connected cock.  Its closed
                // state must stop flow, but must not make the other open cock vent
                // to atmosphere merely because the port is currently isolated.
                && PneumaticEndpointBlock.isPneumaticPort(endpoint.getBlockState(), face.getOpposite());
    }

    public boolean hasValidPneumaticConnection(final Direction face) {
        return hasValidLink(face) || hasPneumaticNeighbour(face);
    }

    /** An open, uncoupled front cock vents the brake pipe to atmosphere. */
    public boolean hasOpenUncoupledValve() {
        final Direction valveFace = PneumaticEndpointBlock.getFront(getBlockState());
        return isValveOpen() && !hasValidPneumaticConnection(valveFace);
    }

    @Override
    public void setRemoved() {
        if (getLevel() != null && getLevel().isClientSide) clientRemovalHook.accept(this);
        super.setRemoved();
    }

    @Override
    protected void saveAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("hose_length",hoseLength);
        tag.putInt("rack_chain_length", chainUnits);
        tag.putBoolean("rack_enabled", rackEnabled);
        tag.putIntArray("rack_offset", rackOffset.clone());
        tag.putBoolean("hose_joined",hoseJoined);
        if (simurailCouplerReference != null) {
            tag.putLong("simurail_coupler_pos", simurailCouplerReference.pos().asLong());
            if (simurailCouplerReference.subLevelId() != null)
                tag.putUUID("simurail_coupler_sub_level", simurailCouplerReference.subLevelId());
        }
        tag.putBoolean("simurail_coupling_enabled", simurailCouplingEnabled);
        tag.putBoolean("automatic_coupling_linked", automaticCouplingLinked);
        tag.putBoolean("valve_leak_active", valveLeakActive);
        tag.putInt("position_offset_x", offsetX);
        tag.putInt("position_offset_y", offsetY);
        tag.putInt("position_offset_z", offsetZ);
    }

    @Override
    protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        chainUnits = tag.contains("rack_chain_length") ? Math.clamp(tag.getInt("rack_chain_length"), MIN_CHAIN, MAX_CHAIN) : DEFAULT_CHAIN;
        rackEnabled = tag.getBoolean("rack_enabled");
        int[] savedRack = tag.getIntArray("rack_offset");
        for (int i=0; i<3; i++) rackOffset[i] = savedRack.length==3 ? clampOffset(savedRack[i]) : 0;
        hoseLength=tag.contains("hose_length")?Math.clamp(tag.getInt("hose_length"),cn.wanggong.railbrakes.BpHose.MIN_LENGTH,cn.wanggong.railbrakes.BpHose.MAX_LENGTH):cn.wanggong.railbrakes.BpHose.DEFAULT_LENGTH;
        hoseJoined=tag.getBoolean("hose_joined")&&getLink(cn.wanggong.railbrakes.BpHose.face(this))!=null;
        simurailCouplerReference = tag.contains("simurail_coupler_pos")
                ? new SimurailCouplerReference(BlockPos.of(tag.getLong("simurail_coupler_pos")),
                        tag.hasUUID("simurail_coupler_sub_level") ? tag.getUUID("simurail_coupler_sub_level") : null)
                : null;
        simurailCouplingEnabled = simurailCouplerReference != null && tag.getBoolean("simurail_coupling_enabled");
        automaticCouplingLinked = tag.getBoolean("automatic_coupling_linked");
        cn.wanggong.railbrakes.BpHose.readRuntime(this,tag);
        valveLeakActive = tag.getBoolean("valve_leak_active");
        offsetX = clampOffset(tag.getInt("position_offset_x"));
        offsetY = clampOffset(tag.getInt("position_offset_y"));
        offsetZ = clampOffset(tag.getInt("position_offset_z"));
    }
}
