package cn.wanggong.railbrakes;

import cn.wanggong.railbrakes.block.AirBrakeBlock;
import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import cn.wanggong.railbrakes.EndOfTrainNetwork;
import cn.wanggong.railbrakes.blockentity.LocomotiveAirBlockEntity;
import cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity;
import cn.wanggong.railbrakes.compat.DriveBySableRedstone;
import cn.wanggong.railbrakes.registry.ModBlocks;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.OptionalInt;

/**
 * Server-side pressure network. Nodes are kept by identity so they remain addressable
 * while Sable moves their containing sub-level. Port matching is done in logical world
 * space, which is what lets two vehicle sub-levels share a BP connection.
 */
public final class AirBrakeNetwork {
    // Earlier tuning was already at half speed. A further fourfold reduction gives 1/8 of the original rates.
    private static final double PRESSURE_RATE_SCALE = 0.125;
    private static final double OPEN_VALVE_LEAK_RATE = 240.0 * PRESSURE_RATE_SCALE;
    private static final double MIN_LEAK_PRESSURE = 0.5;
    private static final Object LOCK = new Object();
    private static final Set<AirBrakeBlockEntity> NODES =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private static long lastGameTime = Long.MIN_VALUE;

    private AirBrakeNetwork() { }

    public static void register(final AirBrakeBlockEntity node) {
        synchronized (LOCK) {
            if (NODES.contains(node)) return;
            NODES.removeIf(old -> old != node && old.getLevel() == node.getLevel() && old.getBlockPos().equals(node.getBlockPos()));
            NODES.add(node);
        }
    }

    public static void unregister(final AirBrakeBlockEntity node) {
        synchronized (LOCK) {
            NODES.remove(node);
        }
    }

    private static List<AirBrakeBlockEntity> snapshotNodes() {
        synchronized (LOCK) {
            return List.copyOf(NODES);
        }
    }

    /** Finds the closest air node mounted on the same Sable physical body as a pressure reader. */
    public static AirBrakeBlockEntity findAirInSamePhysicalBody(final PneumaticEndpointBlockEntity endpoint) {
        return endpoint.getLevel() == null ? null
                : findAirInSamePhysicalBody(endpoint.getLevel(), endpoint.getBlockPos());
    }

    public static AirBrakeBlockEntity findAirInSamePhysicalBody(final Level endpointLevel, final BlockPos pos) {
        if (endpointLevel == null) return null;
        final SubLevel body = Sable.HELPER.getContaining(endpointLevel, pos);
        AirBrakeBlockEntity nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (final AirBrakeBlockEntity node : snapshotNodes()) {
            if (node.isRemoved() || node.getLevel() == null
                    || node.getLevel().isClientSide() != endpointLevel.isClientSide()
                    || !samePhysicalBody(endpointLevel, pos, body, node)) continue;
            final double distance = node.getBlockPos().distSqr(pos);
            if (distance < nearestDistance) {
                nearest = node;
                nearestDistance = distance;
            }
        }
        return nearest;
    }

    /** Copies one locomotive's brake-rate controls across its connected pneumatic consist. */
    public static void synchronizeChargeSpeedSettings(final AirBrakeBlockEntity source) {
        if (source == null || source.getLevel() == null || source.getLevel().isClientSide()) return;
        final Set<AirBrakeBlockEntity> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        final ArrayList<AirBrakeBlockEntity> pending = new ArrayList<>();
        visited.add(source);
        pending.add(source);
        for (int index = 0; index < pending.size(); index++) {
            final AirBrakeBlockEntity current = pending.get(index);
            if (current.isRemoved() || current.getLevel() == null
                    || !sameRootLevel(source, current)) continue;
            current.copyChargeSpeedSettingsFrom(source);
            for (final Direction face : new Direction[]{AirBrakeBlock.getFront(current.getBlockState()),
                    AirBrakeBlock.getBack(current.getBlockState())}) {
                for (final AirBrakeBlockEntity connected : PneumaticLinkManager.findAirEndpoints(current, face)) {
                    if (visited.add(connected)) pending.add(connected);
                }
            }
        }
    }

    /** Hook for Sable's physics tick; normal block-entity ticks use the same guarded entry point. */
    public static void physicsTick(final SubLevelPhysicsSystem physicsSystem, final double timeStep) {
        tick(physicsSystem.getLevel());
    }

