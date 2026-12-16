package com.shanhaii.dashpanels.reverser.content;

import com.shanhaii.dashpanels.reverser.traction.PhysicalTraction;
import edn.lakeopossmc.drivebysable.cable.CableNetworkManager;
import edn.lakeopossmc.drivebysable.cable.graph.CableNetworkNode.CableNetworkSink;
import edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.io.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.DyeColor;
import com.shanhaii.omiyadashpanels.instrument.Instruments;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import java.util.*;

/** Cab ownership gates publication, not handle positions or instrument telemetry. */
public final class CabOutputAuthority {
    public enum Access { LOCAL, REMOTE, STANDBY, ARMING }
    private record Frame(Map<Module, Access> access, Set<Module> selectors, Set<UUID> heldBodies,
                         Map<Module, Map<String,Integer>> signals, Map<Module, Map<String,Double>> floats,
                         Map<Module, EndLights> endLights) {}
    // Pneumatic integration may read the published immutable frame on Sable's physics thread.
    // Level unload explicitly removes it; publishing through CHM supplies the visibility barrier.
    private static final Map<ServerLevel, Frame> FRAMES = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<ServerLevel, Set<ModuleInstanceKey>> ARMED = new WeakHashMap<>();
    private CabOutputAuthority() {}
    public static void clear() { FRAMES.clear(); ARMED.clear(); }
    public static void forget(ServerLevel level) { FRAMES.remove(level); ARMED.remove(level); }

    public static boolean arm(ServerLevel level, TrainControlModule controller, List<Module> cab) {
        var id = ModuleInstanceKey.of(controller);
        var armed = ARMED.computeIfAbsent(level, ignored -> new HashSet<>());
        if (cab.stream().filter(PhysicalTraction::throttle).allMatch(m -> PhysicalTraction.request(m) == 0)) armed.add(id);
        return armed.contains(id);
    }

    public static void commit(ServerLevel level, Map<Module, Access> access, Set<Module> selectors,
                              Set<ModuleInstanceKey> activeTransmitters, Set<UUID> heldBodies) {
        commit(level, access, selectors, activeTransmitters, heldBodies, Map.of());
    }

    static void commit(ServerLevel level, Map<Module, Access> access, Set<Module> selectors,
                       Set<ModuleInstanceKey> activeTransmitters, Set<UUID> heldBodies, Map<Module, Module> localDoors) {
        ARMED.computeIfAbsent(level, ignored -> new HashSet<>()).retainAll(activeTransmitters);
        Map<Module, Map<String,Integer>> remote = new IdentityHashMap<>();
        Map<Module, Map<String,Double>> remoteFloat = new IdentityHashMap<>();
        Set<Module> sampled = Collections.newSetFromMap(new IdentityHashMap<>());
        access.forEach((module, permission) -> { if (permission == Access.REMOTE) sampled.add(module); });
        sampled.addAll(localDoors.keySet());
        for (Module module : sampled) {
            boolean redirected = localDoors.containsKey(module);
            Module command = localDoors.get(module);
            Map<String,Integer> values = new HashMap<>();
            if (module instanceof IInput input) values.put(module.getName(), redirected
                    ? DoorControls.output(module, "", input.getAnalog(), command) : input.getAnalog());
            if (module instanceof IMultiInput input) input.getValues((name, value) ->
                    values.put(DashPanelCableBridge.channelName(module.getName(), name), redirected
                            ? DoorControls.output(module, name, value.getAnalog(), command) : value.getAnalog()));
            remote.put(module, values);
            Map<String,Double> floats = new HashMap<>();
            if (module instanceof com.shanhaii.omiyadashpanels.telemetry.api.IFloatInput input)
                floats.put(module.getName(), input.getAnalogFloat());
            if (module instanceof com.shanhaii.omiyadashpanels.telemetry.api.IMultiFloatInput input)
                input.getFloatValues((name, value) -> {
                    String channel = DashPanelCableBridge.channelName(module.getName(), name);
                    // BlackSwitch is the door control with float channels. Both publish a normalized switch state.
                    floats.put(channel, redirected ? values.getOrDefault(channel, 0) / 15.0 : value.getAnalogFloat());
                });
            remoteFloat.put(module, floats);
        }
        var previous = FRAMES.put(level, new Frame(new IdentityHashMap<>(access), Set.copyOf(selectors),
                Set.copyOf(heldBodies), remote, remoteFloat, endLights(level)));
        // Drive caches unchanged source values. Re-publish through its per-edge gate so
        // revocation removes old contributions even when no handle has moved.
        var manager = CableNetworkManager.get(level);
        manager.getNetwork().forEach((position, channels) -> channels.forEach((channel, sinks) -> {
            var module = source(level, BlockPos.of(position), channel);
            if (module != null && (access.containsKey(module) || previous != null && previous.access.containsKey(module)))
                manager.setSource(level, BlockPos.of(position), channel, rawSignal(module, channel));
        }));
    }

