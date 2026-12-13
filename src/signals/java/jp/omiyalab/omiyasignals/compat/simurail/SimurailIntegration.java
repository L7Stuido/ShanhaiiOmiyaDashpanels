package jp.omiyalab.omiyasignals.compat.simurail;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyAxle;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyGroup;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackGraph;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import jp.omiyalab.omiyasignals.block.AtsResponderBlockEntity;
import jp.omiyalab.omiyasignals.compat.PhysicalTrainProvider;
import jp.omiyalab.omiyasignals.compat.PhysicalTrainView;
import jp.omiyalab.omiyasignals.compat.SimurailSignalHook;
import jp.omiyalab.omiyasignals.rail.RailIds;
import jp.omiyalab.omiyasignals.rail.TrainOccupancy;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.phys.Vec3;

public class SimurailIntegration implements PhysicalTrainProvider {
    public SimurailIntegration() {
        var probe = new com.simibubi.create.content.trains.signal.SignalEdgeGroup(UUID.randomUUID());
        if (!(probe instanceof SimurailSignalHook hook) || !hook.omiya$simurailSignalHookLoaded()) {
            throw new IllegalStateException("SimuRail signal hook was not applied");
        }
    }

    @Override
    public List<PhysicalTrainView> capture(MinecraftServer server) {
        List<AtsResponderBlockEntity> responders = new ArrayList<>(com.shanhaii.omiyadashpanels.operations.ControllerTrainIdentity.all());
        List<PhysicalTrainView> result = new ArrayList<>();
        Map<UUID,String> reportedNumbers=new HashMap<>();
        Set<UUID> seenBodies = new LinkedHashSet<>();
        for (AtsResponderBlockEntity responder : responders) {
            if (responder == null || responder.isRemoved() || responder.getLevel() == null
                || responder.getLevel().isClientSide() || responder.getLevel().getServer() != server) {
                continue;
            }
            SubLevel body = Sable.HELPER.getContaining(responder);
            if (body == null || body.isRemoved() || seenBodies.contains(body.getUniqueId())) continue;
            SimurailConsist.Snapshot consist;
            try {
                consist = SimurailConsist.of(body, responder);
            } catch (RuntimeException | LinkageError ignored) {
                continue;
            }
            PhysicalTrainView view = captureConsist(consist);
            if (view != null) {
                consist.bodies().forEach(member -> seenBodies.add(member.getUniqueId()));
                result.add(view);
                var head=consist.identity();
                String report="";
                if(head.active() && !com.shanhaii.omiyadashpanels.operations.ControllerTrainIdentity.isPanelIdentity(head))
                    report=head.trainNumber();
                else {
                    var numbers=consist.responders().stream().filter(r->r.active() &&
                            !com.shanhaii.omiyadashpanels.operations.ControllerTrainIdentity.isPanelIdentity(r))
                            .map(AtsResponderBlockEntity::trainNumber).filter(n->!n.isBlank()).distinct().limit(2).toList();
                    if(numbers.size()==1)report=numbers.getFirst();
                }
                if(!report.isBlank())for(var member:consist.bodies())reportedNumbers.put(member.getUniqueId(),report);
            }
        }
        com.shanhaii.omiyadashpanels.operations.ControllerTrainIdentity.updateConsistNumbers(reportedNumbers);
        return result;
    }

    private PhysicalTrainView captureConsist(SimurailConsist.Snapshot consist) {
        AtsResponderBlockEntity identity = consist.identity();
        if (identity == null) {
            return null;
        }
        SubLevel identityBody = Sable.HELPER.getContaining(identity);
        if (identityBody == null || identityBody.isRemoved()) {
            return null;
        }
        SimurailResponderTrackLookup.Sample sample =
            SimurailResponderTrackLookup.locate(identityBody, identity.getBlockPos());
        try {
            PhysicalTrainView captured = captureConsistBogeys(consist, consist.group(), identity, identityBody, sample);
            if (captured != null) {
                return captured;
            }
        } catch (RuntimeException | LinkageError ignored) {
        }
        return captureResponder(consist, identity, identityBody, sample);
    }

