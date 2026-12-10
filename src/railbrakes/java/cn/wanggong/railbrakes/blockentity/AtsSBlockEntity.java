package cn.wanggong.railbrakes.blockentity;

import cn.wanggong.railbrakes.AirBrakeNetwork;
import cn.wanggong.railbrakes.registry.ModBlockEntities;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** ATS-S pulse state machine: initial warning, five-second acknowledgement window, then alarm output. */
public final class AtsSBlockEntity extends PneumaticEndpointBlockEntity {
    public enum State { IDLE, INITIAL, WINDOW, TIMEOUT, CHANGE, ACK_TIMEOUT }
    private static final Object LOCK = new Object();
    private static final Set<AtsSBlockEntity> INSTANCES =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private State state = State.IDLE;
    private int ticks; // Migration from tick-based warnings.
    private long deadline;
    private boolean previousSignal;

    public AtsSBlockEntity(final BlockPos pos, final BlockState blockState) {
        super(ModBlockEntities.ATS_S.get(), pos, blockState);
    }

    @Override public void onLoad() {
        super.onLoad();
        synchronized (LOCK) {
            INSTANCES.add(this);
        }
    }

    public static void tick(final Level level, final BlockPos pos, final BlockState blockState, final AtsSBlockEntity node) {
        if (level.isClientSide) {
            clientTickHook.accept(node);
            return;
        }
        final boolean signal = AirBrakeNetwork.fourSideSignal(level, pos, blockState) > 0
                || level.getBestNeighborSignal(pos) > 0;
        final boolean pulse = signal && !node.previousSignal;
        node.previousSignal = signal;
        long now=System.currentTimeMillis();
        if(node.state==State.INITIAL || node.state==State.WINDOW){
            if(node.deadline==0)node.deadline=now+Math.clamp(100-node.ticks,1,100)*50L;
            if(now>=node.deadline)node.transition(State.TIMEOUT);
        }
        if(pulse){
            switch(node.state){
                case IDLE -> {node.deadline=now+5000;node.transition(State.WINDOW);}
                case INITIAL,WINDOW -> node.transition(State.CHANGE);
                case TIMEOUT -> node.transition(State.ACK_TIMEOUT);
                case CHANGE,ACK_TIMEOUT -> node.transition(State.IDLE);
            }
        }
    }
    private void transition(State next){
        state=next;ticks=0;setChanged();sync();AtsSOutputBlockEntity.notifyFor(this);
    }
    public State state() { return state; }
    public boolean isTimeout() { return state == State.TIMEOUT || state == State.ACK_TIMEOUT; }

    public static int outputSignal(final Level level, final BlockPos pos) {
        if (level == null) return 0;
        final SubLevel body = Sable.HELPER.getContaining(level, pos);
        final List<AtsSBlockEntity> nodes;
        synchronized (LOCK) {
            nodes = List.copyOf(INSTANCES);
        }
        for (final AtsSBlockEntity node : nodes) {
            if (node.isRemoved() || node.getLevel() == null || node.getLevel().isClientSide() != level.isClientSide()) continue;
            final SubLevel nodeBody = Sable.HELPER.getContaining(node.getLevel(), node.getBlockPos());
            final boolean same = body != null || nodeBody != null
                    ? body != null && nodeBody != null && body.getUniqueId().equals(nodeBody.getUniqueId())
                    : node.getLevel() == level;
            if (same && node.isTimeout()) return 15;
        }
        return 0;
    }

    static boolean samePhysicalBody(final Level firstLevel, final BlockPos firstPos,
                                     final Level secondLevel, final BlockPos secondPos) {
        if (firstLevel == null || secondLevel == null || firstLevel.isClientSide() != secondLevel.isClientSide()) return false;
        final SubLevel first = Sable.HELPER.getContaining(firstLevel, firstPos);
        final SubLevel second = Sable.HELPER.getContaining(secondLevel, secondPos);
        if (first != null || second != null) return first != null && second != null && first.getUniqueId().equals(second.getUniqueId());
        return firstLevel == secondLevel;
    }

    private static java.util.function.Consumer<AtsSBlockEntity> clientTickHook = node -> { };
    private static java.util.function.Consumer<AtsSBlockEntity> clientRemovalHook = node -> { };
    public static void installClientAudioHooks(final java.util.function.Consumer<AtsSBlockEntity> tick,
                                                final java.util.function.Consumer<AtsSBlockEntity> remove) {
        clientTickHook = tick; clientRemovalHook = remove;
    }
    @Override public void setRemoved() {
        if (level != null && level.isClientSide) clientRemovalHook.accept(this);
        synchronized (LOCK) {
            INSTANCES.remove(this);
        }
        super.setRemoved();
    }

    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
    @Override public CompoundTag getUpdateTag(final HolderLookup.Provider registries) { return saveWithoutMetadata(registries); }
    @Override protected void saveAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries); tag.putString("state", state.name()); tag.putLong("deadline",deadline);tag.putInt("ticks", ticks); tag.putBoolean("previous_signal", previousSignal);
    }
    @Override protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        try { state = State.valueOf(tag.getString("state")); } catch (IllegalArgumentException ignored) { state = State.IDLE; }
        deadline=tag.getLong("deadline");ticks = tag.getInt("ticks"); previousSignal = tag.getBoolean("previous_signal");
    }
}
