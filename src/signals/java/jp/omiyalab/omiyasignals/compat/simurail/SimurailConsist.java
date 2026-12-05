package jp.omiyalab.omiyasignals.compat.simurail;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Comparator;
import java.util.Set;
import java.util.UUID;

import com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyGroup;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackGraph;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import jp.omiyalab.omiyasignals.block.AtsResponderBlockEntity;
import jp.omiyalab.omiyasignals.compat.PhysicalTrainView;
import jp.omiyalab.omiyasignals.rail.TrainNumbers;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

final class SimurailConsist {
    private SimurailConsist() {}

    record Snapshot(
        String id,
        UUID ticketOwner,
        PhysicsBogeyGroup group,
        List<PhysicsBogeyBlockEntity> bogeys,
        List<SubLevel> bodies,
        List<AtsResponderBlockEntity> responders,
        AtsResponderBlockEntity identity,
        boolean reverse,
        java.util.Map<SubLevel, Set<SubLevel>> neighbors
    ) {}

    static Snapshot of(SubLevel seedBody, AtsResponderBlockEntity seedResponder) {
        var trainline = seedBody.getLevel() instanceof net.minecraft.server.level.ServerLevel level
                ? com.shanhaii.dashpanels.reverser.content.TrainControlNetwork.trainlineConnections(level)
                : java.util.Map.<String,Set<String>>of();
        var container = dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(seedBody.getLevel());
        var neighbors = new java.util.LinkedHashMap<SubLevel, Set<SubLevel>>();
        var wheels = new java.util.LinkedHashMap<SubLevel, List<PhysicsBogeyBlockEntity>>();
        var pending = new ArrayDeque<SubLevel>();
        pending.add(seedBody);
        while (!pending.isEmpty()) {
            var body = pending.removeFirst();
            if (wheels.containsKey(body)) continue;
            var local = bogeysOn(body);
            wheels.put(body, local);
            var peers = neighbors.computeIfAbsent(body, ignored -> new LinkedHashSet<>());
            for (var bogey : local) {
                for (var connected : neighbors(bogey)) {
                    var peer = Sable.HELPER.getContaining(connected);
                    if (peer != null && peer != body && !peer.isRemoved()) peers.add(peer);
                }
                // SimuRail stores a mechanically connected group's wheels in train order.
                var mechanical = bogey.getGroup();
                if (mechanical == null || mechanical.bogeys == null) continue;
                var ordered = mechanical.bogeys;
                int index = ordered.indexOf(bogey);
                if (index < 0) continue;
                for (int j = Math.max(0,index-1); j <= Math.min(ordered.size()-1,index+1); j++) {
                    var peer = Sable.HELPER.getContaining(ordered.get(j));
                    if (peer != null && peer != body && !peer.isRemoved()) peers.add(peer);
                }
            }
            for (String peer : trainline.getOrDefault("body:"+body.getUniqueId(), Set.of())) {
                if (container == null || !peer.startsWith("body:")) continue;
                var other = container.getSubLevel(UUID.fromString(peer.substring(5)));
                if (other != null && !other.isRemoved() && other != body) peers.add(other);
            }
            for (var peer : peers) {
                neighbors.computeIfAbsent(peer, ignored -> new LinkedHashSet<>()).add(body);
                if (!wheels.containsKey(peer)) pending.add(peer);
            }
        }
        var first = wheels.keySet().stream().min(Comparator
                .comparing((SubLevel body) -> neighbors.get(body).size() > 1)
                .thenComparing(SubLevel::getUniqueId)).orElse(seedBody);
        var bodies = new ArrayList<SubLevel>();
        var bogeys = new ArrayList<PhysicsBogeyBlockEntity>();
        var visited = new LinkedHashSet<SubLevel>();
        pending.add(first);
        while (!pending.isEmpty()) {
            var body = pending.removeFirst();
            if (!visited.add(body)) continue;
            bodies.add(body);
            bogeys.addAll(wheels.get(body));
            neighbors.get(body).stream().filter(peer -> !visited.contains(peer))
                    .sorted(Comparator.comparing(SubLevel::getUniqueId)).forEach(pending::add);
        }
        var group = findGroup(first,seedResponder);
        String consistId = consistId(bodies);
        UUID owner = UUID.nameUUIDFromBytes(("omiyasignals:" + consistId).getBytes(StandardCharsets.UTF_8));
        List<AtsResponderBlockEntity> responders = respondersOn(bodies);
        // Every sampling cab must select the same head, including the receivers in the rear.
        var master=responders.stream().filter(r->com.shanhaii.omiyadashpanels.operations.ControllerTrainIdentity.isPanelIdentity(r) && r.active())
                .min(Comparator.comparingLong(r->r.getBlockPos().asLong())).orElse(null);
        HeadChoice head = chooseHead(bogeys, group, bodies, responders, seedResponder);
        var identity = master != null ? master : head.responder();
        if (identity != null) group = findGroup(Sable.HELPER.getContaining(identity),identity);
        boolean reverse = master != null && !bogeys.isEmpty()
                ? distance(master, bogeyWorld(bogeys.getLast())) < distance(master, bogeyWorld(bogeys.getFirst()))
                : head.reverse();
        return new Snapshot(consistId, owner, group, bogeys, bodies, responders, identity, reverse, neighbors);
    }