    public static Module source(Level level, BlockPos pos, String channel) {
        var panel = DashPanelCableBridge.getPanel(level, pos);
        if (panel == null || channel == null) return null;
        return panel.getModules().values().stream()
                .filter(m -> channel.equals(m.getName()) || channel.startsWith(m.getName() + " - "))
                .max(Comparator.comparingInt(m -> m.getName().length())).orElse(null);
    }

    public static int rawSignal(Module module, String channel) {
        if (module instanceof IInput input && channel.equals(module.getName())) return input.getAnalog();
        int[] value = {0};
        if (module instanceof IMultiInput input) input.getValues((name, reader) -> {
            if (channel.equals(DashPanelCableBridge.channelName(module.getName(), name))) value[0] = reader.getAnalog();
        });
        return value[0];
    }

    public static Access access(Module module) {
        if (module == null || module.parentBlockEntity == null || !(CouplingPanels.root(module) instanceof ServerLevel level)) return Access.LOCAL;
        var frame = FRAMES.get(level);
        if (frame != null && frame.access.containsKey(module)) return frame.access.get(module);
        // A freshly loaded bound panel waits for arbitration. Independent panels can publish immediately.
        var body = CouplingPanels.body(module);
        if (body != null && com.shanhaii.omiyadashpanels.cab.CabBindings.get(level)
                .boundPanelPositions(body.getUniqueId()).contains(module.getParentPos())
                && CouplingPanels.loaded(level).stream().flatMap(p -> p.getModules().values().stream())
                .anyMatch(m -> m instanceof TrainControlModule && CouplingPanels.body(m) == body)) return Access.STANDBY;
        return Access.LOCAL;
    }

    public static boolean outputAllowed(Module module) {
        var access = access(module);
        return access == Access.LOCAL || access == Access.REMOTE;
    }

    public static boolean locked(Module module) {
        if (module == null || !(module instanceof IInput || module instanceof IMultiInput
                || module instanceof com.shanhaii.omiyadashpanels.telemetry.api.IFloatInput
                || module instanceof com.shanhaii.omiyadashpanels.telemetry.api.IMultiFloatInput)) return false;
        if (module.parentBlockEntity != null && CouplingPanels.root(module) instanceof ServerLevel level) {
            var frame = FRAMES.get(level);
            if (frame != null && frame.selectors.contains(module)) return false;
        }
        var access = access(module);
        // The chosen driver must be able to return the throttle to zero while arming.
        return access == Access.STANDBY || access == Access.REMOTE;
    }

    // Both ends of an existing locomotive share one HEAD wire and one TAIL wire.
    // Only the opposite bank swaps inputs. Keep all other consumers on the original wire.
    private record EndLights(BlockPos center, Direction forward, Instruments.Control head, Instruments.Control tail) {
        int project(Level level, Module source, String channel, CableNetworkSink sink, int signal) {
            boolean white = source == head;
            if (!channel.endsWith(white ? " - HEAD" : " - TAIL")) return signal;
            var pos = BlockPos.of(sink.position());
            if ((pos.getX()-center.getX()) * forward.getStepX() + (pos.getZ()-center.getZ()) * forward.getStepZ() >= 0) return signal;
            var target = CabOutputAuthority.source(level, pos, sink.sinkChannel());
            if (!(target instanceof RoundLightModule lamp) || CouplingPanels.body(source) != CouplingPanels.body(lamp)
                    || lamp.lightColor() != (white ? DyeColor.WHITE : DyeColor.RED)) return signal;
            var peer = white ? tail : head;
            if (!outputAllowed(peer)) return 0;
            String name = DashPanelCableBridge.channelName(peer.getName(),white ? "TAIL" : "HEAD");
            return publishedSignal(peer,name,peer.getAnalog());
        }
    }