    public static void tick(final Level tickingLevel) {
        if (tickingLevel.isClientSide()) return;
        final long gameTime = tickingLevel.getGameTime();
        if (gameTime == lastGameTime) return;
        lastGameTime = gameTime;

        final List<AirBrakeBlockEntity> nodes = new ArrayList<>();
        for (final AirBrakeBlockEntity node : snapshotNodes()) {
            if (!node.isRemoved() && node.getLevel() != null
                    && node.getLevel().isClientSide() == tickingLevel.isClientSide()) nodes.add(node);
        }
        PneumaticLinkManager.breakStretchedLinks(tickingLevel);
        final Set<AirBrakeBlockEntity> valveLeakNodes = findValveLeakNodes(tickingLevel);
        if (nodes.isEmpty()) return;

        final UnionFind groups = new UnionFind(nodes.size());
        final List<Port> ports = new ArrayList<>(nodes.size() * 2);
        final List<Link> links = new ArrayList<>();
        final Map<AirBrakeBlockEntity, Integer> indexes = new IdentityHashMap<>();
        for (int i = 0; i < nodes.size(); i++) {
            final AirBrakeBlockEntity node = nodes.get(i);
            indexes.put(node, i);
            ports.add(createPort(i, node, AirBrakeBlock.getFront(node.getBlockState())));
            ports.add(createPort(i, node, AirBrakeBlock.getBack(node.getBlockState())));
            updateMultiValveInput(node);
        }

        // Front/rear faces are the two physical cable ends. A port pair can belong to
        // different Sable sub-levels; world-space matching is intentional here.
        // A small consist is cheaper to scan directly. Rebuild the grid with the current Sable poses.
        final PortGrid grid = ports.size() > 32 ? new PortGrid(ports.size()) : null;
        if (grid != null) {
            for (int i = 0; i < ports.size(); i++) {
                Vec3 point = ports.get(i).point;
                grid.add(i, point.x, point.z);
            }
        }
        for (int i = 0; i < ports.size(); i++) {
            final Port a = ports.get(i);
            final var nearby = grid == null ? null : grid.following(i, a.point.x, a.point.z);
            int count = nearby == null ? ports.size() - i - 1 : nearby.size();
            for (int j = 0; j < count; j++) {
                final Port b = ports.get(nearby == null ? i + 1 + j : nearby.getInt(j));
                if (a.nodeIndex == b.nodeIndex || a.direction == b.direction) continue;
                if (a.point.distanceToSqr(b.point) > 0.09) continue;
                if (a.normal.dot(b.normal) > -0.5) continue;
                if (!a.node.isPneumaticPortOpen(a.direction) || !b.node.isPneumaticPortOpen(b.direction)) continue;
                if (sameRootLevel(a.node, b.node)) {
                    groups.union(a.nodeIndex, b.nodeIndex);
                    links.add(new Link(a.nodeIndex, b.nodeIndex));
                }
            }
        }

        for (final Port port : ports) {
            for (final AirBrakeBlockEntity endpoint : PneumaticLinkManager.findAirEndpoints(port.node, port.direction)) {
                final Integer linkedIndex = indexes.get(endpoint);
                if (linkedIndex != null && linkedIndex != port.nodeIndex) {
                    groups.union(port.nodeIndex, linkedIndex);
                    links.add(new Link(port.nodeIndex, linkedIndex));
                }
            }
        }

        final Map<Integer, PipeComponent> components = new java.util.HashMap<>();
        for (int i = 0; i < nodes.size(); i++) {
            components.computeIfAbsent(groups.find(i), ignored -> new PipeComponent()).nodes.add(nodes.get(i));
        }
        // All unions have completed. Retain repeated and reverse links in their original flow order.
        for (Link link : links) {
            components.get(groups.find(link.firstIndex)).links.add(link);
        }

        for (final PipeComponent pipe : components.values()) {
            final List<AirBrakeBlockEntity> component = pipe.nodes;
            final List<LeadAudioIntent> audioIntents = simulateCommands(component);
            boolean leaking = containsAny(component, valveLeakNodes);
            if (leaking) applyOpenValveLeak(component);
            boolean train = !leaking && audioIntents.size() == 1 && component.size() > 1
                    && component.stream().allMatch(AirBrakeBlockEntity::manualTrain)
                    && !audioIntents.getFirst().node().isSteppedAutomatic();
            if (train) distributeTrainPipe(component, audioIntents.getFirst().node());
            else if (!pipe.links.isEmpty()) equalize(pipe, nodes);
            boolean charged = !leaking && finishReleaseCharge(component, audioIntents);
            if (train) updateTrainCylinders(component);
            else updateCylinders(component);
            updateLeadPneumaticAudio(audioIntents, charged);
            for (final AirBrakeBlockEntity node : component) {
                if (!leaking) node.refreshSteamBrake(gameTime);
                node.markOutputChangedIfNeeded();
                if (gameTime % 4 == 0) node.sync();
                else node.setChanged();
            }
        }
    }

    /**
     * A BPconnector vents only from its front cock. The rear side identifies the vehicle pipe
     * section which loses pressure; all nodes in its resulting BP component are then exhausted.
     */
    private static Set<AirBrakeBlockEntity> findValveLeakNodes(final Level tickingLevel) {
        final Set<AirBrakeBlockEntity> leakingNodes =
                Collections.newSetFromMap(new IdentityHashMap<>());
        for (final BpConnectorBlockEntity connector : PneumaticLinkManager.getBpConnectors(tickingLevel)) {
            // An open cock with no hose is not by itself an audible leak: a discharged
            // or completely isolated pipe contains no air to exhaust.  Resolve the
            // rear-side graph first and only arm the leak once it has real BP pressure.
            final Set<AirBrakeBlockEntity> rearNodes =
                    Collections.newSetFromMap(new IdentityHashMap<>());
            final Direction rear = AirBrakeBlock.getBack(connector.getBlockState());
            final AirBrakeBlockEntity adjacent = PneumaticLinkManager.findAdjacentAir(connector, rear);
            if (adjacent != null) rearNodes.add(adjacent);
            rearNodes.addAll(PneumaticLinkManager.findAirEndpoints(connector, rear));
            final boolean hasBrakePipeAir = rearNodes.stream()
                    .anyMatch(node -> node.getBpPressure() > MIN_LEAK_PRESSURE);
            final boolean leaking = connector.hasOpenUncoupledValve() && hasBrakePipeAir;
            connector.setValveLeakActive(leaking);
            if (!leaking) continue;

            leakingNodes.addAll(rearNodes);
        }
        leakingNodes.addAll(EndOfTrainNetwork.ventingAirNodes(tickingLevel));
        return leakingNodes;
    }