    static PhysicalTrainView.PhysicalCarView car(SubLevel body, AtsResponderBlockEntity responder, PhysicsBogeyBlockEntity bogey) {
        Vec3 position = SimurailResponderTrackLookup.worldPosition(body,
            responder != null ? responder.getBlockPos() : bogey != null ? bogey.getBlockPos() : BlockPos.ZERO);
        return new PhysicalTrainView.PhysicalCarView(position.x, position.y, position.z);
    }

    static PhysicalTrainView.PhysicalCarView carFromBogeys(List<PhysicsBogeyBlockEntity> bogeys, boolean reverse) {
        if (bogeys == null || bogeys.isEmpty()) {
            return new PhysicalTrainView.PhysicalCarView(0, 0, 0);
        }
        List<PhysicsBogeyBlockEntity> ordered = reverse ? bogeys.reversed() : bogeys;
        Vec3 front = axleWorld(ordered.getFirst(), !reverse);
        Vec3 back = axleWorld(ordered.getLast(), reverse);
        Vec3 center = front.add(back).scale(0.5);
        return new PhysicalTrainView.PhysicalCarView(
            center.x, center.y, center.z,
            front.x, front.y, front.z,
            back.x, back.y, back.z
        );
    }

    static Vec3 axleWorld(PhysicsBogeyBlockEntity bogey, boolean leading) {
        if (bogey == null) {
            return Vec3.ZERO;
        }
        try {
            var axle = bogey.getAxle(leading);
            TravellingPoint point = axle == null ? null : axle.getTrackPoint();
            if (point != null && point.edge != null) {
                TrackGraph graph = axle.getTrackGraph();
                if (graph != null) {
                    Vec3 onTrack = point.getPosition(graph);
                    if (onTrack != null) {
                        return onTrack;
                    }
                }
            }
        } catch (RuntimeException | LinkageError ignored) {
        }
        return bogeyWorld(bogey);
    }

    static List<List<PhysicsBogeyBlockEntity>> carsFromBogeys(List<PhysicsBogeyBlockEntity> bogeys) {
        List<List<PhysicsBogeyBlockEntity>> cars = new ArrayList<>();
        if (bogeys == null || bogeys.isEmpty()) {
            return cars;
        }
        List<PhysicsBogeyBlockEntity> current = new ArrayList<>();
        UUID lastBody = null;
        for (PhysicsBogeyBlockEntity bogey : bogeys) {
            SubLevel body = Sable.HELPER.getContaining(bogey);
            UUID bodyId = body == null ? null : body.getUniqueId();
            boolean split = !current.isEmpty() && (
                (lastBody == null && bodyId != null)
                    || (lastBody != null && !lastBody.equals(bodyId))
            );
            if (split) {
                cars.add(List.copyOf(current));
                current = new ArrayList<>();
            }
            current.add(bogey);
            lastBody = bodyId;
        }
        if (!current.isEmpty()) {
            cars.add(List.copyOf(current));
        }
        return cars;
    }

