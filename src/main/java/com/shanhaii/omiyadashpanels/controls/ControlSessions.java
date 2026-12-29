package com.shanhaii.omiyadashpanels.controls;

import com.mojang.logging.LogUtils;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.traction.*;
import com.shanhaii.omiyadashpanels.instrument.Fitted;
import com.shanhaii.omiyadashpanels.instrument.Instrument;
import com.shanhaii.omiyadashpanels.instrument.WorkshopNetwork;
import java.util.Collections;
import com.shanhaii.omiyadashpanels.cab.*;
import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlock;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import com.shanhaii.omiyadashpanels.operations.AutomaticDriving;
import java.util.UUID;

/** Server-owned sessions; a body may have one keyboard/controller operator at a time. */
public final class ControlSessions {
    private static final Map<UUID, State> SESSIONS = new HashMap<>();
    private static final Map<UUID, BlockPos> SUPPRESSED_SEATS = new HashMap<>();
    private static final ThreadLocal<Invocation> INVOCATION = new ThreadLocal<>();
    private static final int TIMEOUT = 40;
    /** Server-side repeat cadence: 10 steps per second at the normal 20 TPS. */
    private static final int REPEAT_INTERVAL_TICKS = 2;
    private record Target(BlockPos pos, String module) {}
    private record Invocation(ServerPlayer player, BlockPos pos) {}

    private static final class State {
        final ServerPlayer player;
        final UUID nonce = UUID.randomUUID();
        int end = 1;
        int seatIndex;
        int doorSides;
        boolean dualSeat;
        boolean fireman() { return end == 3; }
        boolean crew() { return end == 2 || fireman(); }
        boolean allowsInput(Module module) {
            if (fireman()) return SteamDrive.firemanControl(module) && !desk.automatic();
            return end != 2 || doorAllowed(this, module);
        }
        long topology = 1, sequence;
        Set<UUID> bodies = Set.of();
        Set<String> wires = Set.of();
        TrainControlModule desk;
        ControlPackets.Ticket ticket() {
            return new ControlPackets.Ticket(body, end, nonce, topology);
        }
        ControlPackets.Session packet() {
            return new ControlPackets.Session(true, anchor, cab != null, ticket());
        }
        final ServerLevel level;
        final BlockPos anchor;
        final UUID body;
        /** The console-facing direction chosen by the Shift+right-click target. */
        final Direction facing;
        CabBindings.Cab cab;
        CabPackets.Data lastHud;
        CabPackets.ParkingOptions lastOptions;
        final Map<CabBindings.Panel, List<HudModule>> hudModules = new HashMap<>();
        int hudPackets;
        boolean hudDirty;
        final Map<Target, Map<String, Float>> previous = new HashMap<>();
        final Map<Target, Module> modules = new HashMap<>();
        final Deque<FrameState> frames = new ArrayDeque<>();
        Set<Integer> keys = Set.of();
        Map<Target, Map<String, Float>> hardware = Map.of();
        long lastFrame;
        int ticks;
        int repeatTicks;
        State(ServerPlayer player, BlockPos anchor, UUID body, Direction facing) {
            this.player = player;
            this.level = player.serverLevel();
            this.anchor = anchor.immutable();
            this.body = body;
            this.facing = facing;
            this.lastFrame = level.getGameTime();
        }
    }

    private record FrameState(Set<Integer> keys, Map<Target, Map<String, Float>> hardware) {}

    private ControlSessions() {}

