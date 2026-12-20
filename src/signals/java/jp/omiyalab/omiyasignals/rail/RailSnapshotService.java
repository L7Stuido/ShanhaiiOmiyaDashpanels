package jp.omiyalab.omiyasignals.rail;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.signal.SignalBoundary;
import com.simibubi.create.content.trains.signal.SignalEdgeGroup;

import jp.omiyalab.omiyasignals.DispatchManager;
import jp.omiyalab.omiyasignals.compat.PhysicalTrainView;
import jp.omiyalab.omiyasignals.compat.SimurailBridge;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.RailLine;
import jp.omiyalab.omiyasignals.model.StationZone;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public class RailSnapshotService {
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final String OVERWORLD = Level.OVERWORLD.location().toString();

    private volatile String topologyJson = "{}";
    private volatile String stateJson = "{}";
    private volatile long topologyRevision;
    private int topologyHash;
    private volatile List<PhysicalTrainView> physicalTrains = List.of();
    private final Map<String, Set<String>> validRoutes = new HashMap<>();
    private final SignalSectionService signalSections = new SignalSectionService();

    private List<TrackSegmentView> overlaySegments = List.of();
    private Map<String,List<TrackSegmentView>> signRails = Map.of();
    public Map<String,List<TrackSegmentView>> signRails() { return signRails; }
    private List<JunctionView> overlayJunctions = List.of();
    private StateSnapshot latestState;
    private GogglesScene gogglesScene;

    public GogglesScene gogglesScene() {
        if (gogglesScene == null) gogglesScene = new GogglesScene(overlaySegments, overlayJunctions, latestState);
        return gogglesScene;
    }

    public SignalSectionService signalSections() { return signalSections; }

    public void updateSignals(MinecraftServer server, DispatchSavedData data) {
        physicalTrains = com.shanhaii.omiyadashpanels.operations.shadow.RemoteFleet.withRemote(
                server, SimurailBridge.capture(server));
        signalSections.refresh(data, physicalTrains);
    }

    public long topologyRevision() { return topologyRevision; }

    public String topologyJson() {
        return topologyJson;
    }

    public String stateJson() {
        return stateJson;
    }

    public List<PhysicalTrainView> physicalTrains() {
        return physicalTrains;
    }

    public boolean isValidRoute(String nodeId, String routeId) {
        Set<String> routes = validRoutes.get(nodeId);
        return routeId == null || routes != null && routes.contains(routeId);
    }

    public boolean placementLocksTurnout(DispatchSavedData data, String nodeId) {
        int delimiter=nodeId.indexOf('@');
        if (delimiter<=0) return false;
        var edges=new HashSet<String>();
        for (var route:validRoutes.getOrDefault(nodeId,Set.of())) {
            int separator=route.indexOf('|');
            if(separator<0)continue;
            edges.add(route.substring(0,separator));
            edges.add(route.substring(separator+1));
        }
        return !edges.isEmpty() && data.placementBlocks(nodeId.substring(0,delimiter),edges);
    }

    public void rebuildTopology() {
        signalSections.rebuildTopology();
        List<TrackSegmentView> segments = new ArrayList<>();
        List<JunctionView> junctions = new ArrayList<>();
        List<SignalView> signals = new ArrayList<>();
        Bounds bounds = new Bounds();
        Map<String, Set<String>> nextValidRoutes = new HashMap<>();

        for (TrackGraph graph : Create.RAILWAYS.trackNetworks.values()) {
            buildGraph(graph, segments, junctions, signals, bounds, nextValidRoutes);
        }

        overlaySegments = List.copyOf(segments);
        signRails = segments.stream().collect(java.util.stream.Collectors.groupingBy(TrackSegmentView::edgeId,
                java.util.stream.Collectors.toUnmodifiableList()));
        overlayJunctions = List.copyOf(junctions);
        gogglesScene = null;
        segments.removeIf(segment -> !OVERWORLD.equals(segment.dimension()));
        junctions.removeIf(junction -> !OVERWORLD.equals(junction.dimension()));
        validRoutes.clear();
        validRoutes.putAll(nextValidRoutes);
        BoundsView boundsView = bounds.toView();
        int nextHash = java.util.Objects.hash(boundsView, segments, junctions, signals);
        if (topologyRevision != 0 && nextHash == topologyHash) {
            return;
        }
        topologyHash = nextHash;
        topologyRevision++;
        topologyJson = GSON.toJson(new TopologySnapshot(
            topologyRevision, System.currentTimeMillis(), OVERWORLD,
            boundsView, segments, junctions, signals, captureNodes()
        ));
    }

    private List<NodeView> captureNodes() {
        Map<String, NodeView> nodes = new LinkedHashMap<>();
        for (TrackGraph graph : Create.RAILWAYS.trackNetworks.values()) for (var node : graph.getNodes()) {
            if (node.getDimension() == null || !OVERWORLD.equals(node.getDimension().location().toString())) continue;
            Vec3 p = node.getLocation();
            String id = RailIds.node(node);
            nodes.put(id, new NodeView(id, OVERWORLD, p.x, p.y, p.z));
        }
        return List.copyOf(nodes.values());
    }

    private void buildGraph(
        TrackGraph graph,
        List<TrackSegmentView> segments,
        List<JunctionView> junctions,
        List<SignalView> signals,
        Bounds bounds,
        Map<String, Set<String>> nextValidRoutes
    ) {
        for (var location : graph.getNodes()) {
            if (location.getDimension() == null) {
                continue;
            }
            TrackNode node = graph.locateNode(location);
            if (node == null) {
                continue;
            }
            Map<TrackNode, TrackEdge> connections = graph.getConnectionsFrom(node);
            buildJunction(graph, node, connections, junctions, nextValidRoutes);

            for (Map.Entry<TrackNode, TrackEdge> connection : connections.entrySet()) {
                TrackNode other = connection.getKey();
                if (node.getNetId() >= other.getNetId()) {
                    continue;
                }
                TrackEdge edge = connection.getValue();
                if (edge.isInterDimensional()) {
                    continue;
                }
                buildSegments(graph, edge, segments, bounds);
            }
        }

        for (SignalBoundary signal : graph.getPoints(EdgePointType.SIGNAL)) {
            TrackNode first = graph.locateNode(signal.edgeLocation.getFirst());
            TrackNode second = graph.locateNode(signal.edgeLocation.getSecond());
            if (first == null || second == null || !OVERWORLD.equals(first.getLocation().getDimension().location().toString())) {
                continue;
            }
            TrackEdge edge = graph.getConnectionsFrom(first).get(second);
            if (edge == null || edge.getLength() <= 0) {
                continue;
            }
            double distance = signal.getLocationOn(edge);
            Vec3 point = edge.getPosition(graph, Mth.clamp(distance / edge.getLength(), 0, 1));
            List<String> groups = new ArrayList<>(2);
            signal.groups.forEach(group -> {
                if (group != null) {
                    groups.add(group.toString());
                }
            });
            signals.add(new SignalView(signal.id.toString(), point.x, point.y, point.z, groups, RailIds.edge(edge),RailIds.node(first),distance/edge.getLength()));
        }
    }

    private void buildSegments(TrackGraph graph, TrackEdge edge, List<TrackSegmentView> output, Bounds bounds) {
        double length = edge.getLength();
        if (length <= 0) {
            return;
        }

        List<Double> cuts = new ArrayList<>();
        cuts.add(0.0);
        for (var point : edge.getEdgeData().getPoints()) {
            if (point instanceof SignalBoundary) {
                double distance = point.getLocationOn(edge);
                if (distance > 1.0e-4 && distance < length - 1.0e-4) {
                    cuts.add(distance);
                }
            }
        }
        cuts.add(length);
        cuts.sort(Comparator.naturalOrder());

        String edgeId = RailIds.edge(edge);
        for (int index = 0; index < cuts.size() - 1; index++) {
            double from = cuts.get(index);
            double to = cuts.get(index + 1);
            if (to - from < 1.0e-4) {
                continue;
            }
            UUID group = edge.getEdgeData().getGroupAtPosition(graph, (from + to) / 2);
            List<PointView> points = sampleEdge(graph, edge, from, to);
            String dimension = edge.node1.getLocation().getDimension().location().toString();
            if (OVERWORLD.equals(dimension)) points.forEach(point -> bounds.include(point.x(), point.z()));
            output.add(new TrackSegmentView(
                edgeId + "#" + index, edgeId, graph.id.toString(), dimension,
                group == null ? null : group.toString(), edge.getTrackMaterial().id.toString(), points,
                RailIds.node(edge.node1), RailIds.node(edge.node2), from / length, to / length, length
            ));
        }
    }

    private List<PointView> sampleEdge(TrackGraph graph, TrackEdge edge, double from, double to) {
        int sampleCount = edge.isTurn() ? Mth.clamp((int) Math.ceil((to - from) / 3.0) + 1, 3, 65) : 2;
        List<PointView> points = new ArrayList<>(sampleCount);
        for (int i = 0; i < sampleCount; i++) {
            double distance = Mth.lerp(i / (double) (sampleCount - 1), from, to);
            Vec3 point = edge.getPosition(graph, Mth.clamp(distance / edge.getLength(), 0, 1));
            points.add(new PointView(point.x, point.z, point.y));
        }
        return points;
    }

    private void buildJunction(
        TrackGraph graph,
        TrackNode node,
        Map<TrackNode, TrackEdge> connections,
        List<JunctionView> output,
        Map<String, Set<String>> nextValidRoutes
    ) {
        if (connections.size() < 3) {
            return;
        }
        List<Map.Entry<TrackNode, TrackEdge>> edges = new ArrayList<>(connections.entrySet());
        List<RouteView> routes = new ArrayList<>();
        Set<String> routeIds = new LinkedHashSet<>();

        for (int firstIndex = 0; firstIndex < edges.size(); firstIndex++) {
            Map.Entry<TrackNode, TrackEdge> first = edges.get(firstIndex);
            TrackEdge incoming = graph.getConnectionsFrom(first.getKey()).get(node);
            if (incoming == null) {
                continue;
            }
            for (int secondIndex = firstIndex + 1; secondIndex < edges.size(); secondIndex++) {
                Map.Entry<TrackNode, TrackEdge> second = edges.get(secondIndex);
                if (!geometricallyCompatible(incoming, second.getValue())) {
                    continue;
                }
                String firstEdge = RailIds.edge(first.getValue());
                String secondEdge = RailIds.edge(second.getValue());
                String routeId = RailIds.route(firstEdge, secondEdge);
                Vec3 firstPosition = first.getKey().getLocation().getLocation();
                Vec3 secondPosition = second.getKey().getLocation().getLocation();
                routes.add(new RouteView(
                    routeId, firstEdge, secondEdge,
                    coordinateLabel(firstPosition) + " / " + coordinateLabel(secondPosition)
                ));
                routeIds.add(routeId);
            }
        }

        if (routes.size() < 2) {
            return;
        }
        String nodeId = RailIds.node(node);
        Vec3 position = node.getLocation().getLocation();
        output.add(new JunctionView(nodeId, node.getLocation().getDimension().location().toString(), position.x, position.y, position.z, routes));
        if (OVERWORLD.equals(node.getLocation().getDimension().location().toString())) nextValidRoutes.put(nodeId, routeIds);
    }

    private boolean geometricallyCompatible(TrackEdge incoming, TrackEdge outgoing) {
        if (incoming.isInterDimensional() || outgoing.isInterDimensional()) {
            return true;
        }
        return incoming.getDirection(false).dot(outgoing.getDirection(true)) > 7.0 / 8.0;
    }

    private String coordinateLabel(Vec3 point) {
        return Math.round(point.x) + ", " + Math.round(point.z);
    }

    public void rebuildState(MinecraftServer server, DispatchSavedData data) {
        updateSignals(server, data);
        List<PhysicalTrainView> capturedPhysical = physicalTrains;

        Map<UUID, List<String>> physicalBySection = new HashMap<>();
        for (PhysicalTrainView train : capturedPhysical) {
            train.occupiedGroups().forEach(group ->
                physicalBySection.computeIfAbsent(group, ignored -> new ArrayList<>()).add(train.id()));
        }

        Map<UUID, List<String>> createBySection = new HashMap<>();
        for (Train train : Create.RAILWAYS.trains.values()) {
            train.occupiedSignalBlocks.keySet().forEach(group ->
                createBySection.computeIfAbsent(group, ignored -> new ArrayList<>()).add(train.id.toString()));
        }

        Map<UUID, List<UUID>> intersections = new HashMap<>();
        Set<UUID> directlyOccupied = new HashSet<>();
        for (SignalEdgeGroup group : Create.RAILWAYS.signalEdgeGroups.values()) {
            intersections.put(group.id, group.intersecting.values().stream().filter(Objects::nonNull).toList());
            if (!createBySection.getOrDefault(group.id, List.of()).isEmpty()
                || !physicalBySection.getOrDefault(group.id, List.of()).isEmpty()) {
                directlyOccupied.add(group.id);
            }
        }
        Set<UUID> effectiveOccupancy = propagateEffectiveOccupancy(intersections, directlyOccupied);
        List<SectionView> sections = new ArrayList<>();
        for (SignalEdgeGroup group : Create.RAILWAYS.signalEdgeGroups.values()) {
            List<String> createTrains = createBySection.getOrDefault(group.id, List.of());
            List<String> physics = physicalBySection.getOrDefault(group.id, List.of());
            boolean occupied = data.isEmergencyGroup(group.id)
                || effectiveOccupancy.contains(group.id);
            sections.add(new SectionView(
                group.id.toString(), color(group), occupied, group.reserved != null,
                data.isSectionClosed(group.id), data.isRouteSectionLocked(group.id), createTrains, physics, data.isEmergencyGroup(group.id)
            ));
        }


        List<TrainView> trains = new ArrayList<>();
        for (Train train : Create.RAILWAYS.trains.values()) {
            TrainView view = captureCreateTrain(train, data);
            if (view != null) {
                trains.add(view);
            }
        }
        for (PhysicalTrainView train : capturedPhysical) {
            trains.add(new TrainView(
                train.id(), "physics", train.name(), train.driverName(), train.dimension(),
                train.x(), train.y(), train.z(), train.speed(), "physical", data.getTrainGroup(train.id()),
                train.edgeId(), train.headingNodeId(), train.trainNumber(), train.color(), train.atsActive(),
                train.cars().stream().map(car -> new CarView(
                    car.x(), car.y(), car.z(),
                    car.frontX(), car.frontY(), car.frontZ(),
                    car.backX(), car.backY(), car.backZ()
                )).toList(),
                train.headX(), train.headY(), train.headZ(), train.tailX(), train.tailY(), train.tailZ()
            ));
        }

        List<PlayerView> players = new ArrayList<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            players.add(new PlayerView(
                player.getUUID().toString(), player.getGameProfile().getName(),
                player.level().dimension().location().toString(),
                player.getX(), player.getY(), player.getZ()
            ));
        }

        Collection<StationZone> stations = data.stations();
        Collection<RailLine> lines = data.lines();
        Map<String,String> automaticTrains=new HashMap<>();
        var activeRoutes=List.copyOf(data.activeStationRoutes().values());
        var sources=activeRoutes.stream().map(r->r.source()).collect(java.util.stream.Collectors.toSet());
        if(!sources.isEmpty())for(var run:com.shanhaii.omiyadashpanels.operations.RailwayOperations.get(server).runs()){
            String source="run:"+run.id;
            if(sources.contains(source))automaticTrains.put(source,run.trainNumber);
        }
        latestState = new StateSnapshot(
            topologyRevision, server.getTickCount(), System.currentTimeMillis(),
            sections, trains, players, stations, lines, data.switchRoutes(),
            activeRoutes,Map.copyOf(automaticTrains),
            new CountView(topologyCount(), sections.size(), trains.size(), players.size(), stations.size(), lines.size()),
            signalSections.views(), data.emergencyStops(), data.timetable(), data.logs(),data.layouts(),
            jp.omiyalab.omiyasignals.block.OmiyaSignalBlockEntity.LOADED.stream().filter(be->be.getLevel()!=null && be.getLevel().getServer()==server).map(be->new HeadView(be.getLevel().dimension().location().toString(),be.getBlockPos().getX(),be.getBlockPos().getY(),be.getBlockPos().getZ(),be.diagramSource(),be.settings().head(),be.power(),be.destination(),be.settings().number(),be.getBlockState().getValue(jp.omiyalab.omiyasignals.block.OmiyaSignalBlock.FACING).toYRot()+be.settings().yaw(),signalSections.locate(be),be.effectiveSource().startsWith("m;"))).toList()
        );
        stateJson = GSON.toJson(latestState);
        gogglesScene = null;
    }


    private int topologyCount() {
        int count = 0;
        for (TrackGraph graph : Create.RAILWAYS.trackNetworks.values()) {
            count += graph.getNodes().size();
        }
        return count;
    }

    static Set<UUID> propagateEffectiveOccupancy(
        Map<UUID, ? extends Collection<UUID>> intersections,
        Set<UUID> directlyOccupied
    ) {
        Map<UUID, Set<UUID>> reverse = new HashMap<>();
        for (var entry : intersections.entrySet()) {
            for (UUID child : entry.getValue()) {
                if (child != null) reverse.computeIfAbsent(child, ignored -> new HashSet<>()).add(entry.getKey());
            }
        }
        Set<UUID> effective = new HashSet<>(directlyOccupied);
        ArrayDeque<UUID> pending = new ArrayDeque<>(directlyOccupied);
        while (!pending.isEmpty()) {
            UUID occupied = pending.removeFirst();
            for (UUID parent : reverse.getOrDefault(occupied, Set.of())) {
                if (effective.add(parent)) pending.addLast(parent);
            }
        }
        return effective;
    }

    public boolean hasTrain(String trainId) {
        return Create.RAILWAYS.trains.values().stream().anyMatch(train -> train.id.toString().equals(trainId))
            || physicalTrains.stream().anyMatch(train -> train.id().equals(trainId));
    }


    private TrainView captureCreateTrain(Train train, DispatchSavedData data) {
        if (train.graph == null || train.carriages.isEmpty()) {
            return null;
        }
        Carriage carriage = train.carriages.getFirst();
        TravellingPoint point = carriage.getLeadingPoint();
        if (point == null || point.edge == null || point.node1 == null || point.node2 == null) {
            return null;
        }
        Vec3 position = point.getPosition(train.graph);
        String state = train.derailed ? "derailed"
            : train.navigation.waitingForSignal != null ? "signal"
            : Math.abs(train.speed) < 1.0e-4 ? "stopped" : "moving";
        return new TrainView(
            train.id.toString(), "create", train.name.getString(), "",
            point.node1.getLocation().getDimension().location().toString(),
            position.x, position.y, position.z, train.speed, state, data.getTrainGroup(train.id.toString()),
            RailIds.edge(point.edge), RailIds.node(train.speed < 0 ? point.node1 : point.node2),
            "", "", false, List.of(new CarView(
                position.x, position.y, position.z,
                position.x, position.y, position.z,
                position.x, position.y, position.z
            )), position.x, position.y, position.z, position.x, position.y, position.z
        );
    }

    private String color(SignalEdgeGroup group) {
        return String.format("#%06X", group.color.get().getRGB() & 0xFFFFFF);
    }

    public record PointView(double x, double z, double y) {
    }

    public record BoundsView(double minX, double minZ, double maxX, double maxZ) {
    }

    public record TrackSegmentView(
        String id,
        String edgeId,
        String graphId,
        String dimension,
        String groupId,
        String material,
        List<PointView> points,
        String fromNodeId,
        String toNodeId,
        double startFraction,
        double endFraction,
        double edgeLength
    ) {
    }

    public record RouteView(String id, String firstEdgeId, String secondEdgeId, String label) {
    }

    public record JunctionView(
        String id,
        String dimension,
        double x,
        double y,
        double z,
        List<RouteView> routes
    ) {
    }

    public record SignalView(String id, double x, double y, double z, List<String> groups,String edgeId,String fromNodeId,double fraction) {
    }

    public record TopologySnapshot(
        long revision,
        long generatedAt,
        String dimension,
        BoundsView bounds,
        List<TrackSegmentView> segments,
        List<JunctionView> junctions,
        List<SignalView> signals,
        List<NodeView> nodes
    ) {
    }

    public record SectionView(
        String id,
        String color,
        boolean occupied,
        boolean reserved,
        boolean closed,
        boolean routeLocked,
        List<String> createTrains,
        List<String> physicalTrains,
        boolean emergency
    ) {
    }

    public record CarView(
        double x,
        double y,
        double z,
        double frontX,
        double frontY,
        double frontZ,
        double backX,
        double backY,
        double backZ
    ) {
    }

    public record TrainView(
        String id,
        String type,
        String name,
        String driverName,
        String dimension,
        double x,
        double y,
        double z,
        double speed,
        String state,
        String group,
        String edgeId,
        String headingNodeId,
        String trainNumber,
        String color,
        boolean atsActive,
        List<CarView> cars,
        double headX,
        double headY,
        double headZ,
        double tailX,
        double tailY,
        double tailZ
    ) {
    }

    public record PlayerView(String id, String name, String dimension, double x, double y, double z) {
    }

    public record CountView(int nodes, int sections, int trains, int players, int stations, int lines) {
    }

    public record HeadView(String dimension,int x,int y,int z,String source,String head,int power,String destination,String number,float yaw,jp.omiyalab.omiyasignals.model.SignalPoint point,boolean repeater) {}
    public record StateSnapshot(
        long topologyRevision,
        long serverTick,
        long generatedAt,
        List<SectionView> sections,
        List<TrainView> trains,
        List<PlayerView> players,
        Collection<StationZone> stations,
        Collection<RailLine> lines,
        Map<String, String> switches,
        Collection<jp.omiyalab.omiyasignals.model.ActiveStationRoute> activeStationRoutes, Map<String,String> automaticTrains,
        CountView counts,
        List<SignalSectionService.View> signalSections,
        Collection<DispatchSavedData.EmergencyStop> emergencyStops,
        Collection<jp.omiyalab.omiyasignals.model.TimetableEntry> timetable,
        Collection<jp.omiyalab.omiyasignals.model.DispatchLogEntry> logs, Map<UUID,jp.omiyalab.omiyasignals.model.YardLayout> layouts,List<HeadView> waysideHeads
    ) {
    }

    public record NodeView(String id, String dimension, double x, double y, double z) {}

    private static final class Bounds {
        private double minX = Double.POSITIVE_INFINITY;
        private double minZ = Double.POSITIVE_INFINITY;
        private double maxX = Double.NEGATIVE_INFINITY;
        private double maxZ = Double.NEGATIVE_INFINITY;

        void include(double x, double z) {
            minX = Math.min(minX, x);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxZ = Math.max(maxZ, z);
        }

        BoundsView toView() {
            if (!Double.isFinite(minX)) {
                return new BoundsView(-128, -128, 128, 128);
            }
            return new BoundsView(minX, minZ, maxX, maxZ);
        }
    }
}