    private static boolean containsAny(final List<AirBrakeBlockEntity> component,
                                       final Set<AirBrakeBlockEntity> candidates) {
        for (final AirBrakeBlockEntity node : component) {
            if (candidates.contains(node)) return true;
        }
        return false;
    }

    /** An open, uncoupled cock is a rapid atmospheric exhaust, not an implicit pressure sink. */
    private static void applyOpenValveLeak(final List<AirBrakeBlockEntity> component) {
        for (final AirBrakeBlockEntity node : component) {
            final double nextBp = Math.max(0, node.getBpPressure() - OPEN_VALVE_LEAK_RATE);
            node.applyBaseState(node.getMrPressure(), nextBp, node.getBcPressure(), node.getAuxiliaryPressure());
            // The pressure drop trips each car's control valve, but the audible emergency exhaust
            // belongs to the BPconnector, whose client audio state is synchronised separately.
            node.setEmergency(true);
        }
    }

    private static int readIndependentCommand(final AirBrakeBlockEntity node) {
        if (!node.isLocomotive() || node.isSteppedAutomatic()) return 0;
        final int command = independentCommand(node);
        switch (command) {
            case 0, 3, 6 -> node.setIndependentPressure(0);
            case 11 -> applyIndependentBrake(node, 8 * PRESSURE_RATE_SCALE);
            case 15 -> applyIndependentBrake(node, AirBrakeBlockEntity.BC_MAX);
            default -> { }
        }
        return command;
    }

    private static final double MR_CYLINDER_COST = 0.45;
    private static final double AUX_CYLINDER_COST = 1.05;

    private static double mainReservoirFlow(double mr) {
        return Math.max(0, mr - 450) * 0.08;
    }

    /** Independent brake air is admitted from MR, then exhausted on release. */
    private static void applyIndependentBrake(final AirBrakeBlockEntity node, final double requestedIncrease) {
        final double room = AirBrakeBlockEntity.BC_MAX - node.getIndependentPressure();
        final double available = mainReservoirFlow(node.getMrPressure());
        final double actual = Math.min(room, Math.min(requestedIncrease, available));
        node.setIndependentPressure(node.getIndependentPressure() + actual);
        node.applyBaseState(node.getMrPressure() - actual * MR_CYLINDER_COST,
                node.getBpPressure(), node.getBcPressure(), node.getAuxiliaryPressure());
    }

    private static List<LeadAudioIntent> simulateCommands(final List<AirBrakeBlockEntity> component) {
        final List<LeadAudioIntent> audioIntents = new ArrayList<>();
        double muPressure = 0;
        boolean hasLeadLocomotive = false;
        for (final AirBrakeBlockEntity node : component) {
            if (!node.isLocomotive()) {
                // C_AIR has a dedicated right-side emergency override.
                final boolean carEmergency = emergencySignal(node) >= 8;
                node.setEmergency(carEmergency);
                if (carEmergency) AirBrakeAudio.updateEmergency(node, true);
                else AirBrakeAudio.clearPneumaticAudio(node);
                continue;
            }
            if (com.shanhaii.dashpanels.reverser.content.CabOutputAuthority.holdBrakes(node.getLevel(), node.getBlockPos())) {
                // Disabled/conflicting cabs withdraw their electrical commands. A zero
                // SV or stepped-brake input must not release already applied brakes.
                AirBrakeAudio.clearPneumaticAudio(node);
                continue;
            }
            final int role = roleSignal(node);
            final boolean lead = role >= 8;
            node.setMuMode(!lead);
            updateCompressor(node, compressorSignal(node) >= 8);

            node.setEmergency(false);
            if (!lead) {
                // A remote locomotive follows independent pressure silently; its own
                // SV brake application must never use the self-valve service sample.
                AirBrakeAudio.clearPneumaticAudio(node);
                continue;
            }

            hasLeadLocomotive = true;
            final int singleValveCommand = readIndependentCommand(node);
            // The lead unit's single valve is the MU command source.
            muPressure = Math.max(muPressure, node.getIndependentPressure());

            final int command = autoCommand(node);
            final double oldBp = node.getBpPressure();
            double newBp = oldBp;
            if (node.isSteppedAutomatic()) {
                newBp = applySteppedAutomatic(node, command);
            } else {
                switch (command) {
                    case 2 -> newBp = chargeBp(node, oldBp, 60 * PRESSURE_RATE_SCALE);
                    case 5 -> newBp = chargeBp(node, oldBp, 15 * PRESSURE_RATE_SCALE);
                    case 8, 11, 0 -> { }
                    case 13 -> newBp = Math.max(0, oldBp - 15 * PRESSURE_RATE_SCALE);
                    case 15 -> {
                        newBp = Math.max(0, oldBp - 120 * PRESSURE_RATE_SCALE);
                        node.setEmergency(true);
                    }
                    default -> { }
                }
                node.applyBaseState(node.getMrPressure(), newBp, node.getBcPressure(), node.getAuxiliaryPressure());
            }

            // The single valve never produces a brake-application sound. Its two
            // release detents use the requested release samples, while self-valve
            // service and emergency exhaust take priority when both controls move.
            final boolean multiValveRelease = newBp > oldBp + 0.001;
            final boolean multiValveService = !node.isEmergency() && newBp < oldBp - 0.001
                    && (node.isSteppedAutomatic() || command == 13);
            final boolean multiValveEmergency = node.isEmergency() && newBp < oldBp - 0.001;
            boolean fullRelease = node.isSteppedAutomatic() ? steppedNotch(command) == 0 : command == 2 || command == 5;
            audioIntents.add(new LeadAudioIntent(node, singleValveCommand == 6,
                    singleValveCommand == 3, multiValveRelease, multiValveService,
                    multiValveEmergency, node.getBcPressure(), fullRelease));
        }

        for (final AirBrakeBlockEntity node : component) {
            if (node.isLocomotive() && node.isMuMode() && !node.isSteppedAutomatic()
                    && !com.shanhaii.dashpanels.reverser.content.CabOutputAuthority.holdBrakes(node.getLevel(), node.getBlockPos())) {
                followIndependentCommand(node, hasLeadLocomotive ? muPressure : 0);
            }
        }
        return audioIntents;
    }