    public static void select(ServerPlayer player, BlockPos pos) {
        if (!CabConfig.LEGACY_SHIFT_CONTROL.get()) return;
        if (CabBindings.occupiedSeat(player) != null || crewAnchor(player) != null) return;
        if (!player.isAlive() || player.isSpectator() || !player.isShiftKeyDown()
                || !player.getMainHandItem().isEmpty()
                || !SableDashpanelsAccess.isWithinInteractionRange(player, pos)
                || !(SableDashpanelsAccess.findBlockEntity(player.level(), pos) instanceof AbstractPanelBlockEntity targetPanel)
                || targetPanel.isRemoved()) return;
        Direction facing = facingOf(targetPanel);
        if (facing == null) return;
        ServerSubLevel body = bodyAt(player.serverLevel(), pos);
        if (body == null) return;
        if (CabBindings.get(player.serverLevel()).all().stream().anyMatch(c -> bodyAt(player.serverLevel(), c.seat) == body)) return;
        State current = SESSIONS.get(player.getUUID());
        if (current != null && current.level == player.serverLevel() && current.body.equals(body.getUniqueId())
                && current.anchor.equals(pos) && current.facing == facing && valid(current)) return;
        for (State other : new ArrayList<>(SESSIONS.values())) {
            if (!valid(other)) {
                stop(other.player, false);
                continue;
            }
            if (!other.crew() && other.player != player && other.level == player.serverLevel() && other.body.equals(body.getUniqueId())) {
                player.displayClientMessage(Component.translatable("controls.reverser_addon.busy"), true);
                return;
            }
        }
        stop(player, false);
        State state = new State(player, pos, body.getUniqueId(), facing);
        state.end=0;
        if (!claim(state)) return;
        SESSIONS.put(player.getUUID(), state);
        PacketDistributor.sendToPlayer(player, state.packet());
        player.displayClientMessage(Component.translatable("controls.reverser_addon.active"), true);
    }

    public static ControlPackets.Session session(ServerPlayer player) {
        State state = SESSIONS.get(player.getUUID());
        return state != null && state.player == player && valid(state) ? state.packet() : null;
    }

    // Steam levers can move by less than one analog output detent.
    public static Object operationValue(Module module) {
        if (module instanceof com.shanhaii.omiyadashpanels.instrument.Instruments.Control custom && custom.lever())
            return custom.instrument().values[0];
        return com.shanhaii.dashpanels.reverser.content.CouplingControls.read(module);
    }

    public static void mouseFeedback(ServerPlayer player, Module module, Object before) {
        if (before == null || before.equals(operationValue(module))) return;
        var state = SESSIONS.get(player.getUUID());
        feedback(player, module, state == null ? null : state.ticket());
    }

    private static void feedback(ServerPlayer player, Module module, ControlPackets.Ticket ticket) {
        var state = CabTelemetry.operation(module);
        if (state != null) PacketDistributor.sendToPlayer(player,
                new ControlPackets.Feedback(ticket, CabTelemetry.displayName(module), state));
    }

    public static boolean canOperate(ServerPlayer player, Module module) {
        if (module == null || module.parentBlockEntity == null) return false;
        var level = player.serverLevel();
        var body = bodyAt(level,module.getParentPos());
        if (body == null) return true;
        var current = SESSIONS.get(player.getUUID());
        if (current != null && current.player == player && current.body.equals(body.getUniqueId())
                && valid(current) && allowsPanel(current,module.parentBlockEntity)) {
            if (com.shanhaii.omiyadashpanels.instrument.CombinedHandle.matches(module)
                    && current.desk != null && current.desk.automatic()) return false;
            return current.allowsInput(module);
        }
        if (current != null && current.fireman()) return false;
        // SteamDrive verifies the operator of each auxiliary against the real fireman's seat.
        if (module instanceof com.shanhaii.omiyadashpanels.instrument.Instruments.Control ctl
                && !ctl.instrument().definition.channels.isEmpty()
                && ctl.instrument().definition.channels.getFirst().name.startsWith("STEAM_")) return true;
        for (var cab : CabBindings.get(level).all()) {
            if (body.getUniqueId().equals(cab.body) && cab.panels.stream().anyMatch(p -> p.pos().equals(module.getParentPos())))
                return false;
        }
        return true;
    }

    public static long topology(TrainControlModule controller) {
        for (var state : SESSIONS.values())
            if (state.desk == controller && !state.crew()) return state.topology;
        return 0;
    }

    public static int activeEnd(TrainControlModule controller) {
        for (State state : SESSIONS.values())
            if (!state.crew() && state.desk == controller && valid(state)) return state.end;
        return 0;
    }

    public static boolean receiveNetwork(ServerPlayer player, ControlPackets.Frame frame) {
        State state = SESSIONS.get(player.getUUID());
        if (state == null || state.player != player || frame == null || !valid(state)
                || !state.ticket().equals(frame.ticket()) || frame.sequence() <= state.sequence) return false;
        state.sequence = frame.sequence();
        receive(player, frame);
        return true;
    }

