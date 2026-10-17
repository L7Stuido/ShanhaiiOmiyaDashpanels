package com.shanhaii.omiyadashpanels.controls;

import com.mojang.logging.LogUtils;
import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Server-owned sessions; a body may have one keyboard/controller operator at a time. */
public final class ControlSessions {
    private static final Map<UUID, State> SESSIONS = new HashMap<>();
    private static final ThreadLocal<Invocation> INVOCATION = new ThreadLocal<>();
    private static final int TIMEOUT = 40;
    /** Server-side repeat cadence: 10 steps per second at the normal 20 TPS. */
    private static final int REPEAT_INTERVAL_TICKS = 2;
    private record Target(BlockPos pos, String module) {}
    private record Invocation(ServerPlayer player, BlockPos pos) {}

    private static final class State {
        final ServerPlayer player;
        final ServerLevel level;
        final BlockPos anchor;
        final UUID body;
        final Map<Target, Map<String, Float>> previous = new HashMap<>();
        final Map<Target, Module> modules = new HashMap<>();
        final Deque<FrameState> frames = new ArrayDeque<>();
        Set<Integer> keys = Set.of();
        Map<Target, Map<String, Float>> hardware = Map.of();
        long lastFrame;
        int ticks;
        int repeatTicks;
        State(ServerPlayer player, BlockPos anchor, UUID body) {
            this.player = player;
            this.level = player.serverLevel();
            this.anchor = anchor.immutable();
            this.body = body;
            this.lastFrame = level.getGameTime();
        }
    }

    private record FrameState(Set<Integer> keys, Map<Target, Map<String, Float>> hardware) {}

    private ControlSessions() {}

    public static void select(ServerPlayer player, BlockPos pos) {
        if (!player.isAlive() || player.isSpectator() || !player.isShiftKeyDown()
                || !player.getMainHandItem().isEmpty()
                || !SableDashpanelsAccess.isWithinInteractionRange(player, pos)
                || !(SableDashpanelsAccess.findBlockEntity(player.level(), pos) instanceof AbstractPanelBlockEntity)) return;
        ServerSubLevel body = bodyAt(player.serverLevel(), pos);
        if (body == null) return;
        State current = SESSIONS.get(player.getUUID());
        if (current != null && current.body.equals(body.getUniqueId()) && valid(current)) return;
        for (State other : new ArrayList<>(SESSIONS.values())) {
            if (!valid(other)) {
                stop(other.player, false);
                continue;
            }
            if (other.player != player && other.level == player.serverLevel() && other.body.equals(body.getUniqueId())) {
                player.displayClientMessage(Component.translatable("controls.reverser_addon.busy"), true);
                return;
            }
        }
        stop(player, false);
        State state = new State(player, pos, body.getUniqueId());
        SESSIONS.put(player.getUUID(), state);
        PacketDistributor.sendToPlayer(player, new ControlPackets.Session(true));
        player.displayClientMessage(Component.translatable("controls.reverser_addon.active"), true);
    }

    public static void receive(ServerPlayer player, ControlPackets.Frame frame) {
        State state = SESSIONS.get(player.getUUID());
        if (state == null || frame == null) return;
        if (frame.keys() == null || frame.inputs() == null) {
            stop(player, true);
            return;
        }
        if (frame.exit() || !valid(state)) {
            stop(player, true);
            return;
        }
        Set<Integer> keys = new HashSet<>();
        for (int key : frame.keys()) if (KeyBindingValue.isValidKey(key)) keys.add(key);
        Map<Target, Map<String, Float>> hardware = new HashMap<>();
        for (ControlPackets.TargetInput input : frame.inputs()) {
            if (input == null || input.pos() == null || input.module() == null || input.module().isBlank()
                    || input.module().length() > 128 || input.action() == null || input.action().isBlank()
                    || input.action().length() > 32 || !Float.isFinite(input.value())
                    || input.value() < -1 || input.value() > 1 || !sameBody(state, input.pos())) continue;
            hardware.computeIfAbsent(new Target(input.pos().immutable(), input.module()), ignored -> new HashMap<>())
                    .put(input.action(), input.value());
        }
        synchronized (state) {
            // Keep edge transitions (press then release) instead of allowing a
            // fast client frame to overwrite the preceding state. The bound is
            // deliberately small so a client cannot create an unbounded backlog.
            if (state.frames.size() >= 8) state.frames.removeFirst();
            state.frames.addLast(new FrameState(Set.copyOf(keys), freeze(hardware)));
        }
        state.lastFrame = state.level.getGameTime();
    }