    private PhysicalTrainView captureConsistBogeys(
        SimurailConsist.Snapshot consist,
        PhysicsBogeyGroup group,
        AtsResponderBlockEntity identity,
        SubLevel identityBody,
        SimurailResponderTrackLookup.Sample responderSample
    ) {
        if ((group == null || group.bogeys == null || group.bogeys.isEmpty())
            && (consist.bogeys() == null || consist.bogeys().isEmpty())) {
            return null;
        }
        List<PhysicsBogeyBlockEntity> bogeys = consist.bogeys() == null || consist.bogeys().isEmpty()
            ? (group == null ? List.of() : group.bogeys) : consist.bogeys();
        if (bogeys.isEmpty()) {
            return null;
        }
        PhysicsBogeyBlockEntity motion = bogeys.getFirst();
        double speed = 0;
        try {
            speed = motion.visualSpeed;
            if (group != null) {
                speed = group.getFirst().visualSpeed * (group.isFirstReversed() ? -1 : 1);
            }
        } catch (RuntimeException ignored) {
        }
        if (consist.reverse()) {
            speed = -speed;
        }
        TravellingPoint movementPoint = null;
        try {
            if (group != null) {
                movementPoint = speed < 0 ? group.getTrailingPoint() : group.getLeadingPoint();
                if (consist.reverse()) {
                    movementPoint = speed < 0 ? group.getLeadingPoint() : group.getTrailingPoint();
                }
            } else {
                movementPoint = SimurailConsist.axleWorld(motion, true) == null ? null : motion.getAxle(true).getTrackPoint();
            }
        } catch (RuntimeException ignored) {
        }

        Set<UUID> occupied = new LinkedHashSet<>();
        Set<String> occupiedEdges = new LinkedHashSet<>();
        var spans = new java.util.LinkedHashMap<String,TrainOccupancy.Extent>();
        var byBody = new java.util.LinkedHashMap<SubLevel,List<com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity>>();
        for (var bogey : bogeys) {
            byBody.computeIfAbsent(Sable.HELPER.getContaining(bogey), ignored -> new ArrayList<>()).add(bogey);
            collectOccupied(occupied, occupiedEdges, bogey.getAxle(true));
            collectOccupied(occupied, occupiedEdges, bogey.getAxle(false));
        }
        for (var car : byBody.entrySet()) {
            var points = new ArrayList<TravellingPoint>();
            TrackGraph graph = null;
            for (var bogey : car.getValue()) {
                for (boolean front : List.of(true,false)) {
                    var axle = bogey.getAxle(front);
                    points.add(axle.getTrackPoint());
                    if (graph == null) graph = axle.getTrackGraph();
                }
            }
            TrainOccupancy.extents(graph,points).forEach((id,span)->spans.merge(id,span,TrainOccupancy.Extent::union));
            // Only bridge the nearest axles across a real mechanical or trainline link.
            for (var peer : consist.neighbors().getOrDefault(car.getKey(),Set.of())) {
                if (car.getKey().getUniqueId().compareTo(peer.getUniqueId()) >= 0 || !byBody.containsKey(peer)) continue;
                TravellingPoint left=null,right=null;
                double nearest=Double.POSITIVE_INFINITY;
                for (var a : car.getValue()) for (var b : byBody.get(peer))
                    for (boolean af : List.of(true,false)) for (boolean bf : List.of(true,false)) {
                        var x=a.getAxle(af); var y=b.getAxle(bf);
                        if(graph==null || x.getTrackGraph()!=graph || y.getTrackGraph()!=graph
                                || x.getTrackPoint()==null || y.getTrackPoint()==null)continue;
                        double d=SimurailConsist.axleWorld(a,af).distanceToSqr(SimurailConsist.axleWorld(b,bf));
                        if(d<nearest){ nearest=d;left=x.getTrackPoint();right=y.getTrackPoint(); }
                    }
                if(left!=null)TrainOccupancy.extents(graph,List.of(left,right))
                        .forEach((id,span)->spans.merge(id,span,TrainOccupancy.Extent::union));
            }
        }
        occupiedEdges.addAll(spans.keySet());
        // A body-mounted responder can project onto the adjacent platform road or throat.
        // Once axle contacts are available only those contacts define physical occupancy.
        if (occupiedEdges.isEmpty() && responderSample != null) {
            occupiedEdges.add(responderSample.edgeId());
            occupied.addAll(responderSample.groups());
            spans.merge(responderSample.edgeId(), TrainOccupancy.Extent.point(RailIds.fraction(responderSample.edge(),
                    responderSample.position())), TrainOccupancy.Extent::union);
        }

        PhysicsBogeyBlockEntity headBogey = consist.reverse() ? bogeys.getLast() : bogeys.getFirst();
        PhysicsBogeyBlockEntity tailBogey = consist.reverse() ? bogeys.getFirst() : bogeys.getLast();
        Vec3 head = SimurailConsist.axleWorld(headBogey, !consist.reverse());
        Vec3 tail = SimurailConsist.axleWorld(tailBogey, consist.reverse());
        List<List<PhysicsBogeyBlockEntity>> groupedCars = SimurailConsist.carsFromBogeys(bogeys);
        if (consist.reverse()) {
            groupedCars = groupedCars.reversed();
        }
        List<PhysicalTrainView.PhysicalCarView> cars = new ArrayList<>();
        for (List<PhysicsBogeyBlockEntity> carBogeys : groupedCars) {
            cars.add(SimurailConsist.carFromBogeys(carBogeys, consist.reverse()));
        }
        if (cars.isEmpty()) {
            cars.add(new PhysicalTrainView.PhysicalCarView(
                head.x, head.y, head.z, head.x, head.y, head.z, tail.x, tail.y, tail.z));
        }

        String dimension = identityBody.getLevel() == null
            ? "minecraft:overworld"
            : identityBody.getLevel().dimension().location().toString();
        String headingNode = movementPoint != null && movementPoint.node1 != null && movementPoint.node2 != null
            ? RailIds.node(speed < 0 ? movementPoint.node1 : movementPoint.node2)
            : null;
        String edgeId = movementPoint != null && movementPoint.edge != null ? RailIds.edge(movementPoint.edge) : null;
        if (edgeId == null && responderSample != null) {
            edgeId = responderSample.edgeId();
            headingNode = responderSample.headingNodeId();
        }
        return view(consist, identity, dimension, head, tail, speed, edgeId, headingNode, occupied, occupiedEdges, spans, cars);
    }