    static String displayColor(AtsResponderBlockEntity identity) {
        if (identity == null || !identity.active()) {
            return "#8E99A4";
        }
        if (!identity.color().isBlank()) {
            return identity.color();
        }
        return TrainNumbers.colorFor(identity.trainNumber());
    }

    static Vec3 bogeyWorld(PhysicsBogeyBlockEntity bogey) {
        if (bogey == null) {
            return Vec3.ZERO;
        }
        SubLevel body = Sable.HELPER.getContaining(bogey);
        if (body == null) {
            return Vec3.atCenterOf(bogey.getBlockPos());
        }
        return SimurailResponderTrackLookup.worldPosition(body, bogey.getBlockPos());
    }

    static Vec3 travellingWorld(PhysicsBogeyGroup group, TravellingPoint point, PhysicsBogeyBlockEntity fallback) {
        if (point != null && group != null) {
            try {
                TrackGraph graph = group.getTrackGraph();
                if (graph != null && point.edge != null) {
                    Vec3 onTrack = point.getPosition(graph);
                    if (onTrack != null) {
                        return onTrack;
                    }
                }
            } catch (RuntimeException | LinkageError ignored) {
            }
        }
        return bogeyWorld(fallback);
    }

    private static PhysicsBogeyGroup findGroup(SubLevel body, AtsResponderBlockEntity responder) {
        PhysicsBogeyGroup nearest = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        try {
            if (body.getPlot() == null) return null;
            for (var actor : body.getPlot().getBlockEntityActors()) {
                if (!(actor instanceof PhysicsBogeyBlockEntity bogey)
                    || bogey.isRemoved() || bogey.getLevel() == null || bogey.getLevel().isClientSide()) {
                    continue;
                }
                double distance = bogey.getBlockPos().distSqr(responder.getBlockPos());
                if (distance < bestDistance) {
                    try {
                        PhysicsBogeyGroup group = bogey.getGroup();
                        if (group != null && group.bogeys != null && !group.bogeys.isEmpty()) {
                            bestDistance = distance;
                            nearest = group;
                        }
                    } catch (RuntimeException ignored) {
                    }
                }
            }
        } catch (RuntimeException ignored) {
        }
        return nearest;
    }

    private static List<PhysicsBogeyBlockEntity> bogeysOn(SubLevel body) {
        List<PhysicsBogeyBlockEntity> bogeys = new ArrayList<>();
        if (body == null || body.isRemoved() || body.getPlot() == null) {
            return bogeys;
        }
        try {
            for (var actor : body.getPlot().getBlockEntityActors()) {
                if (actor instanceof PhysicsBogeyBlockEntity bogey && !bogey.isRemoved()) {
                    bogeys.add(bogey);
                }
            }
        } catch (RuntimeException | LinkageError ignored) {
        }
        return bogeys;
    }

    private static List<PhysicsBogeyBlockEntity> neighbors(PhysicsBogeyBlockEntity bogey) {
        List<PhysicsBogeyBlockEntity> neighbors = new ArrayList<>();
        addNeighbor(neighbors, bogey, "connectionFront", "connectionFrontSubLevelID");
        addNeighbor(neighbors, bogey, "connectionBack", "connectionBackSubLevelID");
        SubLevel body = Sable.HELPER.getContaining(bogey);
        if (body == null || body.getPlot() == null) {
            return neighbors;
        }
        try {
            for (var actor : body.getPlot().getBlockEntityActors()) {
                if (actor instanceof AutomaticCouplerBlockEntity coupler && !coupler.isRemoved()) {
                    addCouplerNeighbor(neighbors, coupler);
                }
            }
        } catch (RuntimeException | LinkageError ignored) {
        }
        return neighbors;
    }

    private static void addNeighbor(List<PhysicsBogeyBlockEntity> neighbors, PhysicsBogeyBlockEntity bogey, String posField, String idField) {
        BlockPos pos = field(bogey, posField, BlockPos.class);
        UUID subLevelId = field(bogey, idField, UUID.class);
        PhysicsBogeyBlockEntity next = resolveBogey(bogey.getLevel(), pos, subLevelId);
        if (next != null) {
            neighbors.add(next);
        }
    }