    public static void tick(ServerTickEvent.Post event) {
        for (State state : new ArrayList<>(SESSIONS.values())) {
            if (!valid(state) || state.level.getGameTime() - state.lastFrame > TIMEOUT) {
                stop(state.player, true);
                continue;
            }
            try {
                List<FrameState> pending = new ArrayList<>();
                synchronized (state) {
                    while (!state.frames.isEmpty() && pending.size() < 8) pending.add(state.frames.removeFirst());
                }
                boolean stateChanged = false;
                for (FrameState frame : pending) {
                    boolean changed = !state.keys.equals(frame.keys()) || !state.hardware.equals(frame.hardware());
                    stateChanged |= changed;
                    state.keys = frame.keys();
                    state.hardware = frame.hardware();
                    if (changed) apply(state, false, false);
                }
                // Repeat is driven only by server ticks. A client heartbeat or
                // burst of queued frames cannot accelerate analog movement.
                boolean active = !state.keys.isEmpty() || !state.hardware.isEmpty();
                if (!active || stateChanged) {
                    state.repeatTicks = 0;
                } else if (++state.repeatTicks >= REPEAT_INTERVAL_TICKS) {
                    apply(state, false, true);
                    state.repeatTicks = 0;
                }
                state.ticks++;
            } catch (RuntimeException failure) {
                LogUtils.getLogger().warn("Ending panel control session after a failed update", failure);
                stop(state.player, true);
            }
        }
    }

    private static boolean valid(State state) {
        try {
            return state.player.isAlive() && !state.player.isSpectator()
                    && state.player.serverLevel() == state.level
                    && SableDashpanelsAccess.isWithinInteractionRange(state.player, state.anchor)
                    && SableDashpanelsAccess.findBlockEntity(state.level, state.anchor) instanceof AbstractPanelBlockEntity
                    && sameBody(state, state.anchor);
        } catch (RuntimeException invalidWorldState) {
            return false;
        }
    }

    private static ServerSubLevel bodyAt(ServerLevel level, BlockPos pos) {
        return SableCompanion.INSTANCE.getContaining(level, pos) instanceof ServerSubLevel body ? body : null;
    }

    private static boolean sameBody(State state, BlockPos pos) {
        try {
            ServerSubLevel body = bodyAt(state.level, pos);
            return body != null && state.body.equals(body.getUniqueId());
        } catch (RuntimeException invalidWorldState) {
            return false;
        }
    }

    private static List<AbstractPanelBlockEntity> panels(State state) {
        ServerSubLevel body = bodyAt(state.level, state.anchor);
        if (body == null || body.getPlot() == null || !state.body.equals(body.getUniqueId())) return List.of();
        List<AbstractPanelBlockEntity> result = new ArrayList<>();
        for (var holder : body.getPlot().getLoadedChunks()) {
            for (var entity : holder.getChunk().getBlockEntities().values()) {
                if (entity instanceof AbstractPanelBlockEntity panel && !panel.isRemoved()) result.add(panel);
            }
        }
        return result;
    }