    /** A remote locomotive follows the lead's IBC command using its own main reservoir. */
    private static void followIndependentCommand(final AirBrakeBlockEntity node, final double targetPressure) {
        final double beforePressure = node.getIndependentPressure();
        if (targetPressure > beforePressure + 0.001) {
            applyIndependentBrake(node, targetPressure - beforePressure);
        } else if (targetPressure < beforePressure - 0.001) {
            node.setIndependentPressure(Math.max(targetPressure,
                    beforePressure - 35 * PRESSURE_RATE_SCALE));
        }
    }

    /**
     * Submit one mutually exclusive audible state after BC has actually been updated.
     * SV release sounds therefore follow real local-cylinder exhaust instead of a held detent.
     */
    private static void updateLeadPneumaticAudio(final List<LeadAudioIntent> intents, boolean charged) {
        for (final LeadAudioIntent intent : intents) {
            final AirBrakeBlockEntity node = intent.node();
            final boolean bcExhausting = node.getBcPressure() < intent.bcBefore() - 0.001;
            if (intent.emergency()) {
                AirBrakeAudio.updateEmergency(node, true);
            } else if (intent.mvService()) {
                AirBrakeAudio.updateMvService(node, true);
            } else if ((intent.mvRelease() && !charged) || (intent.svRunningRelease() && bcExhausting)) {
                AirBrakeAudio.updateMvRelease(node, true);
            } else if (intent.svRelease() && bcExhausting) {
                AirBrakeAudio.updateSingleRelease(node, true);
            } else {
                AirBrakeAudio.clearPneumaticAudio(node);
            }
        }
    }

    private record LeadAudioIntent(AirBrakeBlockEntity node, boolean svRunningRelease,
                                   boolean svRelease, boolean mvRelease, boolean mvService,
                                   boolean emergency, double bcBefore, boolean fullRelease) { }

    private static final double BP_CHARGE_SOURCE_RATIO = 0.1;
    public static final double STEPPED_B7_BP = 70.0;

    // Finish the last half kPa only once the entire connected pipe has caught up.
    private static boolean finishReleaseCharge(List<AirBrakeBlockEntity> component, List<LeadAudioIntent> leads) {
        final double normal = AirBrakeBlockEntity.BP_NORMAL;
        final double tolerance = 0.5;
        AirBrakeBlockEntity source = null;
        for (var lead : leads) {
            if (lead.node().isSingleValveOnly() || isMultiValveCutOut(lead.node())) continue;
            if (!lead.fullRelease()) return false;
            if (source == null || lead.node().getMrPressure() > source.getMrPressure()) source = lead.node();
        }
        if (source == null) return false;
        double missingBp = 0;
        for (var node : component) {
            double bp = normal - node.getBpPressure();
            double aux = node.isLocomotive() ? normal - node.getAuxiliaryPressure() : 0;
            if (node.isEmergency() || bp > tolerance || aux > tolerance) return false;
            missingBp += bp + aux * BP_CHARGE_SOURCE_RATIO;
        }
        if (missingBp == 0) return true;
        double cost = missingBp * BP_CHARGE_SOURCE_RATIO;
        if (source.getMrPressure() - 450 < cost) return false;
        for (var node : component) {
            node.applyBaseState(node.getMrPressure() - (node == source ? cost : 0), normal, node.getBcPressure(),
                    node.isLocomotive() ? normal : node.getAuxiliaryPressure());
        }
        return true;
    }