    public static void receive(ServerPlayer player, ControlPackets.Frame frame) {
        State state = SESSIONS.get(player.getUUID());
        if (state == null || state.player != player || frame == null) return;
        if (frame.keys() == null || frame.inputs() == null) {
            stop(player, true);
            return;
        }
        if (frame.exit() || !valid(state)) {
            if (frame.exit() && state.cab != null) SUPPRESSED_SEATS.put(player.getUUID(), state.cab.seat);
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
            if (!(SableDashpanelsAccess.findBlockEntity(state.level, input.pos()) instanceof AbstractPanelBlockEntity panel)
                    || panel.isRemoved() || !allowsPanel(state, panel)) continue;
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
        // The topology is sampled on the main thread before consuming any pending input.
        for (State state : new ArrayList<>(SESSIONS.values())) {
            if (!valid(state)) { stop(state.player, true); continue; }
            if (refreshTopology(state)) {
                apply(state,true,false);
                state.keys = Set.of();
                state.hardware = Map.of();
                state.frames.clear();
                state.sequence = 0;
                state.topology++;
                state.lastFrame = state.level.getGameTime();
                PacketDistributor.sendToPlayer(state.player,state.packet());
            }
        }
        var owners = new ArrayList<>(SESSIONS.values());
        for (State a : owners) for (State b : owners) {
            if (a == b || a.crew() || b.crew() || a.level != b.level || Collections.disjoint(a.bodies,b.bodies)) continue;
            for (var conflict : List.of(a,b)) {
                if (conflict.cab != null) SUPPRESSED_SEATS.put(conflict.player.getUUID(),conflict.cab.seat);
                stop(conflict.player,true);
            }
        }
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) pollSeat(player);
        for (State state : new ArrayList<>(SESSIONS.values())) {
            if (!valid(state) || state.level.getGameTime() - state.lastFrame > TIMEOUT) {
                if (state.cab != null && state.level.getGameTime() - state.lastFrame > TIMEOUT)
                    SUPPRESSED_SEATS.put(state.player.getUUID(), state.cab.seat);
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
                if (state.cab != null && (state.hudDirty || state.ticks % 2 == 0)) sendCab(state);
                if (state.cab != null && !state.fireman() && state.ticks % 2 == 0)
                    com.shanhaii.dashpanels.reverser.content.TrainControlMonitor.sendCabDynamics(state.player, state.cab, state.level);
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
                    && (!state.fireman() || state.desk.steam.assistant(state.player, bodyAt(state.level, state.anchor))
                        && state.desk.parentBlockEntity != null && !state.desk.parentBlockEntity.isRemoved()
                        && state.desk.parentBlockEntity.getModule(state.desk.getName()) == state.desk)
                    && (state.cab == null || state.seatIndex == seatIndex(state.player))
                    && (state.cab == null ? SableDashpanelsAccess.isWithinInteractionRange(state.player, state.anchor)
                        : state.cab.seat.equals(state.crew() ? crewAnchor(state.player) : CabBindings.occupiedSeat(state.player))
                        && CabBindings.get(state.level).at(state.cab.seat,state.cab.seatIndex) == state.cab
                        && sameBody(state, state.cab.seat))
                    && SableDashpanelsAccess.findBlockEntity(state.level, state.anchor) instanceof AbstractPanelBlockEntity panel
                    && !panel.isRemoved() && allowsPanel(state, panel)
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
                if (entity instanceof AbstractPanelBlockEntity panel && !panel.isRemoved()
                        && allowsPanel(state, panel)) result.add(panel);
            }
        }
        return result;
    }

    private static boolean allowsPanel(State state, AbstractPanelBlockEntity panel) {
        return state.cab == null ? facingOf(panel) == state.facing
                : state.cab.panels.stream().anyMatch(p -> p.pos().equals(panel.getBlockPos()));
    }

    public static BlockPos crewAnchor(ServerPlayer player) {
        var seat = player.getVehicle();
        if (seatIndex(player) <= 0 || seat == null || !seat.getClass().getName().equals(
                "moe.plushie.armourers_workshop.core.entity.SeatEntity")) return null;
        try {
            return (BlockPos)seat.getClass().getMethod("getBlockPos").invoke(seat);
        } catch (ReflectiveOperationException ignored) { return null; }
    }

    private static boolean doorAllowed(State state, Module module) {
        var handle = DoorControls.handle(module);
        if (handle == null) return false;
        int bit = switch (handle) {
            case LEFT_OPEN, LEFT_CLOSE -> 1;
            case RIGHT_OPEN, RIGHT_CLOSE -> 2;
        };
        return (state.doorSides & bit) != 0;
    }

