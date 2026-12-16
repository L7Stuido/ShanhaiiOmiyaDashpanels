package com.shanhaii.omiyadashpanels.telemetry.drive;

import com.shanhaii.omiyadashpanels.telemetry.FloatInstrumentBridge;
import edn.lakeopossmc.drivebysable.cable.CableNetworkManager;
import edn.lakeopossmc.drivebysable.cable.ModuleSinkTarget;
import edn.lakeopossmc.drivebysable.cable.MultiChannelCableSource;
import edn.lakeopossmc.drivebysable.cable.graph.CableNetworkNode.CableNetworkSink;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Stores continuous readings only; Drive owns wiring, persistence and migration. */
public final class FloatCableNetwork {
    private static final Map<CableNetworkManager, State> STATES = new WeakHashMap<>();

    private record Sink(long pos, String channel) {}
    private record Reading(FloatSources.Sample sample, String sourceChannel, long sourcePos) {}
    private record Published(FloatSources.Sample sample, long tick) {}
    private static final class State {
        final Map<Long, Map<String, Published>> sourceValues = new HashMap<>();
        Set<Sink> connected = Set.of();
        final Set<Sink> active = new HashSet<>();
        final Set<Sink> pendingClear = new HashSet<>();
        boolean applying;
    }

    private FloatCableNetwork() {}

    /** A wired gauge keeps its cable source even when the source is currently zero. */
    public static boolean connected(ServerLevel level, BlockPos pos, String channel) {
        State state = STATES.get(CableNetworkManager.get(level));
        return state != null && state.connected.contains(new Sink(pos.asLong(),channel));
    }

    /** Installed on CableNetworkManager for RailBrakes' reflective publisher. */
    public static void trySetAnalogAt(Level level, BlockPos source, String channel,
                                      double value, String unit, double maximum) {
        if (!(level instanceof ServerLevel server) || !server.getServer().isSameThread()
                || source == null || channel == null || channel.isBlank()) return;
        CableNetworkManager manager = CableNetworkManager.get(level);
        if (!manager.hasSinks(source, channel)) return;
        State state = STATES.computeIfAbsent(manager, ignored -> new State());
        FloatSources.Sample sample = new FloatSources.Sample(value, unit == null ? "" : unit, maximum);
        if (!sample.valid() || !isSourceChannel(level, source, channel)) {
            Map<String, Published> values = state.sourceValues.get(source.asLong());
            if (values != null) values.remove(channel);
            return;
        }
        state.sourceValues.computeIfAbsent(source.asLong(), ignored -> new HashMap<>())
                .put(channel, new Published(sample, level.getGameTime()));
    }

    public static void tick(Level level, CableNetworkManager manager) {
        if (!(level instanceof ServerLevel server) || !server.getServer().isSameThread()) return;
        State state = STATES.computeIfAbsent(manager, ignored -> new State());
        if (state.applying) return;
        state.applying = true;
        try {
            propagate(server, manager, state);
        } finally {
            state.applying = false;
        }
    }