    private static double chargeBp(final AirBrakeBlockEntity node, final double bp, final double requested) {
        final double room = Math.max(0, AirBrakeBlockEntity.BP_NORMAL - bp);
        final double available = Math.min(requested, Math.max(0, node.getMrPressure() - 450) * 0.05)
                * node.bpChargeSpeedMultiplier();
        final double actual = Math.min(room, available);
        final double cost = actual * BP_CHARGE_SOURCE_RATIO;
        // The stepped valve restores BP from MR. Debiting AUX as well loses
        // the reserve needed for a second emergency application after release.
        double auxiliary = node.getAuxiliaryPressure();
        if (!node.isSteppedAutomatic()) auxiliary = Math.max(0, auxiliary - cost);
        node.applyBaseState(node.getMrPressure() - cost, bp + actual, node.getBcPressure(), auxiliary);
        return bp + actual;
    }

    /** 0 = running (500), 1-7 = B1-B7 (down to 70), 8 = emergency (0). */
    public static int steppedNotch(final int signal) {
        if (signal <= 1) return 0;
        if (signal >= 15) return 8;
        return Math.min(7, signal / 2);
    }

    public static double steppedTargetBp(final int signal) {
        final int notch = steppedNotch(signal);
        if (notch <= 0) return AirBrakeBlockEntity.BP_NORMAL;
        if (notch >= 8) return 0;
        return AirBrakeBlockEntity.BP_NORMAL - notch * (AirBrakeBlockEntity.BP_NORMAL - STEPPED_B7_BP) / 7.0;
    }

    private static double applySteppedAutomatic(final AirBrakeBlockEntity node, final int signal) {
        final double oldBp = node.getBpPressure();
        final boolean emergency = signal >= 15;
        node.setEmergency(emergency);
        final double target = steppedTargetBp(signal);
        final double newBp;
        if (oldBp > target + 0.001) {
            final double rate = (emergency ? 120 : 15) * PRESSURE_RATE_SCALE;
            newBp = Math.max(target, oldBp - rate);
            node.applyBaseState(node.getMrPressure(), newBp, node.getBcPressure(), node.getAuxiliaryPressure());
        } else if (oldBp < target - 0.001) {
            return chargeBp(node, oldBp, Math.min(60 * PRESSURE_RATE_SCALE, target - oldBp));
        } else {
            newBp = oldBp;
        }
        return newBp;
    }

    /** Compressor redstone enables the governor; the governor itself cycles on MR pressure. */
    private static void updateCompressor(final AirBrakeBlockEntity node, final boolean enabled) {
        final boolean wasRunning = node.isCompressorRunning();
        boolean running = node.isCompressorRunning();
        if (!enabled) running = false;
        else if (!running && node.getMrPressure() <= AirBrakeBlockEntity.MR_COMPRESSOR_START) running = true;
        else if (running && node.getMrPressure() >= AirBrakeBlockEntity.MR_NORMAL) running = false;
        if (running) {
            final double nextMr = Math.min(AirBrakeBlockEntity.MR_NORMAL,
                    node.getMrPressure() + 16 * PRESSURE_RATE_SCALE * node.compressorSpeedMultiplier());
            node.applyBaseState(nextMr, node.getBpPressure(), node.getBcPressure(), node.getAuxiliaryPressure());
            if (nextMr >= AirBrakeBlockEntity.MR_NORMAL) running = false;
        }
        node.setCompressorRunning(running);
        if (wasRunning != running) node.sync();
    }

    private static final class PipeComponent {
        final List<AirBrakeBlockEntity> nodes = new ArrayList<>();
        final List<Link> links = new ArrayList<>();
    }

    private static void equalize(final PipeComponent pipe, final List<AirBrakeBlockEntity> nodes) {
        final double chargeMultiplier = pressureChargeMultiplier(pipe.nodes);
        for (final Link link : pipe.links) {
            final AirBrakeBlockEntity first = nodes.get(link.firstIndex);
            final AirBrakeBlockEntity second = nodes.get(link.secondIndex);
            final double bpFlow = (first.getBpPressure() - second.getBpPressure())
                    * 0.18 * PRESSURE_RATE_SCALE * chargeMultiplier;
            first.applyBaseState(first.getMrPressure(), first.getBpPressure() - bpFlow,
                    first.getBcPressure(), first.getAuxiliaryPressure());
            second.applyBaseState(second.getMrPressure(), second.getBpPressure() + bpFlow,
                    second.getBcPressure(), second.getAuxiliaryPressure());
        }
    }

    /** A lead release command uses the configured compressor capacity across the connected BP line. */
    private static double pressureChargeMultiplier(final List<AirBrakeBlockEntity> component) {
        int multiplier = 1;
        for (final AirBrakeBlockEntity node : component) {
            if (!node.isLocomotive() || roleSignal(node) < 8
                    || com.shanhaii.dashpanels.reverser.content.CabOutputAuthority.holdBrakes(
                    node.getLevel(), node.getBlockPos())) continue;
            final int command = autoCommand(node);
            final boolean charging = node.isSteppedAutomatic()
                    ? node.getBpPressure() < steppedTargetBp(command) - 0.001
                    : command == 2 || command == 5;
            if (charging) multiplier = Math.max(multiplier, node.bpChargeSpeedMultiplier());
        }
        return multiplier;
    }