    private static int seatIndex(ServerPlayer player) {
        var seat = player.getVehicle();
        return seat == null ? 0 : seat.getPersistentData().getInt("OmiyaSeatIndex");
    }

    private static boolean refreshTopology(State state) {
        var body = bodyAt(state.level,state.anchor);
        if (body == null) return false;
        var members = new HashSet<UUID>();
        members.add(state.body);
        for (var car : TrainDynamicsSampler.connectedBodies(state.level,body)) members.add(car.getUniqueId());
        var wires = state.desk == null ? Set.<String>of() : state.desk.trainlineCars;
        for (String key : wires) if (key.startsWith("body:")) {
            try { members.add(UUID.fromString(key.substring(5))); }
            catch (IllegalArgumentException ignored) { /* legacy non-UUID key */ }
        }
        boolean changed = !members.equals(state.bodies) || !wires.equals(state.wires);
        state.bodies = members;
        state.wires = Set.copyOf(wires);
        return changed;
    }

    private static boolean claim(State state) {
        refreshTopology(state);
        for (var other : SESSIONS.values()) {
            if (state.crew() || other.crew() || other.player == state.player || other.level != state.level || !valid(other)) continue;
            if (!Collections.disjoint(state.bodies,other.bodies)) {
                if (state.level.getGameTime()%20 == 0)
                    state.player.displayClientMessage(Component.literal("编组驾驶席已占用"),true);
                return false;
            }
        }
        return true;
    }

    // Waiting for models never grants authority or reserves the consist. Re-check both
    // the physical seat and the currently installed versions before granting a session.
    private record PendingCab(ServerPlayer player, UUID mount, UUID cab, int seatIndex, int end,
                              ControlPackets.CabResources offer, long sentAt) {
        boolean matches(ServerPlayer rider, CabBindings.Cab binding, UUID body) {
            var vehicle = rider.getVehicle();
            return player == rider && vehicle != null && mount.equals(vehicle.getUUID())
                    && seatIndex == ControlSessions.seatIndex(rider) && cab.equals(binding.id)
                    && offer.body().equals(body) && offer.seat().equals(binding.seat);
        }
    }
    private static final Map<UUID, PendingCab> WAITING = new HashMap<>();

    static boolean resourcesReady(ServerPlayer player, ControlPackets.CabReady packet) {
        var pending = WAITING.get(player.getUUID());
        if (pending == null || pending.player != player || !pending.offer.body().equals(packet.body())
                || !pending.offer.request().equals(packet.request())) return false;
        return pollCab(player, pending);
    }

    private static boolean readyForCab(State state, List<AbstractPanelBlockEntity> bound, PendingCab receipt) {
        var required = new java.util.TreeSet<String>();
        boolean missing = false;
        for (var panel : bound) {
            for (var module : panel.getModules().values()) {
                if (!(module instanceof Fitted fitted)) continue;
                var data = fitted.instrument();
                if (data.hash.isEmpty() || data.definition.template == Instrument.Template.DECORATION) continue;
                if (WorkshopNetwork.find(data.hash) != null) required.add(data.hash);
                else missing = true;
            }
        }
        var player = state.player;
        var id = player.getUUID();
        var versions = List.copyOf(required);
        var pending = WAITING.get(id);
        if (!versions.isEmpty()) {
            boolean same = pending != null && pending.matches(player, state.cab, state.body)
                    && pending.end == state.end && pending.offer.hashes().equals(versions);
            if (!same || pending != receipt) {
                long tick = state.level.getGameTime();
                if (!same || tick - pending.sentAt >= 60) {
                    var offer = same ? pending.offer : new ControlPackets.CabResources(
                            state.body, state.cab.seat, UUID.randomUUID(), versions);
                    WAITING.put(id, new PendingCab(player, player.getVehicle().getUUID(), state.cab.id,
                            state.seatIndex, state.end, offer, tick));
                    PacketDistributor.sendToPlayer(player, offer);
                }
                return false;
            }
        }
        WAITING.remove(id);
        if (missing) player.displayClientMessage(Component.literal("部分仪表未入库，已保留驾驶 HUD"), true);
        return true;
    }

    /** Called from the server tick; exposed for integration tests using real seat entities. */
    public static void pollSeat(ServerPlayer player) {
        pollCab(player, null);
    }