    private static void addCouplerNeighbor(List<PhysicsBogeyBlockEntity> neighbors, AutomaticCouplerBlockEntity coupler) {
        BlockPos partnerPos = coupler.getCouplerPartner();
        UUID partnerId = coupler.getCouplerPartnerSubLevelID();
        AutomaticCouplerBlockEntity partner = resolveCoupler(coupler.getLevel(), partnerPos, partnerId);
        if (partner == null || !com.shanhaii.omiyadashpanels.operations.SimurailMechanicalCoupling.physicallyConnected(coupler, partner)) {
            return;
        }
        BlockPos connected = partner.getConnectedBogeyPos();
        SubLevel partnerBody = Sable.HELPER.getContaining(partner);
        PhysicsBogeyBlockEntity next = resolveBogey(partner.getLevel(), connected, partnerBody == null ? null : partnerBody.getUniqueId());
        if (next != null) {
            neighbors.add(next);
        }
        neighbors.addAll(bogeysOn(partnerBody));
    }

    private static PhysicsBogeyBlockEntity resolveBogey(Level level, BlockPos pos, UUID subLevelId) {
        if (pos == null) {
            return null;
        }
        try {
            if (level != null && level.getBlockEntity(pos) instanceof PhysicsBogeyBlockEntity bogey && !bogey.isRemoved()) {
                return bogey;
            }
        } catch (RuntimeException ignored) {
        }
        for (PhysicsBogeyBlockEntity bogey : loadedBogeys()) {
            if (bogey == null || bogey.isRemoved() || !pos.equals(bogey.getBlockPos())) {
                continue;
            }
            if (subLevelId == null) {
                return bogey;
            }
            SubLevel body = Sable.HELPER.getContaining(bogey);
            if (body != null && subLevelId.equals(body.getUniqueId())) {
                return bogey;
            }
        }
        return null;
    }