    /**
     * Trainline-assisted valves apply only to a single live, electrically commanded and
     * pneumatically connected consist. Supply still comes from the lead main reservoir.
     * Valve lap holds pressure. Closed angle cocks split the component before this step.
     */
    private static void distributeTrainPipe(List<AirBrakeBlockEntity> component, AirBrakeBlockEntity lead) {
        int command = autoCommand(lead);
        if (command != 2 && command != 5 && command != 13 && command != 15) return;
        boolean release = command == 2 || command == 5;
        double target = lead.getBpPressure();
        double available = Math.max(0, lead.getMrPressure() - 450) / BP_CHARGE_SOURCE_RATIO;
        double missing = 0;
        for (var node : component) if (node != lead) missing += Math.max(0, target - node.getBpPressure());
        double ratio = missing > 0 ? Math.min(1,available / missing) : 0;
        double spent = 0;
        for (var node : component) {
            if (node == lead) continue;
            double delta = target - node.getBpPressure();
            double flow = release ? Math.max(0,delta) * ratio : Math.min(0,delta);
            spent += Math.max(0,flow);
            node.applyBaseState(node.getMrPressure(), node.getBpPressure() + flow,
                    node.getBcPressure(), node.getAuxiliaryPressure());
            if (command == 15) node.setEmergency(true);
        }
        if (spent > 0) lead.applyBaseState(lead.getMrPressure() - spent * BP_CHARGE_SOURCE_RATIO,
                target, lead.getBcPressure(), lead.getAuxiliaryPressure());
    }

    private static void updateTrainCylinders(List<AirBrakeBlockEntity> component) {
        for (var node : component) {
            // The configured prototype reaches full service with a 150 kPa reduction.
            double reduction = Math.max(0, AirBrakeBlockEntity.BP_NORMAL - node.getBpPressure());
            double fraction = node.isEmergency() ? 1 : Math.clamp(reduction / 150,0,1);
            double target = Math.max(node.getIndependentPressure(), fraction * AirBrakeBlockEntity.BC_MAX);
            double rate = node.isEmergency() ? 20 : 10;
            double bc = node.getBcPressure() + Math.clamp(target - node.getBcPressure(),-12,rate);
            if (node.isLocomotive()) {
                applyCylinder(node, bc, node.getIndependentPressure());
            } else {
                // C_AIR has no reservoir. It follows train-pipe reduction directly.
                node.applyBaseState(node.getMrPressure(), node.getBpPressure(), bc, node.getAuxiliaryPressure());
            }
        }
    }

    record EmergencyCharge(double mr, double bc, double auxiliary) {}

    // The stepped host has a local MR relay. Use its normal flow limit and
    // reserve, with AUX supplying any deficit (including a cold compressor).
    // Stored air limits *admission*, never the pressure already held in BC.
    static EmergencyCharge steppedEmergency(double mr, double bc, double auxiliary, int speedMultiplier) {
        double requested = Math.min(AirBrakeBlockEntity.BC_MAX - bc, 25 * PRESSURE_RATE_SCALE * speedMultiplier);
        return admitCylinder(mr, bc, auxiliary, requested);
    }

    // Stored air limits new admission. A falling reservoir must not vent a lapped cylinder.
    static EmergencyCharge admitCylinder(double mr, double bc, double auxiliary, double requested) {
        double fromMr = Math.min(requested, mainReservoirFlow(mr));
        double fromAux = Math.min(requested - fromMr, auxiliary / AUX_CYLINDER_COST);
        return new EmergencyCharge(mr - fromMr * MR_CYLINDER_COST, bc + fromMr + fromAux,
                Math.max(0, auxiliary - fromAux * AUX_CYLINDER_COST));
    }

    private static void updateCylinders(final List<AirBrakeBlockEntity> component) {
        for (final AirBrakeBlockEntity node : component) {
            if (!node.isLocomotive()) {
                updateCarCylinder(node);
                continue;
            }

            if (node.isSteppedAutomatic() && node.isEmergency()) {
                var charge = steppedEmergency(node.getMrPressure(), node.getBcPressure(),
                        node.getAuxiliaryPressure(), node.bcChargeSpeedMultiplier());
                node.applyBaseState(charge.mr(), node.getBpPressure(), charge.bc(), charge.auxiliary());
                continue;
            }

            double automatic = Math.max(0, Math.min(1, (500 - node.getBpPressure()) / 150.0)) * 400;
            if (node.isEmergency()) automatic = AirBrakeBlockEntity.BC_MAX;
            final boolean leadOrMu = roleSignal(node) >= 8 || node.isMuMode()
                    || com.shanhaii.dashpanels.reverser.content.CabOutputAuthority.holdBrakes(node.getLevel(), node.getBlockPos());
            double direct = leadOrMu ? node.getIndependentPressure() : 0;
            final double target = Math.max(automatic, direct);
            final double oldBc = node.getBcPressure();
            final double bcChange = target - oldBc;
            double nextBc = oldBc + (bcChange >= 0
                    ? Math.min(25 * PRESSURE_RATE_SCALE * node.bcChargeSpeedMultiplier(), bcChange)
                    : Math.max(-35 * PRESSURE_RATE_SCALE, bcChange));

            applyCylinder(node, nextBc, direct);
        }
    }