    private static boolean pollCab(ServerPlayer player, PendingCab receipt) {
        BlockPos seat = CabBindings.occupiedSeat(player);
        boolean crewSeat = seat == null;
        if (crewSeat) seat = crewAnchor(player);
        UUID id = player.getUUID();
        if (crewSeat || seat == null || !player.isAlive() || player.isSpectator()) WAITING.remove(id);
        State current = SESSIONS.get(id);
        if (current != null && current.cab != null) {
            if (current.cab.seat.equals(seat) && valid(current)) return false;
            stop(player, true);
        }
        if (seat == null) { SUPPRESSED_SEATS.remove(id); return false; }
        if (seat.equals(SUPPRESSED_SEATS.get(id)) || !player.isAlive() || player.isSpectator()) return false;
        SUPPRESSED_SEATS.remove(id);
        var cab = CabBindings.get(player.serverLevel()).at(seat,seatIndex(player));
        if (cab == null || cab.panels.isEmpty()) return false;
        ServerSubLevel body = bodyAt(player.serverLevel(), seat); if (body == null) return false;

        var pending = WAITING.get(id);
        if (receipt != null && (pending != receipt || !receipt.matches(player, cab, body.getUniqueId()))) return false;
        if (pending != null && receipt == null && pending.matches(player, cab, body.getUniqueId())
                && player.serverLevel().getGameTime() - pending.sentAt < 60) return false;
        AbstractPanelBlockEntity panel = null;
        for (var ref : cab.panels) if (bodyAt(player.serverLevel(), ref.pos()) == body
                && SableDashpanelsAccess.findBlockEntity(player.level(), ref.pos()) instanceof AbstractPanelBlockEntity p
                && !p.isRemoved()) { panel = p; break; }
        if (panel == null) return false;
        stop(player, false);
        State state = new State(player, panel.getBlockPos(), body.getUniqueId(), facingOf(panel)); state.cab = cab;
        state.seatIndex = seatIndex(player);
        if (state.seatIndex > 0 && state.level.getBlockEntity(seat) != null) {
            var mounts = state.level.getBlockEntity(seat).saveWithFullMetadata(state.level.registryAccess()).getCompound("OmiyaAssemblyMounts");
            if (crewSeat && state.seatIndex == mounts.getInt("ConductorSeat")) {
                state.end = 2;
                state.doorSides = mounts.contains("ConductorSides") ? mounts.getInt("ConductorSides") & 3 : 3;
            } else if (!crewSeat && cab.seatIndex==0) {
                state.dualSeat = mounts.getInt("RearDriverSeat") > 0 && mounts.getInt("DriverSeat") > 0;
                state.end = mounts.getInt("RearDriverSeat") == state.seatIndex ? -1 : 1;
            }
        }
        var boundPanels = panels(state);
        for (var bound : boundPanels) for (var module : bound.getModules().values())
            if (module instanceof TrainControlModule controller) state.desk = controller;
        if (crewSeat && !state.crew()) {
            if (state.desk == null || !state.desk.traction().steam() || !state.desk.traction().full()
                    || !state.desk.steam.assistant(player, body)) return false;
            state.end = 3;
        }
        if (!claim(state)) return false;
        if (!state.crew() && !readyForCab(state, boundPanels, receipt)) return false;
        if (!state.crew() && state.desk != null) {
            var desk = state.desk;
            if (desk.rearActive != (state.end < 0)) {
                if (desk.automatic() || body.latestLinearVelocity.length() > .05
                        || !desk.driverReleased && PhysicalTraction.pressures(body).bc() < 10) {
                    if (state.level.getGameTime()%20 == 0)
                        player.displayClientMessage(Component.literal("换端需停稳、关自动并保持制动"),true);
                    return false;
                }
                desk.rearActive = state.end < 0;
                cab.drivingEnd(desk.rearActive);
                desk.observedSignal = null;
                CouplingPanels.sync(desk);
            }
            desk.dualSeat = state.dualSeat;
            desk.driverReleased=false;
        }
        SESSIONS.put(player.getUUID(), state);
        PacketDistributor.sendToPlayer(player, state.packet()); sendCab(state);
        return true;
    }