    private PhysicalTrainView captureResponder(
        SimurailConsist.Snapshot consist,
        AtsResponderBlockEntity identity,
        SubLevel identityBody,
        SimurailResponderTrackLookup.Sample sample
    ) {
        Vec3 position = SimurailResponderTrackLookup.worldPosition(identityBody, identity.getBlockPos());
        String dimension = identityBody.getLevel() == null ? "unknown" : identityBody.getLevel().dimension().location().toString();
        Set<UUID> occupied = sample == null ? Set.of() : sample.groups();
        Set<String> occupiedEdges = sample == null ? Set.of() : Set.of(sample.edgeId());
        double speed = sample == null
            ? SimurailResponderTrackLookup.speedMagnitude(identityBody, identity.getBlockPos())
            : sample.speed();
        List<PhysicalTrainView.PhysicalCarView> cars = consist.bodies().stream()
            .map(body -> SimurailConsist.car(body, identity, null))
            .toList();
        if (cars.isEmpty()) {
            cars = List.of(new PhysicalTrainView.PhysicalCarView(position.x, position.y, position.z));
        }
        return view(consist, identity, dimension, position, position, speed,
            sample == null ? null : sample.edgeId(),
            sample == null ? null : sample.headingNodeId(),
            occupied, occupiedEdges, sample == null ? java.util.Map.of() : java.util.Map.of(sample.edgeId(),
                    TrainOccupancy.Extent.point(RailIds.fraction(sample.edge(), sample.position()))), cars);
    }

    private PhysicalTrainView view(
        SimurailConsist.Snapshot consist,
        AtsResponderBlockEntity identity,
        String dimension,
        Vec3 head,
        Vec3 tail,
        double speed,
        String edgeId,
        String headingNodeId,
        Set<UUID> occupied,
        Set<String> occupiedEdges,
        java.util.Map<String, TrainOccupancy.Extent> spans,
        List<PhysicalTrainView.PhysicalCarView> cars
    ) {
        boolean active = identity.active();
        String number=identity.trainNumber();
        String driver = identity.driverName();
        for (var body : consist.bodies()) {
            if (!(body.getLevel() instanceof net.minecraft.server.level.ServerLevel level)) continue;
            var activeCab = com.shanhaii.dashpanels.reverser.content.CouplingPanels.loaded(level).stream()
                    .flatMap(panel -> panel.getModules().values().stream())
                    .filter(com.shanhaii.dashpanels.reverser.content.TrainControlModule.class::isInstance)
                    .map(com.shanhaii.dashpanels.reverser.content.TrainControlModule.class::cast)
                    .filter(c -> com.shanhaii.dashpanels.reverser.content.CouplingPanels.body(c) == body
                            && c.status() == com.shanhaii.dashpanels.reverser.content.TrainControlModule.TRANSMITTING)
                    .findFirst();
            if (activeCab.isPresent()) {
                var cab=activeCab.get();
                driver=cab.currentDriver();
                if(cab.mixedNumbers())number=cab.trainNumber.get();
                break;
            }
        }
        String name=identity.trainName().isBlank()?number:identity.trainName();
        return new PhysicalTrainView(
            consist.id(), consist.ticketOwner(), name, driver, number,
            SimurailConsist.displayColor(identity), active, dimension,
            head.x, head.y, head.z, speed, edgeId, headingNodeId, edgeId,
            head.x, head.y, head.z, tail.x, tail.y, tail.z,
            cars, occupied, occupiedEdges, spans
        );
    }

    private void collectOccupied(Set<UUID> occupied, Set<String> occupiedEdges, PhysicsBogeyAxle axle) {
        TrackGraph graph = axle.getTrackGraph();
        TravellingPoint point = axle.getTrackPoint();
        if (graph == null || point == null || point.edge == null) {
            return;
        }
        occupiedEdges.add(RailIds.edge(point.edge));
        UUID groupId = point.edge.getEdgeData().getGroupAtPosition(graph, point.position);
        if (groupId != null && Create.RAILWAYS.signalEdgeGroups.containsKey(groupId)) {
            occupied.add(groupId);
        }
    }
}