    private static void apply(State state, boolean release, boolean repeatTick) {
        Set<Target> seen = new HashSet<>();
        if (release) {
            for (Map.Entry<Target, Module> entry : new ArrayList<>(state.modules.entrySet())) {
                releaseTarget(state, entry.getKey(), entry.getValue());
            }
            state.modules.clear();
            state.previous.clear();
            return;
        }
        for (AbstractPanelBlockEntity panel : panels(state)) {
            boolean changed = false;
            for (Module module : panel.getModules().values()) {
                Target target = new Target(panel.getBlockPos(), module.getName());
                seen.add(target);
                state.modules.put(target, module);
                Map<String, Float> previous = state.previous.getOrDefault(target, Map.of());
                Map<String, Float> values = new LinkedHashMap<>();
                if (!release && module instanceof ModuleBindings bindings) {
                    for (var binding : bindings.controls$bindings().entrySet()) {
                        if (state.keys.contains(binding.getValue().get())) values.put(binding.getKey(), 1F);
                    }
                    Map<String, Float> hardware = state.hardware.getOrDefault(target, Map.of());
                    List<String> actions = ControlAdapters.actions(module);
                    for (var input : hardware.entrySet()) {
                        String action = input.getKey();
                        if (actions.contains(action) || action.equals("axis") || action.equals("axis_x") || action.equals("axis_y")) {
                            values.put(action, input.getValue());
                        }
                    }
                }
                boolean repeat = repeatTick;
                if (previous.equals(values) && (values.isEmpty() || !repeat)) continue;
                INVOCATION.set(new Invocation(state.player, panel.getBlockPos()));
                try {
                    ControlAdapters.apply(module, state.player, values, previous, repeat);
                    changed = true;
                } finally {
                    INVOCATION.remove();
                }
                if (values.isEmpty()) state.previous.remove(target);
                else state.previous.put(target, Map.copyOf(values));
            }
            if (changed) {
                panel.setChanged();
                panel.blockChanged();
            }
        }
        // A panel may have been unloaded, moved, split, or renamed. Release
        // the old module before dropping its target identity.
        for (Target stale : new HashSet<>(state.previous.keySet())) {
            if (!seen.contains(stale)) {
                Module module = state.modules.get(stale);
                if (module != null) releaseTarget(state, stale, module);
                state.previous.remove(stale);
            }
        }
        state.modules.keySet().retainAll(seen);
    }

    private static void releaseTarget(State state, Target target, Module module) {
        Map<String, Float> old = state.previous.getOrDefault(target, Map.of());
        if (old.isEmpty()) return;
        BlockPos pos = module.parentBlockEntity == null ? target.pos() : module.parentBlockEntity.getBlockPos();
        INVOCATION.set(new Invocation(state.player, pos));
        try {
            ControlAdapters.apply(module, state.player, Map.of(), old, false);
        } finally {
            INVOCATION.remove();
        }
    }

    private static Map<Target, Map<String, Float>> freeze(Map<Target, Map<String, Float>> source) {
        Map<Target, Map<String, Float>> result = new HashMap<>();
        source.forEach((target, values) -> result.put(target, Map.copyOf(values)));
        return Map.copyOf(result);
    }

    /** Only the currently validated adapter invocation may extend a module's local reach check. */
    public static boolean authorizesInvocation(Player player, BlockPos pos) {
        Invocation invocation = INVOCATION.get();
        return invocation != null && invocation.player == player && invocation.pos.equals(pos);
    }

    /**
     * Called immediately before Sable moves blocks into a new plot. Release
     * active momentary/axis controls while the old block entities are still
     * authoritative, so pressed state is not copied into the assembled body.
     */
    public static void beforeAssembly(ServerLevel level, Iterable<BlockPos> movedBlocks) {
        if (level == null || movedBlocks == null) return;
        Set<BlockPos> moved = new HashSet<>();
        for (BlockPos pos : movedBlocks) if (pos != null) moved.add(pos.immutable());
        if (moved.isEmpty()) return;
        for (State state : new ArrayList<>(SESSIONS.values())) {
            if (state.level != level) continue;
            for (Target target : new HashSet<>(state.modules.keySet())) {
                if (!moved.contains(target.pos())) continue;
                Module module = state.modules.remove(target);
                if (module != null) releaseTarget(state, target, module);
                state.previous.remove(target);
            }
        }
    }

    private static void stop(ServerPlayer player, boolean notify) {
        State old = SESSIONS.remove(player.getUUID());
        if (old == null) return;
        try {
            apply(old, true, false);
        } catch (RuntimeException failure) {
            LogUtils.getLogger().warn("Could not release a panel control session", failure);
        }
        if (notify && player.connection.isAcceptingMessages()) {
            PacketDistributor.sendToPlayer(player, new ControlPackets.Session(false));
            player.displayClientMessage(Component.translatable("controls.reverser_addon.inactive"), true);
        }
    }

    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) stop(player, false);
    }

    public static void serverStopped(ServerStoppedEvent event) { SESSIONS.clear(); }
}