    private static void applyCylinder(AirBrakeBlockEntity node, double nextBc, double direct) {
        double oldBc = node.getBcPressure();
        double nextBp = node.getBpPressure();
        double nextAux = node.getAuxiliaryPressure();
        double mr = node.getMrPressure();
        // Direct pressure has already paid for its air at the independent valve.
        double supplied = Math.max(oldBc, direct);
        if (nextBc > supplied) {
            var charge = admitCylinder(mr, supplied, nextAux, nextBc - supplied);
            mr = charge.mr();
            nextBc = charge.bc();
            nextAux = charge.auxiliary();
        }
        if (nextBp >= 490 && nextBc <= 1 && nextAux < AirBrakeBlockEntity.BP_NORMAL) {
            // AUX is recharged through BP, not from an implicit source. The
            // small BP loss is later restored by the locomotive's MR supply.
            final double recharge = Math.min(Math.min(5.0 * PRESSURE_RATE_SCALE
                                    * node.auxiliaryChargeSpeedMultiplier(),
                            AirBrakeBlockEntity.BP_NORMAL - nextAux),
                    Math.max(0, nextBp - 470) * 0.04 * node.auxiliaryChargeSpeedMultiplier());
            nextAux += recharge;
            nextBp -= recharge * BP_CHARGE_SOURCE_RATIO;
        }
        node.applyBaseState(mr, nextBp, nextBc, nextAux);
    }

    /** C_AIR has no MR or AUX: BP directly commands its cylinder from 400 at 0 BP to 0 at 500 BP. */
    private static void updateCarCylinder(final AirBrakeBlockEntity node) {
        final double automatic = node.isEmergency() ? AirBrakeBlockEntity.BC_MAX
                : AirBrakeBlockEntity.BC_MAX * Math.max(0, Math.min(1,
                (AirBrakeBlockEntity.BP_NORMAL - node.getBpPressure()) / AirBrakeBlockEntity.BP_NORMAL));
        final double oldBc = node.getBcPressure();
        final double bcChange = automatic - oldBc;
        final double nextBc = oldBc + (bcChange >= 0
                ? Math.min(25 * PRESSURE_RATE_SCALE * node.bcChargeSpeedMultiplier(), bcChange)
                : Math.max(-35 * PRESSURE_RATE_SCALE, bcChange));
        node.applyBaseState(0, node.getBpPressure(), nextBc, 0);
    }

    /** The L_AIR_MV main node reads its self valve from its four control faces. */
    public static int autoCommand(final AirBrakeBlockEntity node) {
        if (node.getLevel() != null && node.getLevel().isClientSide()) return node.clientInput("auto");
        if (node.isSingleValveOnly()) return 0;
        if (node.isSteppedAutomatic() || node.getBlockState().is(ModBlocks.L_AIR_MV.get())) {
            if (node instanceof LocomotiveAirBlockEntity locomotive && locomotive.isMultiValveCutOut()) return 0;
            return mainModuleSignal(node);
        }
        return command(node, AirControlNetwork.ControlChannel.AUTO, () -> 0);
    }

    public static int independentCommand(final AirBrakeBlockEntity node) {
        if (node.getLevel() != null && node.getLevel().isClientSide()) return node.clientInput("independent");
        if (node.isSteppedAutomatic()) return 0;
        return AirControlNetwork.signalFor(node, AirControlNetwork.ControlChannel.INDEPENDENT).orElse(0);
    }

    public static boolean isSingleValveCutOut(final AirBrakeBlockEntity node) {
        return AirControlNetwork.isCutOut(node, AirControlNetwork.ControlChannel.INDEPENDENT);
    }

    public static boolean isMultiValveCutOut(final AirBrakeBlockEntity node) {
        return node instanceof LocomotiveAirBlockEntity locomotive && locomotive.isMultiValveCutOut();
    }

    public static int roleSignal(final AirBrakeBlockEntity node) {
        return command(node, AirControlNetwork.ControlChannel.ROLE,
                () -> node.isSingleValveOnly() ? 15 : node.rightSignal());
    }

    public static int compressorSignal(final AirBrakeBlockEntity node) {
        return command(node, AirControlNetwork.ControlChannel.COMPRESSOR,
                () -> node.isSingleValveOnly() ? 15 : node.leftSignal());
    }

    public static int cutInSignal(final AirBrakeBlockEntity node) {
        if (node.getBlockState().is(ModBlocks.C_AIR_CI.get())) return mainModuleSignal(node);
        return command(node, AirControlNetwork.ControlChannel.CUT_IN, () -> node.leftSignal());
    }

    public static int emergencySignal(final AirBrakeBlockEntity node) {
        return command(node, AirControlNetwork.ControlChannel.EMERGENCY, () -> node.rightSignal());
    }

    private static int command(final AirBrakeBlockEntity node, final AirControlNetwork.ControlChannel channel,
                               final java.util.function.IntSupplier legacy) {
        if (node.getLevel() != null && node.getLevel().isClientSide()) return node.clientInput(channel.name().toLowerCase(java.util.Locale.ROOT));
        final OptionalInt modular = AirControlNetwork.signalFor(node, channel);
        return modular.isPresent() ? modular.getAsInt() : legacy.getAsInt();
    }