    public static boolean isActiveSource(Module module) {
        if(AutomaticDriving.owns(module))return true;
        if (!(com.shanhaii.dashpanels.reverser.content.CouplingPanels.root(module) instanceof ServerLevel level)) return true;
        var body = bodyAt(level, module.getParentPos()); if (body == null) return true;
        for (State state : SESSIONS.values()) if (!state.crew() && state.level == level && state.body.equals(body.getUniqueId()) && valid(state))
            return allowsPanel(state, module.parentBlockEntity);
        // A configured vehicle has no active driving end while nobody owns its seat.
        return CabBindings.get(level).all().stream().noneMatch(c -> bodyAt(level, c.seat) == body);
    }

    private record HudModule(Module module, String name, UUID id, String key, String legacy) {
        static UUID identity(Module module) {
            return ((com.shanhaii.dashpanels.reverser.content.ModuleIdentity) module).moduleId();
        }
    }

    private static List<HudModule> hudModules(State state, CabBindings.Panel ref, AbstractPanelBlockEntity panel) {
        var modules = panel.getModules();
        var cached = state.hudModules.get(ref);
        if (cached != null && cached.size() == modules.size()) {
            boolean valid = true;
            for (var entry : cached) {
                // ModuleMap.get performs channel resolution and scans every I/O module.
                if (modules.normalGet(entry.name) != entry.module || !entry.name.equals(entry.module.getName())
                        || !entry.id.equals(HudModule.identity(entry.module))) {
                    valid = false;
                    break;
                }
            }
            if (valid) return cached;
        }
        var sorted = new ArrayList<HudModule>(modules.size());
        for (var module : modules.values()) {
            UUID id = HudModule.identity(module);
            sorted.add(new HudModule(module, module.getName(), id, ref.id() + "/" + id, ref.id() + "/" + module.getName()));
        }
        sorted.sort(java.util.Comparator.comparing(HudModule::name));
        state.hudModules.put(ref, sorted);
        return sorted;
    }