    private static void propagate(ServerLevel level, CableNetworkManager manager, State state) {
        Map<Long, Map<String, Set<CableNetworkSink>>> graph = manager.getNetwork();
        Map<Sink, List<Reading>> candidates = new HashMap<>();
        Set<Sink> connected = new HashSet<>();
        state.sourceValues.keySet().retainAll(graph.keySet());
        for (var source : graph.entrySet()) {
            BlockPos pos = BlockPos.of(source.getKey());
            Map<String, Published> stored = state.sourceValues.computeIfAbsent(source.getKey(), ignored -> new HashMap<>());
            stored.keySet().retainAll(source.getValue().keySet());
            boolean loaded = FloatSources.blockEntity(level, pos) != null;
            List<String> sourceChannels = loaded ? FloatSources.channels(level, pos) : List.of();
            for (var channel : source.getValue().entrySet()) {
                String sourceChannel = channel.getKey();
                FloatSources.Sample liveSample = loaded ? FloatSources.read(level, pos, sourceChannel) : null;
                FloatSources.Sample sample = liveSample;
                Published published = stored.get(sourceChannel);
                // A custom publisher may feed a source through the public API. Keep
                // that server-side sample until it is refreshed or expires.
                if (sample == null && published != null
                        && level.getGameTime() - published.tick() <= 40) sample = published.sample();
                if (sample == null && loaded && sourceChannels.isEmpty()) {
                    double value = FloatInstrumentBridge.getFloatSourceValue(level, pos, sourceChannel);
                    if (Double.isFinite(value)) sample = new FloatSources.Sample(value, "", 1);
                }
                if (liveSample != null) {
                    stored.put(sourceChannel, new Published(liveSample, level.getGameTime()));
                } else if (sample == null) stored.remove(sourceChannel);
                for (CableNetworkSink destination : channel.getValue()) {
                    if (!destination.isModule()) continue;
                    Sink sink = new Sink(destination.position(), destination.sinkChannel());
                    connected.add(sink);
                    var module = com.shanhaii.dashpanels.reverser.content.CabOutputAuthority.source(level, pos, sourceChannel);
                    if (sample != null && com.shanhaii.dashpanels.reverser.content.CabOutputAuthority.outputAllowed(module)) candidates.computeIfAbsent(sink, ignored -> new ArrayList<>())
                            .add(new Reading(sample, sourceChannel, source.getKey()));
                }
            }
            if (stored.isEmpty()) state.sourceValues.remove(source.getKey());
        }

        Set<Sink> nextActive = new HashSet<>();
        for (var sinkEntry : candidates.entrySet()) {
            Sink sink = sinkEntry.getKey();
            BlockPos pos = BlockPos.of(sink.pos);
            if (!validSink(level, pos, sink.channel)) continue;
            // Weak readings go first: the strongest mapping-compatible source wins.
            sinkEntry.getValue().sort(Comparator.comparingDouble((Reading reading) -> Math.abs(reading.sample.value()))
                    .thenComparingLong(Reading::sourcePos).thenComparing(Reading::sourceChannel));
            for (Reading reading : sinkEntry.getValue()) {
                FloatSources.Sample sample = reading.sample;
                if (FloatInstrumentBridge.applyFloatSinkValue(level, pos, sink.channel,
                        sample.value(), sample.unit(), sample.maximum(), reading.sourceChannel)) nextActive.add(sink);
            }
        }
        state.connected = connected;
        state.pendingClear.addAll(state.active);
        state.pendingClear.addAll(connected);
        state.pendingClear.removeAll(nextActive);
        for (Sink sink : Set.copyOf(state.pendingClear)) {
            BlockPos pos = BlockPos.of(sink.pos);
            if (CableNetworkManager.isPendingAssembly(level, pos) || !FloatSources.isLoaded(level, pos)) continue;
            FloatInstrumentBridge.clearFloatSinkValue(level, pos, sink.channel);
            state.pendingClear.remove(sink);
        }
        state.active.clear();
        state.active.addAll(nextActive);
    }

    private static boolean isSourceChannel(Level level, BlockPos pos, String channel) {
        if (FloatSources.channels(level, pos).contains(channel)) return true;
        BlockEntity entity = FloatSources.blockEntity(level, pos);
        return entity != null && entity.getBlockState().getBlock() instanceof MultiChannelCableSource source
                && source.cable$getChannels(level, pos).contains(channel);
    }

    private static boolean validSink(Level level, BlockPos pos, String channel) {
        BlockEntity entity = FloatSources.blockEntity(level, pos);
        return entity != null && entity.getBlockState().getBlock() instanceof ModuleSinkTarget sink
                && sink.cable$getSinkChannels(level, pos).contains(channel);
    }

    /** Prevents legacy bookkeeping from overwriting an active continuous reading. */
    public static boolean controlsSink(Level level, BlockPos pos, String channel) {
        if (level == null || level.isClientSide() || pos == null || channel == null) return false;
        State state = STATES.get(CableNetworkManager.get(level));
        return state != null && state.active.contains(new Sink(pos.asLong(), channel));
    }

    public static void reset(CableNetworkManager manager) {
        State state = STATES.get(manager);
        if (state != null) {
            state.sourceValues.clear();
            state.connected = Set.of();
            state.pendingClear.addAll(state.active);
            state.active.clear();
        }
    }
}