    private static AutomaticCouplerBlockEntity resolveCoupler(Level level, BlockPos pos, UUID subLevelId) {
        if (pos == null) {
            return null;
        }
        try {
            if (level != null && level.getBlockEntity(pos) instanceof AutomaticCouplerBlockEntity coupler && !coupler.isRemoved()) {
                var body = Sable.HELPER.getContaining(coupler);
                if (java.util.Objects.equals(subLevelId, body == null ? null : body.getUniqueId())) return coupler;
            }
        } catch (RuntimeException ignored) {
        }
        if (subLevelId == null) {
            return null;
        }
        try {
            var container = dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
            SubLevel body = container == null ? null : container.getSubLevel(subLevelId);
            if (body == null || body.getPlot() == null) {
                return null;
            }
            for (var actor : body.getPlot().getBlockEntityActors()) {
                if (actor instanceof AutomaticCouplerBlockEntity coupler && !coupler.isRemoved() && pos.equals(coupler.getBlockPos())) {
                    return coupler;
                }
            }
        } catch (RuntimeException | LinkageError ignored) {
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Collection<PhysicsBogeyBlockEntity> loadedBogeys() {
        try {
            Field field = PhysicsBogeyBlockEntity.class.getDeclaredField("LOADED_BOGEYS");
            field.setAccessible(true);
            Object value = field.get(null);
            if (value instanceof Collection<?> collection) {
                return (Collection<PhysicsBogeyBlockEntity>) collection;
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
        return List.of();
    }

    @SuppressWarnings("unchecked")
    private static <T> T field(Object owner, String name, Class<T> type) {
        if (owner == null) {
            return null;
        }
        Class<?> current = owner.getClass();
        while (current != null && current != Object.class) {
            try {
                Field field = current.getDeclaredField(name);
                field.setAccessible(true);
                Object value = field.get(owner);
                return type.isInstance(value) ? type.cast(value) : null;
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                return null;
            }
        }
        return null;
    }

    private static List<AtsResponderBlockEntity> respondersOn(List<SubLevel> bodies) {
        Set<UUID> ids = new LinkedHashSet<>();
        for (SubLevel body : bodies) {
            ids.add(body.getUniqueId());
        }
        return com.shanhaii.omiyadashpanels.operations.ControllerTrainIdentity.all().stream()
            .filter(responder -> responder != null && !responder.isRemoved() && responder.getLevel() != null)
            .filter(responder -> {
                try {
                    SubLevel body = Sable.HELPER.getContaining(responder);
                    return body != null && ids.contains(body.getUniqueId());
                } catch (RuntimeException ignored) {
                    return false;
                }
            })
            .sorted((left, right) -> Long.compare(left.getBlockPos().asLong(), right.getBlockPos().asLong()))
            .toList();
    }

    private static String consistId(List<SubLevel> bodies) {
        String joined = bodies.stream()
            .map(body -> body.getUniqueId().toString())
            .sorted()
            .reduce((left, right) -> left + "," + right)
            .orElse("empty");
        return "consist:" + UUID.nameUUIDFromBytes(joined.getBytes(StandardCharsets.UTF_8));
    }

    private record HeadChoice(AtsResponderBlockEntity responder, boolean reverse) {}

    private static HeadChoice chooseHead(
        List<PhysicsBogeyBlockEntity> bogeys,
        PhysicsBogeyGroup group,
        List<SubLevel> bodies,
        List<AtsResponderBlockEntity> responders,
        AtsResponderBlockEntity fallback
    ) {
        List<AtsResponderBlockEntity> active = responders.stream().filter(AtsResponderBlockEntity::active).toList();
        Vec3 firstPos;
        Vec3 lastPos;
        if (bogeys != null && !bogeys.isEmpty()) {
            firstPos = axleWorld(bogeys.getFirst(), true);
            lastPos = axleWorld(bogeys.getLast(), false);
        } else if (group != null && group.bogeys != null && !group.bogeys.isEmpty()) {
            firstPos = travellingWorld(group, group.getLeadingPoint(), group.getFirst());
            lastPos = travellingWorld(group, group.getTrailingPoint(), group.getLast());
        } else {
            firstPos = bodyAnchor(bodies.isEmpty() ? null : bodies.getFirst());
            lastPos = bodyAnchor(bodies.size() < 2 ? null : bodies.getLast());
            if (lastPos.equals(Vec3.ZERO)) {
                lastPos = firstPos;
            }
        }
        if (active.isEmpty()) {
            // Standby cabs can load in a different order on every restart.
            var retained=responders.stream().min(Comparator
                    .comparing((AtsResponderBlockEntity r)->r.trainNumber().isBlank())
                    .thenComparing(r->r.trainName().isBlank()).thenComparingLong(r->r.getBlockPos().asLong()));
            return new HeadChoice(retained.orElse(fallback),false);
        }
        AtsResponderBlockEntity firstHead = null;
        AtsResponderBlockEntity lastHead = null;
        for (AtsResponderBlockEntity responder : active) {
            double toFirst = distance(responder, firstPos);
            double toLast = distance(responder, lastPos);
            if (toFirst <= toLast) {
                if (firstHead == null || toFirst < distance(firstHead, firstPos)) {
                    firstHead = responder;
                }
            } else if (lastHead == null || toLast < distance(lastHead, lastPos)) {
                lastHead = responder;
            }
        }
        if (lastHead != null && firstHead == null) {
            return new HeadChoice(lastHead, true);
        }
        return new HeadChoice(firstHead != null ? firstHead : fallback, false);
    }

    private static double distance(AtsResponderBlockEntity responder, Vec3 target) {
        SubLevel body = Sable.HELPER.getContaining(responder);
        Vec3 position = SimurailResponderTrackLookup.worldPosition(body, responder.getBlockPos());
        return position.distanceToSqr(target);
    }

    private static Vec3 bodyAnchor(SubLevel body) {
        if (body == null) {
            return Vec3.ZERO;
        }
        return SimurailResponderTrackLookup.worldPosition(body, BlockPos.ZERO);
    }
}