    private static List<CabTelemetry.Row> cabRows(State state) {
        List<CabTelemetry.Row> rows = new ArrayList<>();
        if (state.fireman()) CabTelemetry.firemanReadings(state.desk.steam, rows);
        com.shanhaii.dashpanels.reverser.content.DoorFeedback doors = null;
        state.hudModules.keySet().retainAll(state.cab.panels);
        panels: for (var ref : state.cab.panels) {
            if (!sameBody(state, ref.pos()) || !(SableDashpanelsAccess.findBlockEntity(state.level, ref.pos()) instanceof AbstractPanelBlockEntity panel)) continue;
            for (var entry : hudModules(state, ref, panel)) {
                if (rows.size() >= CabBindings.MAX_WIDGETS - 7) break panels;
                Module module = entry.module;
                if (state.fireman()) {
                    if (SteamDrive.firemanControl(module)) {
                        var row = CabTelemetry.sample(entry.key, module);
                        if (state.desk.automatic() || TrainControlNetwork.locked(module)) {
                            String lock = CabOutputAuthority.access(module) == CabOutputAuthority.Access.STANDBY
                                    ? "standby/" : "locked/";
                            row = new CabTelemetry.Row(lock + entry.key, row.name(), row.state(),
                                    row.readings(), row.appearance(), "", Map.of(), null);
                        }
                        rows.add(row);
                    }
                    continue;
                }
                if (!state.allowsInput(module)) continue;
                String key = entry.key;
                String legacy = entry.legacy;
                if(state.cab.layout.containsKey(legacy)) {
                    state.cab.layout.putIfAbsent(key,state.cab.layout.remove(legacy));CabBindings.get(state.level).setDirty();
                }
                for(var layout:state.cab.personalLayouts.values())if(layout.containsKey(legacy))layout.putIfAbsent(key,layout.remove(legacy));
                try {
                    Double physicalSpeed=null;
                    if(module instanceof com.shanhaii.dashpanels.reverser.content.SpeedometerModule){
                        var body=bodyAt(state.level,module.getParentPos());
                        if(body!=null&&state.body.equals(body.getUniqueId())) try {
                            physicalSpeed=Math.abs(dev.ryanhcode.sable.Sable.HELPER
                                    .getVelocity(state.level,body,module.getParentPos().getCenter()).length()*3.6);
                        } catch (RuntimeException | LinkageError unavailable) {
                            physicalSpeed=null;
                        }
                    }
                    if (module instanceof com.shanhaii.dashpanels.reverser.content.TrainControlModule desk)
                        doors = desk.doors;
                    rows.add(CabTelemetry.sample(key,module,physicalSpeed));
                }
                catch (RuntimeException unavailable) {
                    rows.add(new CabTelemetry.Row(key, CabTelemetry.displayName(module), Component.literal("—"), List.of()));
                }
            }
        }
        if (state.fireman()) return rows;
        if (doors != null) {
            for (int i = 0; i < rows.size(); i++) {
                var row = rows.get(i);
                if (!row.keyHints().containsKey("close")) continue;
                var label = doors.label(row.name().startsWith("左"));
                rows.set(i,new CabTelemetry.Row(row.key(),row.name(),Component.literal(label),row.readings(),
                        row.appearance(),row.imageUrl(),row.keyHints(),row.display()));
            }
        }
        var navigation = com.shanhaii.omiyadashpanels.operations.CabNavigation.rows(state.level,state.cab);
        int navigationRoom = Math.max(0, CabBindings.MAX_WIDGETS - rows.size() - 1);
        if (navigationRoom > 0) rows.addAll(navigation.subList(0, Math.min(navigationRoom, navigation.size())));
        rows.add(new CabTelemetry.Row("system/train_dynamics","全列纵向调试",
                Component.literal("时间轴 · 牵引 / 阻力 / 制动 / 速度"),List.of()));
        return rows;
    }
    private static void sendCab(State state) {
        var packet = state.fireman()
                ? new CabPackets.Data(state.cab.id, cabRows(state), Map.of(), Map.of(), 0, false)
                : new CabPackets.Data(state.cab.id, cabRows(state), state.cab.layoutFor(state.player.getUUID()),
                        Map.copyOf(state.cab.layout), state.cab.layoutRevision, state.cab.canEditShared(state.player));
        boolean full = state.lastHud == null || ++state.hudPackets % 8 == 0;
        if (full) PacketDistributor.sendToPlayer(state.player, packet);
        else PacketDistributor.sendToPlayer(state.player,CabPackets.Delta.between(state.lastHud,packet));
        state.hudDirty = false;
        state.lastHud=packet;
        if (state.fireman()) return;
        var options = com.shanhaii.omiyadashpanels.operations.CabNavigation.options(state.level, state.cab.id);
        if (full || !options.equals(state.lastOptions)) PacketDistributor.sendToPlayer(state.player, options);
        state.lastOptions = options;
    }
    public static void selectService(ServerPlayer player,CabPackets.SelectService packet){
        var state=SESSIONS.get(player.getUUID());
        if(state==null||state.crew()||state.cab==null||!state.cab.id.equals(packet.cab())||!valid(state))return;
        com.shanhaii.omiyadashpanels.operations.CabNavigation.selectService(state.level,state.cab,packet.service());
        sendCab(state);
    }
    public static void selectParking(ServerPlayer player,CabPackets.SelectParking packet){
        var state=SESSIONS.get(player.getUUID());
        if(state==null||state.crew()||state.cab==null||!state.cab.id.equals(packet.cab())||!valid(state))return;
        cabRows(state); // Revalidate the current path before accepting a client-selected marker.
        if(com.shanhaii.omiyadashpanels.operations.CabNavigation.choose(state.level,state.cab.id,packet.marker()))sendCab(state);
    }
    public static void saveLayout(ServerPlayer player, CabPackets.Layout packet) {
        State state = SESSIONS.get(player.getUUID());
        if (state == null || state.crew() || state.cab == null || !state.cab.id.equals(packet.cab()) || !valid(state) || !player.mayBuild()) return;
        Set<String> live=new HashSet<>();cabRows(state).forEach(row->live.add(row.key()));
        Set<String> allowed = new HashSet<>(state.cab.layout.keySet());allowed.addAll(state.cab.personalLayouts.getOrDefault(player.getUUID(),Map.of()).keySet());allowed.addAll(live);
        if(packet.shared() && (!state.cab.canEditShared(player)||packet.expectedRevision()!=state.cab.layoutRevision)) {sendCab(state);return;}
        var layout=new LinkedHashMap<String,CabBindings.Widget>();packet.widgets().forEach((k,v)->{if(allowed.contains(k))layout.put(k,v);});
        state.cab.replaceLayout(player.getUUID(),layout,packet.shared(),live);
        CabBindings.get(state.level).setDirty(); sendCab(state);
    }