    /**
     * Reads only the four control faces of a modular node. The FACING front and
     * rear are pneumatic ports and must never contribute redstone power; this is
     * important when adjacent modules are arranged in a front-to-rear row.
     */
    public static int mainModuleSignal(final AirBrakeBlockEntity node) {
        int signal = fourSideSignal(node.getLevel(), node.getBlockPos(), node.getBlockState());
        // An explicitly attached Drive wire is an electrical input even on a pipe
        // face. Adjacent vanilla redstone retains the four-side pneumatic layout.
        if (node.isSteppedAutomatic()) for (final Direction face : Direction.values())
            signal = Math.max(signal, DriveBySableRedstone.signalAt(node.getLevel(), node.getBlockPos(), face));
        return signal;
    }

    private static void updateMultiValveInput(final AirBrakeBlockEntity node) {
        if (node instanceof LocomotiveAirBlockEntity locomotive) {
            locomotive.updateMultiValveInput(mainModuleSignal(node));
        }
    }

    /** Reads the strongest signal on UP, DOWN, LEFT, or RIGHT only. */
    public static int fourSideSignal(final Level level, final BlockPos pos, final BlockState state) {
        if (level == null) return 0;
        final Direction front = AirBrakeBlock.getFront(state);
        final Direction left = front.getCounterClockWise();
        final Direction right = front.getClockWise();
        int strongest = 0;
        for (final Direction side : new Direction[]{Direction.UP, Direction.DOWN, left, right}) {
            final BlockPos source = pos.relative(side);
            // Query the source only in the direction facing this block. Do not
            // use getBestNeighborSignal(), which also includes front/rear ports.
            strongest = Math.max(strongest, level.getSignal(source, side));
            strongest = Math.max(strongest, level.getDirectSignal(source, side));
            strongest = Math.max(strongest, DriveBySableRedstone.signalAt(level, pos, side));
        }
        return Math.min(15, strongest);
    }

    private static boolean sameRootLevel(final AirBrakeBlockEntity firstNode,
                                         final AirBrakeBlockEntity secondNode) {
        final Level first = rootLevel(firstNode);
        final Level second = rootLevel(secondNode);
        if (first == second) return true;
        if (first instanceof ServerLevel firstServer && second instanceof ServerLevel secondServer) {
            return firstServer.getServer() == secondServer.getServer()
                    && firstServer.dimension().equals(secondServer.dimension());
        }
        return false;
    }

    private static boolean samePhysicalBody(final Level endpointLevel, final BlockPos endpointPos,
                                            final SubLevel endpointBody, final AirBrakeBlockEntity node) {
        final SubLevel nodeBody = Sable.HELPER.getContaining(node.getLevel(), node.getBlockPos());
        if (endpointBody != null || nodeBody != null) {
            return endpointBody != null && nodeBody != null && endpointBody.getUniqueId().equals(nodeBody.getUniqueId());
        }
        final SubLevel endpointSub = Sable.HELPER.getContaining(endpointLevel, endpointPos);
        final Level endpointRoot = endpointSub == null ? endpointLevel : endpointSub.getLevel();
        return endpointRoot == rootLevel(node);
    }

    /** Resolve a Sable sub-level to the actual Minecraft world that owns it. */
    private static Level rootLevel(final AirBrakeBlockEntity node) {
        final Level level = node.getLevel();
        if (level == null) return null;
        final SubLevel subLevel = Sable.HELPER.getContaining(level, node.getBlockPos());
        return subLevel == null ? level : subLevel.getLevel();
    }

    private static Level rootLevel(final PneumaticEndpointBlockEntity endpoint) {
        final Level level = endpoint.getLevel();
        if (level == null) return null;
        final SubLevel subLevel = Sable.HELPER.getContaining(level, endpoint.getBlockPos());
        return subLevel == null ? level : subLevel.getLevel();
    }

    private static Port createPort(final int index, final AirBrakeBlockEntity node, final Direction direction) {
        final Vec3 center = Vec3.atCenterOf(node.getBlockPos());
        final Vec3 localPoint = center.add(direction.getStepX() * 0.5, direction.getStepY() * 0.5, direction.getStepZ() * 0.5);
        final Vec3 localNormal = localPoint.subtract(center).normalize();
        final SubLevel subLevel = Sable.HELPER.getContaining(node.getLevel(), node.getBlockPos());
        if (subLevel != null) {
            final Vec3 worldCenter = subLevel.logicalPose().transformPosition(center);
            final Vec3 worldPoint = subLevel.logicalPose().transformPosition(localPoint);
            return new Port(index, node, direction, worldPoint, worldPoint.subtract(worldCenter).normalize());
        }
        return new Port(index, node, direction, localPoint, localNormal);
    }

    private record Port(int nodeIndex, AirBrakeBlockEntity node, Direction direction, Vec3 point, Vec3 normal) { }

    private record Link(int firstIndex, int secondIndex) { }

    private static final class UnionFind {
        private final int[] parent;

        private UnionFind(final int size) {
            this.parent = new int[size];
            for (int i = 0; i < size; i++) parent[i] = i;
        }

        private int find(final int value) {
            if (parent[value] != value) parent[value] = find(parent[value]);
            return parent[value];
        }

        private void union(final int a, final int b) {
            parent[find(a)] = find(b);
        }
    }
}