    private static Map<Module, EndLights> endLights(ServerLevel level) {
        var result = new IdentityHashMap<Module, EndLights>();
        for (var desk : TrainControlNetwork.dualDesks(level)) {
            var cab = PhysicalTraction.cab(desk);
            if (cab == null || cab.forward == null || !(CouplingPanels.body(desk) instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel body)) continue;
            Instruments.Control head = null, tail = null;
            for (var module : TrainControlNetwork.view(level,desk).controllable()) {
                if (!(module instanceof Instruments.Control control)) continue;
                var channels = control.instrument().definition.channels;
                if (channels.size() != 1) continue;
                switch (channels.getFirst().name) {
                    case "HEAD" -> head = control;
                    case "TAIL" -> tail = control;
                }
            }
            if (head != null && tail != null) {
                var lights = new EndLights(body.getPlot().getCenterBlock(),cab.forward,head,tail);
                result.put(head,lights);
                result.put(tail,lights);
            }
        }
        return result;
    }

    public static int filter(Level level, long position, String channel, CableNetworkSink sink, int signal) {
        var module = source(level, BlockPos.of(position), channel);
        if (module == null || outputAllowed(module)) {
            int value = publishedSignal(module, channel, signal);
            if (module != null && sink.isModule() && level instanceof ServerLevel server) {
                var frame = FRAMES.get(server);
                var lights = frame == null ? null : frame.endLights.get(module);
                if (lights != null) return lights.project(level,module,channel,sink,value);
            }
            return value;
        }
        // Exemption is on the destination edge: a selector wired to a second device
        // must not leak a live output from the inactive cab to that device.
        if (sink.isModule() && controlInput(level, module, sink)) return signal;
        return 0;
    }

    public static int publishedSignal(Module module, String channel, int raw) {
        var access = access(module);
        if (module != null && module.parentBlockEntity != null && (access == Access.LOCAL || access == Access.REMOTE)
                && CouplingPanels.root(module) instanceof ServerLevel level) {
            var frame = FRAMES.get(level);
            var signals = frame == null ? null : frame.signals.get(module);
            if (signals != null) return signals.getOrDefault(channel, 0);
        }
        return access == Access.LOCAL ? raw : 0;
    }

    public static double publishedFloat(Module module, String channel, double raw) {
        var access = access(module);
        if (module != null && module.parentBlockEntity != null && (access == Access.LOCAL || access == Access.REMOTE)
                && CouplingPanels.root(module) instanceof ServerLevel level) {
            var frame = FRAMES.get(level);
            var floats = frame == null ? null : frame.floats.get(module);
            if (floats != null) return floats.getOrDefault(channel, Double.NaN);
        }
        return access == Access.LOCAL ? raw : Double.NaN;
    }

    private static boolean controlInput(Level level, Module source, CableNetworkSink sink) {
        var target = source(level, BlockPos.of(sink.position()), sink.sinkChannel());
        if (!(target instanceof TrainControlModule controller)) return false;
        if (!PhysicalTraction.cabModules(controller).contains(source)) return false;
        return List.of(TrainControlModule.ISOLATE,TrainControlModule.SWITCH, TrainControlModule.EMERGENCY, TrainControlModule.ACKNOWLEDGE,
                TrainControlModule.ATS_CONFIRM, TrainControlModule.ATS_RESET, TrainControlModule.ATS_ENABLE, TrainControlModule.AUTO_MODE, TrainControlModule.RECORD).stream()
                .anyMatch(name -> sink.sinkChannel().equals(DashPanelCableBridge.channelName(controller.getName(), name)));
    }

    /** Zero means release on some brake interfaces. Preserve pneumatic state while no cab is authorized. */
    public static boolean holdBrakes(Level level, BlockPos position) {
        var body = level == null ? null : dev.ryanhcode.sable.Sable.HELPER.getContaining(level, position);
        if (body == null || !(body.getLevel() instanceof ServerLevel server)) return false;
        var frame = FRAMES.get(server);
        return frame != null && frame.heldBodies.contains(body.getUniqueId());
    }
}