    private static Direction facingOf(AbstractPanelBlockEntity panel) {
        // Compare block directions in the same Sable plot: world yaw changes
        // while the train turns, but the selected cab and its peers stay aligned.
        return panel.getBlockState().hasProperty(AbstractPanelBlock.FACING)
                ? panel.getBlockState().getValue(AbstractPanelBlock.FACING) : null;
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
                if (!state.allowsInput(module)) continue;
                if (TrainControlNetwork.locked(module)) continue;
                Target target = new Target(panel.getBlockPos(), module.getName());
                seen.add(target);
                state.modules.put(target, module);
                Map<String, Float> previous = state.previous.getOrDefault(target, Map.of());
                if (previous.isEmpty() && state.keys.isEmpty() && state.hardware.isEmpty()) continue;
                Map<String, Float> values = new LinkedHashMap<>();
                if (module instanceof ModuleBindings bindings) {
                    for (var binding : bindings.controls$bindings().entrySet()) {
                        if (state.keys.contains(binding.getValue().effective(module, binding.getKey()))) values.put(binding.getKey(), 1F);
                    }
                    Map<String, Float> hardware = state.hardware.getOrDefault(target, Map.of());
                    List<String> actions = hardware.isEmpty() ? List.of() : ControlAdapters.actions(module);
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
                    Object before = operationValue(module);
                    if (state.desk != null && state.desk.automatic() && !values.isEmpty()
                            && (PhysicalTraction.throttle(module) || module instanceof ReverserControllerModule
                            || module instanceof KeyedReverserModule)) continue;
                    if (state.desk != null && state.desk.confirmDirection && !values.isEmpty()) {
                        if (PhysicalTraction.throttle(module) && !values.containsKey("decrease")) continue;
                        if ((module instanceof ReverserControllerModule || module instanceof KeyedReverserModule)
                                && !repeat && previous.isEmpty()
                                && TrainControlNetwork.view(state.level,state.desk).controllable().stream()
                                    .filter(PhysicalTraction::throttle).allMatch(m->PhysicalTraction.request(m)==0))
                            state.desk.confirmDirection = false;
                    }
                    ControlAdapters.apply(module, state.player, values, previous, repeat);
                    if (!java.util.Objects.equals(before, operationValue(module))) {
                        state.hudDirty = true;
                        if (!values.isEmpty()) feedback(state.player, module, state.ticket());
                    }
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

    /** GUI polling remains authorized only while the same validated seat session owns this panel. */
    public static boolean authorizesPanel(ServerPlayer player, Module module) {
        State state=SESSIONS.get(player.getUUID());
        return state!=null && !state.crew() && state.player==player && state.cab!=null && module.parentBlockEntity!=null && valid(state)
                && sameBody(state,module.getParentPos()) && allowsPanel(state,module.parentBlockEntity);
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
        State old = SESSIONS.get(player.getUUID());
        if (old == null || old.player != player) return;
        SESSIONS.remove(player.getUUID());
        if (!old.crew() && old.desk != null) {
            var desk = old.desk;
            desk.audio.reset();
            // End only the human input lease. The physical AUTO_MODE selector
            // belongs to the train, including before Signals binds the next run.
            desk.driverReleased = true;
            for (var panel : panels(old)) for (var module : panel.getModules().values()) {
                if (PhysicalTraction.throttle(module)
                        && (desk.traction().full() || !AutomaticDriving.owns(module))) {
                    CouplingControls.release(module);
                }
            }
        }
        try {
            apply(old, true, false);
        } catch (RuntimeException failure) {
            LogUtils.getLogger().warn("Could not release a panel control session", failure);
        }
        if (notify && player.connection.isAcceptingMessages()) {
            PacketDistributor.sendToPlayer(player, new ControlPackets.Session(false));
            if (!old.fireman()) player.displayClientMessage(Component.translatable("controls.reverser_addon.inactive"), true);
        }
    }

    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        WAITING.remove(event.getEntity().getUUID());
        SeatBindingCableItem.forget(event.getEntity().getUUID());
        if (event.getEntity() instanceof ServerPlayer player) { stop(player, false); SUPPRESSED_SEATS.remove(player.getUUID()); }
    }

    public static void serverStopped(ServerStoppedEvent event) { SESSIONS.clear(); WAITING.clear(); SUPPRESSED_SEATS.clear(); SeatBindingCableItem.clear(); }
}

