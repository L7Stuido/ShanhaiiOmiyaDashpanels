package jp.omiyalab.omiyasignals.rail;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.track.ITrackBlock;
import jp.omiyalab.omiyasignals.SignalRuntimeAccess;
import jp.omiyalab.omiyasignals.compat.PhysicalSignalSample;
import jp.omiyalab.omiyasignals.compat.PhysicalTrainView;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.SignalSection;
import jp.omiyalab.omiyasignals.model.SignalPoint;
import jp.omiyalab.omiyasignals.block.OmiyaSignalBlockEntity;
import jp.omiyalab.omiyasignals.model.StationZone;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** All graph and saved-data access is confined to the Minecraft server thread. */
public final class SignalSectionService {
    private final Map<String, Edge> edges = new LinkedHashMap<>();
    private final Map<String, List<Edge>> adjacency = new HashMap<>();
    private final Map<UUID, Set<String>> occupants = new HashMap<>();
    private final Set<UUID> emergencySections = new HashSet<>();
    private final Map<UUID, List<Step>> paths = new HashMap<>();
    private final Map<UUID, SignalSection> sections = new LinkedHashMap<>();
    /** Reverse index used by occupancy refreshes. Each physical edge only visits
     * the sections that actually contain a span on that edge. */
    private final Map<String, List<SectionSpan>> occupancyIndex = new HashMap<>();
    private DispatchSavedData data;
    private Map<String, Map<String, TrainOccupancy.Extent>> traffic = Map.of();
    private record DirectedSpan(UUID section, double start, double end) {}
    private record DirectionKey(String edge, String heading) {}
    private record SectionSpan(UUID section, double low, double high) {}
    private final Map<DirectionKey,List<DirectedSpan>> spansByDirection = new HashMap<>();
    private boolean topologyChanged;
    private List<StationZone> stationZones = List.of();
    private List<StationZone> smallestZonesFirst = List.of();
    private final Map<UUID, UUID> stationOwners = new HashMap<>();

    public TrackEdge trackForLoading(ServerLevel level, String id) {
        var edge = edges.get(id);
        return edge != null && edge.dimension.equals(level.dimension().location().toString()) ? edge.track : null;
    }

    private record Edge(String id, String a, String b, TrackGraph graph, TrackEdge track,
                        String dimension, List<Vec3> samples, Set<UUID> groups) {
        String other(String node) { return a.equals(node) ? b : a; }
        TrackEdge from(String node) {
            return a.equals(node) ? track : graph.getConnectionsFrom(track.node2).get(track.node1);
        }
    }
    // Interior boundaries use a billionth of the edge length measured from the
    // lexically smaller node. IDs survive graph enumeration in either direction.
    private static final int SCALE = 1_000_000_000;
    private record Step(Edge edge, String from, String to) {
        double position(String vertex) {
            if (vertex.equals(edge.a)) return edge.a.compareTo(edge.b) < 0 ? 0 : 1;
            if (vertex.equals(edge.b)) return edge.a.compareTo(edge.b) < 0 ? 1 : 0;
            return Integer.parseInt(vertex.substring(vertex.lastIndexOf('#') + 1)) / (double) SCALE;
        }
        Span span() { return new Span(edge.id, position(from), position(to)); }
        boolean increasing() { return position(from) < position(to); }
        String heading() { return increasing() == (edge.a.compareTo(edge.b)<0) ? edge.b : edge.a; }
        double low() { return Math.min(position(from), position(to)); }
        double high() { return Math.max(position(from), position(to)); }
        boolean contains(double at) {
            if (!Double.isFinite(at)) return low() == 0 && high() == 1;
            // At a shared cut the entering section owns the directed sample.
            return at >= low() && at <= high()
                    && (at == 0 || at == 1 || at != position(to));
        }
    }

    public void rebuildTopology() {
        edges.clear(); adjacency.clear(); topologyChanged = true;
        for (TrackGraph graph : Create.RAILWAYS.trackNetworks.values()) {
            for (var location : graph.getNodes()) {
                if (location.getDimension() == null) continue;
                var node = graph.locateNode(location);
                if (node == null) continue;
                for (var entry : graph.getConnectionsFrom(node).entrySet()) {
                    TrackEdge track = entry.getValue();
                    if (track.isInterDimensional() || track.getLength() <= 0) continue;
                    String id = RailIds.edge(track);
                    if (edges.containsKey(id)) continue;
                    List<Vec3> points = new ArrayList<>();
                    Set<UUID> groups = new HashSet<>();
                    int count = Math.max(1, Math.min(8192, (int) Math.ceil(track.getLength() / 2)));
                    for (int i = 0; i <= count; i++) {
                        double t = i / (double) count;
                        points.add(track.getPosition(graph, t));
                        UUID group = track.getEdgeData().getGroupAtPosition(graph, t * track.getLength());
                        if (group != null) groups.add(group);
                    }
                    // Include even very short native signal groups between boundaries.
                    List<Double> cuts = new ArrayList<>(List.of(0.0, track.getLength()));
                    for (var p : track.getEdgeData().getPoints()) cuts.add(p.getLocationOn(track));
                    cuts.sort(Double::compare);
                    for (int i = 1; i < cuts.size(); i++) {
                        UUID g = track.getEdgeData().getGroupAtPosition(graph, (cuts.get(i-1) + cuts.get(i)) / 2);
                        if (g != null) groups.add(g);
                    }
                    Edge edge = new Edge(id, RailIds.node(track.node1), RailIds.node(track.node2), graph,
                        track, location.getDimension().location().toString(), points, groups);
                    edges.put(id, edge);
                    adjacency.computeIfAbsent(edge.a, k -> new ArrayList<>()).add(edge);
                    adjacency.computeIfAbsent(edge.b, k -> new ArrayList<>()).add(edge);
                }
            }
        }
    }

    public SignalSection configure(UUID id, String name, String direction, String start, String end,
                                   List<String> selectedEdges, boolean closed, DispatchSavedData saved) {
        var request = new SignalSection(id, name, direction, start, end, selectedEdges, closed);
        return configureKeepingLabel(request, saved);
    }

    public SignalSection configure(UUID id, String name, String direction, List<String> endpoints,
                                   boolean closed, DispatchSavedData saved) {
        if (endpoints.size() < 2) throw new IllegalArgumentException("请选择至少两个不同的端点");
        var request = new SignalSection(id, name, direction, endpoints.getFirst(), endpoints.getLast(), List.of(), closed, endpoints);
        return configureKeepingLabel(request, saved);
    }

    private SignalSection configureKeepingLabel(SignalSection request, DispatchSavedData saved) {
        SignalSection existing = saved.getSignalSection(request.id());
        return configure(existing == null ? request : request.withLabel(request.name(), existing.group(), existing.color()), saved);
    }

    public SignalSection configure(SignalSection request, DispatchSavedData saved) {
        return configure(request, saved, null);
    }

    public SignalSection configure(SignalSection request, DispatchSavedData saved, String previewKey) {
        String direction = request.direction(), start = request.startNodeId(), end = request.endNodeId();
        if (!Set.of("up", "down", "both").contains(direction)) throw new IllegalArgumentException("direction must be up, down or both");
        List<String> endpoints = request.boundaries();
        List<Step> routed;
        try {
            routed = intervalPaths(endpoints, direction, null, true);
        } catch (IllegalArgumentException invalid) {
            if (previewKey != null) throw new PreviewChanged("所选区间已失效：" + invalid.getMessage());
            throw invalid;
        }
        if (previewKey != null && !previewKey.equals(previewKey(routed)))
            throw new PreviewChanged("所选端点间的路径已变化，请核对新预览后再保存");
        var section = new SignalSection(request.id(), request.name(), direction, start, end,
                routed.stream().map(s -> s.edge.id).distinct().toList(), request.closed(), endpoints, request.group(), request.color(), true);
        return saveChecked(section, routed, saved);
    }

    private SignalSection saveChecked(SignalSection section, List<Step> directed, DispatchSavedData saved) {
        for (SignalSection other : saved.signalSections()) {
            if (other.id().equals(section.id())) continue;
            List<Step> existing;
            try { existing = directedPath(other); } catch (IllegalArgumentException ignored) { continue; }
            for (Step step : directed) for (Step prior : existing) {
                if (step.edge.id.equals(prior.edge.id) && (section.bidirectional() || other.bidirectional() || step.increasing() == prior.increasing())
                        && Math.max(step.low(), prior.low()) < Math.min(step.high(), prior.high()))
                    throw new IllegalArgumentException("A section already covers this track in the same direction: " + other.name());
            }
        }
        return saved.putSignalSection(section);
    }

    private List<Step> tracksOnRoutes(String start, String end, Set<String> allowedEdges) {
        List<SignalPathGraph.Arc<Step>> arcs = new ArrayList<>();
        for (Edge edge : edges.values()) {
            if (allowedEdges != null && !allowedEdges.contains(edge.id)) continue;
            Step forward = new Step(edge, edge.a, edge.b);
            Step reverse = new Step(edge, edge.b, edge.a);
            arcs.add(new SignalPathGraph.Arc<>(edge.id, forward.from, forward.to, forward));
            arcs.add(new SignalPathGraph.Arc<>(edge.id, reverse.from, reverse.to, reverse));
        }
        var routed = SignalPathGraph.onRoutes(start, end, arcs,
                (incoming, outgoing) -> compatible(incoming.value(), outgoing.value()));
        if (routed.isEmpty()) throw new IllegalArgumentException("No connected rail path between these nodes");
        List<Step> steps = routed.stream().map(SignalPathGraph.Arc::value).toList();
        long trackCount = steps.stream().map(step -> step.edge.id).distinct().count();
        if (trackCount > 256) throw new IllegalArgumentException("A signal interval can contain at most 256 tracks");
        return steps;
    }

    private List<Step> intervalPaths(List<String> terminals, String direction, Set<String> allowed, boolean shortest) {
        return intervalPaths(terminals, direction, allowed, shortest, null);
    }
    private List<Step> intervalPaths(List<String> terminals, String direction, Set<String> allowed, boolean shortest, StationZone zone) {
        Map<String, SortedMap<Integer, String>> cuts = new HashMap<>();
        for (String vertex : terminals) {
            if (adjacency.containsKey(vertex)) continue;
            int separator = vertex.lastIndexOf('#');
            if (separator < 1) throw new IllegalArgumentException("端点轨道已失效，请刷新地图");
            String track = vertex.substring(0, separator);
            int fraction;
            try { fraction = Integer.parseInt(vertex.substring(separator + 1)); }
            catch (NumberFormatException invalid) { throw new IllegalArgumentException("端点位置无效"); }
            if (!edges.containsKey(track) || fraction <= 0 || fraction >= SCALE || !vertex.equals(track + "#" + fraction))
                throw new IllegalArgumentException("端点轨道或位置无效");
            cuts.computeIfAbsent(track, ignored -> new TreeMap<>()).put(fraction, vertex);
        }
        List<IntervalCoverage.Link> links = new ArrayList<>();
        // Stable physical edge order also makes directions on symmetric loops reproducible.
        Collection<String> trackIds = allowed == null ? edges.keySet() : allowed;
        for (String id : new TreeSet<>(trackIds)) {
            Edge edge = edges.get(id);
            if (edge == null) throw new IllegalArgumentException("区间轨道已失效");
            boolean ascending = edge.a.compareTo(edge.b) < 0;
            String previous = ascending ? edge.a : edge.b;
            int offset = 0;
            if (cuts.containsKey(id)) for (var cut : cuts.get(id).entrySet()) {
                double meters = edge.track.getLength() * ((cut.getKey() - offset) / (double) SCALE);
                links.add(new IntervalCoverage.Link(id, previous, cut.getValue(), meters));
                previous = cut.getValue();
                offset = cut.getKey();
            }
            links.add(new IntervalCoverage.Link(id, previous, ascending ? edge.b : edge.a,
                    edge.track.getLength() * ((SCALE - offset) / (double) SCALE)));
        }
        if (zone != null) links.removeIf(link -> !containedIn(new Step(edges.get(link.track()),link.from(),link.to()),zone));
        var coverage = shortest ? IntervalCoverage.shortest(links, terminals, zone == null ? 256 : Integer.MAX_VALUE) : IntervalCoverage.orient(links, terminals);
        return coverage.stream().map(link -> "down".equals(direction)
                ? new Step(edges.get(link.track()), link.to(), link.from())
                : new Step(edges.get(link.track()), link.from(), link.to())).toList();
    }

    public List<jp.omiyalab.omiyasignals.model.StationTrack.Span> berthSpans(StationZone zone, List<String> points, UUID section) {
        List<Step> steps;
        if (section == null) {
            if (points.size() != 2) throw new IllegalArgumentException("请选择两个不同的股道端点");
            steps = intervalPaths(points,"up",null,true,zone);
        } else {
            if (!zone.id().equals(stationOwners.get(section))) throw new IllegalArgumentException("信号区间未归属本站");
            steps = paths.getOrDefault(section,List.of());
            if (steps.isEmpty() || steps.stream().anyMatch(step -> !containedIn(step,zone)))
                throw new IllegalArgumentException("信号区间超出本站范围");
        }
        return steps.stream().map(Step::span).map(s -> new jp.omiyalab.omiyasignals.model.StationTrack.Span(s.edgeId,s.start,s.end)).toList();
    }

    public record Preview(List<Span> spans, long count, String previewKey) {}

    public static final class PreviewChanged extends IllegalStateException {
        PreviewChanged(String message) { super(message); }
    }

    private static String previewKey(List<Step> routed) {
        var hash = com.google.common.hash.Hashing.sha256().newHasher();
        // The canonical vertex IDs include the exact integer offsets of interior boundaries.
        routed.stream().sorted(Comparator.comparing((Step s) -> s.edge.id)
                .thenComparing(Step::from).thenComparing(Step::to)).forEach(step -> {
            for (String id : List.of(step.edge.id, step.from, step.to))
                hash.putInt(id.length()).putUnencodedChars(id);
        });
        return hash.hash().toString();
    }

    public Preview preview(List<String> endpoints) {
        return preview(endpoints, "up");
    }

    public Preview preview(List<String> endpoints, String direction) {
        if (!Set.of("up", "down", "both").contains(direction)) throw new IllegalArgumentException("direction must be up, down or both");
        var steps = intervalPaths(endpoints, direction, null, true);
        return new Preview(steps.stream().map(Step::span).toList(), steps.stream().map(step -> step.edge.id).distinct().count(), previewKey(steps));
    }

    private List<Step> directedPath(SignalSection section) {
        if (section.edgeIds().isEmpty() || section.edgeIds().size() > 256)
            throw new IllegalArgumentException("A signal interval can contain at most 256 tracks");
        if (!section.endpointIds().isEmpty())
            return intervalPaths(section.endpointIds(), section.direction(), new HashSet<>(section.edgeIds()), section.shortestPaths());
        return tracksOnRoutes(section.entryNodeId(), section.exitNodeId(), new HashSet<>(section.edgeIds()));
    }

    private boolean compatible(Step incoming, Step outgoing) {
        if (!incoming.to.equals(outgoing.from)) return false;
        if (incoming.edge.id.equals(outgoing.edge.id)) return incoming.increasing() == outgoing.increasing();
        TrackEdge a = incoming.edge.from(incoming.edge.other(incoming.heading())), b = outgoing.edge.from(outgoing.edge.other(outgoing.heading()));
        return a != null && b != null && a.getDirection(false).dot(b.getDirection(true)) > 7.0 / 8.0;
    }

    public void refresh(DispatchSavedData saved, List<PhysicalTrainView> physical) {
        data = saved; occupants.clear(); emergencySections.clear();
        List<StationZone> zones = List.copyOf(saved.stations());
        boolean zonesChanged = !stationZones.equals(zones);
        if (zonesChanged) {
            stationZones = zones;
            smallestZonesFirst = zones.stream().sorted(Comparator.comparingDouble(StationZone::area)
                    .thenComparing(StationZone::id)).toList();
        }
        boolean spansChanged = topologyChanged;
        Set<UUID> live = new HashSet<>();
        for (SignalSection section : saved.signalSections()) {
            live.add(section.id());
            SignalSection previous = sections.put(section.id(), section);
            boolean routeChanged = topologyChanged || !section.equals(previous);
            if (routeChanged) {
                spansChanged = true;
                paths.remove(section.id());
                try { paths.put(section.id(), directedPath(section)); }
                catch (IllegalArgumentException ignored) { /* Missing topology is restrictive. */ }
            }
            if (routeChanged || zonesChanged) {
                stationOwners.remove(section.id());
                List<Step> route = paths.get(section.id());
                if (route != null && !route.isEmpty()) {
                    for (StationZone zone : smallestZonesFirst) {
                        if (route.stream().allMatch(step -> containedIn(step, zone))) {
                            stationOwners.put(section.id(), zone.id());
                            break;
                        }
                    }
                }
            }
        }
        topologyChanged = false;
        sections.keySet().retainAll(live);
        spansChanged |= paths.keySet().retainAll(live);
        if (spansChanged || zonesChanged) {
            for (var zone : zones) {
                var updated = zone.tracks().stream().map(t -> {
                    if (t.sectionId() == null) return t;
                    if (!zone.id().equals(stationOwners.get(t.sectionId())) || saved.getSignalSection(t.sectionId()) == null)
                        return t.withSpans(List.of());
                    return t.withSpans(berthSpans(zone, List.of(), t.sectionId()));
                }).toList();
                if (!updated.equals(zone.tracks())) saved.putStation(zone.withTracks(updated));
            }
        }
        if (spansChanged) rebuildDirectedSpans();
        stationOwners.keySet().retainAll(live);
        if (spansChanged) rebuildOccupancyIndex();
        Map<String, Map<String, TrainOccupancy.Extent>> byEdge = new HashMap<>();
        for (var train : Create.RAILWAYS.trains.values()) {
            List<TravellingPoint> points = new ArrayList<>();
            train.forEachTravellingPointBackwards((point, gap) -> points.add(point));
            TrainOccupancy.extents(train.graph, points).forEach((edge, span) ->
                    byEdge.computeIfAbsent(edge, k -> new HashMap<>()).put(train.id.toString(), span));
        }
        for (PhysicalTrainView train : physical) {
            for (String edge : train.occupiedEdges()) byEdge.computeIfAbsent(edge, k -> new HashMap<>())
                    .put(train.id(), train.occupiedSpans().getOrDefault(edge, new TrainOccupancy.Extent(0, 1)));
        }
        Map<UUID, Set<String>> indexedOccupants = new HashMap<>();
        for (UUID id : sections.keySet()) indexedOccupants.put(id, new HashSet<>());
        for (var entry : byEdge.entrySet()) {
            for (SectionSpan span : occupancyIndex.getOrDefault(entry.getKey(), List.of())) {
                Set<String> found = indexedOccupants.get(span.section());
                if (found == null) continue;
                entry.getValue().forEach((train, extent) -> {
                    if (extent.intersects(span.low(), span.high())) found.add(train);
                });
            }
        }
        occupants.clear();
        occupants.putAll(indexedOccupants);
        traffic=byEdge;
        updateEmergencies();
    }

    private void rebuildOccupancyIndex() {
        occupancyIndex.clear();
        for (var entry : paths.entrySet()) {
            for (Step step : entry.getValue()) {
                occupancyIndex.computeIfAbsent(step.edge.id, ignored -> new ArrayList<>())
                        .add(new SectionSpan(entry.getKey(), step.low(), step.high()));
            }
        }
        occupancyIndex.replaceAll((edge, spans) -> List.copyOf(spans));
    }

    private void updateEmergencies() {
        Set<UUID> nativeGroups = new HashSet<>();
        for (var stop : data.emergencyStops()) {
            if (!stop.active()) continue;
            Vec3 center = new Vec3(stop.x(), stop.y(), stop.z());
            double radiusSquared = stop.radius() * stop.radius();
            for (Edge edge : edges.values())
                if (edge.dimension.equals(stop.dimension()) && touches(edge, 0, 1, center, radiusSquared))
                    nativeGroups.addAll(edge.groups);
            paths.forEach((id, steps) -> {
                if (steps.stream().anyMatch(s -> s.edge.dimension.equals(stop.dimension())
                        && touches(s.edge, s.low(), s.high(), center, radiusSquared))) emergencySections.add(id);
            });
        }
        data.setEmergencyGroups(nativeGroups);
    }

    private static boolean containedIn(Step step, StationZone zone) {
        return step.edge.dimension.equals(zone.dimension()) && !anySegment(step.edge, step.low(), step.high(),
                (a,b) -> !zone.coversSegment(a.x, a.z, b.x, b.z));
    }

    private static boolean touches(Edge edge, double low, double high, Vec3 point, double radiusSquared) {
        return anySegment(edge, low, high, (a,b) -> segmentDistanceSquared(point, a, b) <= radiusSquared);
    }

    private static boolean anySegment(Edge edge, double low, double high, java.util.function.BiPredicate<Vec3, Vec3> test) {
        int n = edge.samples.size()-1;
        boolean flipped = edge.a.compareTo(edge.b) > 0;
        double start = n*(flipped ? 1-high : low), end = n*(flipped ? 1-low : high);
        for (int i = (int)Math.floor(start); i < Math.ceil(end) && i < n; i++) {
            Vec3 a = edge.samples.get(i), b = edge.samples.get(i+1);
            if (test.test(a.lerp(b, Math.max(0,start-i)), a.lerp(b, Math.min(1,end-i))))
                return true;
        }
        return false;
    }

    private static Set<UUID> groups(Step step) {
        if (step.low() == 0 && step.high() == 1) return step.edge.groups;
        Edge edge = step.edge;
        boolean flipped = edge.a.compareTo(edge.b) > 0;
        double length = edge.track.getLength();
        double lo = length*(flipped ? 1-step.high() : step.low()), hi = length*(flipped ? 1-step.low() : step.high());
        var cuts = new TreeSet<Double>(List.of(lo, hi));
        for (var point : edge.track.getEdgeData().getPoints()) {
            double at = point.getLocationOn(edge.track);
            if (lo < at && at < hi) cuts.add(at);
        }
        Set<UUID> result = new HashSet<>();
        double last = lo;
        for (double at : cuts) {
            if (at > last) {
                UUID group = edge.track.getEdgeData().getGroupAtPosition(edge.graph, (last+at)/2);
                if (group != null) result.add(group);
            }
            last = at;
        }
        return result;
    }

    public static double segmentDistanceSquared(Vec3 point, Vec3 a, Vec3 b) {
        Vec3 delta = b.subtract(a); double length = delta.lengthSqr();
        double t = length < 1e-10 ? 0 : Math.max(0, Math.min(1, point.subtract(a).dot(delta) / length));
        return point.distanceToSqr(a.add(delta.scale(t)));
    }

    private boolean blocked(UUID id, String excludedTrain) {
        SignalSection section = sections.get(id);
        if (section == null || !paths.containsKey(id) || section.closed() || emergencySections.contains(id)) return true;
        if (occupants.getOrDefault(id, Set.of()).stream().anyMatch(train -> !train.equals(excludedTrain))) return true;
        return paths.get(id).stream().anyMatch(s -> data.isCrossingLocked(s.edge.id)) || paths.get(id).stream().flatMap(s -> groups(s).stream()).anyMatch(g -> data.isSectionClosed(g) || data.isRouteSectionLocked(g));
    }

    private record Entry(UUID section, Step step) {}
    private static final Set<Entry> UNRESOLVED=Set.of(new Entry(null,null));

    /** Keep the actual joining span: two entrances to the same section can have different authorities. */
    private Set<Entry> successors(SignalSection section, Step last) {
        if (!section.isExit(last.to)) return Set.of();
        String turnout = data.getSwitchRoute(last.to);
        Set<Entry> entries = new LinkedHashSet<>();
        UUID selected = null;
        for (var candidate : sections.values()) {
            if (candidate.id().equals(section.id()) || !candidate.isEntry(last.to)) continue;
            var legs = paths.get(candidate.id());
            if (legs == null) return UNRESOLVED;
            for (Step leg : legs) {
                Step first = candidate.bidirectional() && leg.to.equals(last.to)
                        ? new Step(leg.edge, leg.to, leg.from) : leg;
                if (!compatible(last, first)) continue;
                if (turnout != null && !last.edge.id.equals(first.edge.id)
                        && !turnout.equals(RailIds.route(last.edge.id, first.edge.id))) continue;
                if (selected != null && !selected.equals(candidate.id())) return UNRESOLVED;
                selected = candidate.id();
                entries.add(new Entry(selected, first));
            }
        }
        if (turnout != null && entries.isEmpty()) return UNRESOLVED;
        return entries;
    }

    public int power(UUID sectionId) {
        var section=sections.get(sectionId);
        if(section==null || section.closed() || emergencySections.contains(sectionId) || !paths.containsKey(sectionId))return 9;
        Integer best=null;
        for(var step:paths.get(sectionId)){
            var aspect=reservedAspect(section,step,null);
            if(aspect!=null)best=best==null?aspect:Math.min(best,aspect);
        }
        return best!=null?best:power(sectionId,null);
    }

    private Integer reservedAspect(SignalSection section,Step step,String heading){
        for(var route:data.activeStationRoutes().values()){
            if(route.phase().equals("delay") || !route.pathEdgeIds().contains(step.edge.id))continue;
            String towards=heading!=null?heading:route.headings().size()==route.pathEdgeIds().size()
                    ?route.headings().get(route.pathEdgeIds().indexOf(step.edge.id)):"";
            if(!route.permits(step.edge.id,towards) || !section.bidirectional() && !step.heading().equals(towards))continue;
            if(route.phase().equals("occupied") && !traffic.getOrDefault(step.edge.id,Map.of()).isEmpty())return 9;
            return routePower(route,step.edge.id,route.occupyingTrainId());
        }
        return null;
    }
    private int power(UUID sectionId, String excludedTrain) {
        return power(sectionId, excludedTrain, new HashSet<>(), 2);
    }

    private int power(UUID id, String train, Set<UUID> visited, int remaining) {
        var section=sections.get(id);
        if(section==null || section.bidirectional() || blocked(id,train) || !visited.add(id))return 9;
        int aspect=0;
        if(remaining>0) for(Step last:paths.get(id)){
            for(Entry next:successors(section,last)){
                int forward=entryPower(next,train,visited,remaining-1);
                aspect=Math.max(aspect,forward-3);
            }
        }
        visited.remove(id);
        return aspect;
    }

    public String bindTrack(ServerLevel level, BlockPos pos) {
        return bindTrack(level, pos, Vec3.ZERO);
    }

    public String bindTrack(ServerLevel level, BlockPos pos, Vec3 look) {
        if (!(level.getBlockState(pos).getBlock() instanceof ITrackBlock)) return null;
        Vec3 target = Vec3.atCenterOf(pos); double best = 2.25, fraction = 0; Edge nearest = null;
        for (Edge e : edges.values()) {
            if (!e.dimension.equals(level.dimension().location().toString())) continue;
            for (int i = 1; i < e.samples.size(); i++) {
                double distance = segmentDistanceSquared(target, e.samples.get(i-1), e.samples.get(i));
                if (distance < best) {
                    best = distance; nearest = e;
                    Vec3 a = e.samples.get(i-1), v = e.samples.get(i).subtract(a);
                    double t = Math.clamp(target.subtract(a).dot(v) / Math.max(1e-16, v.lengthSqr()), 0, 1);
                    double local = (i-1+t)/(e.samples.size()-1);
                    fraction = e.a.compareTo(e.b) < 0 ? local : 1-local;
                }
            }
        }
        if (nearest == null) return null;
        String edge = nearest.id;
        double at = fraction;
        List<SignalSection> matching = sections.values().stream().filter(s -> paths.getOrDefault(s.id(), List.of()).stream()
                .anyMatch(step -> step.edge.id.equals(edge) && step.contains(at))).toList();
        if (matching.size() == 1 && !matching.getFirst().bidirectional()) return matching.getFirst().id().toString();
        if (matching.size()==1) {
            String head=nearest.track.getDirection(true).dot(look)>=0?nearest.b:nearest.a;
            return "s;"+matching.getFirst().id()+";"+edge+";"+head;
        }
        SignalSection selected = null; double bestAlignment = 0.1;
        for (SignalSection candidate : matching) for (Step step : paths.getOrDefault(candidate.id(), List.of())) {
            if (!step.edge.id.equals(edge) || !step.contains(at)) continue;
            TrackEdge directed = step.edge.from(step.edge.other(step.heading()));
            double alignment = directed.getDirection(true).dot(look);
            if (alignment > bestAlignment) { bestAlignment = alignment; selected = candidate; }
        }
        return selected == null ? null : selected.id().toString();
    }

    private void rebuildDirectedSpans() {
        spansByDirection.clear();
        paths.forEach((id, steps) -> {
            for (var step : steps) {
                addSpan(id, step);
                if (sections.get(id).bidirectional()) addSpan(id, new Step(step.edge, step.to, step.from));
            }
        });
        spansByDirection.values().forEach(list -> list.sort(Comparator.comparingDouble(DirectedSpan::start)));
    }

    private void addSpan(UUID id, Step step) {
        var key = new DirectionKey(step.edge.id, step.heading());
        double lo = step.increasing() ? step.low() : 1-step.high();
        double hi = step.increasing() ? step.high() : 1-step.low();
        spansByDirection.computeIfAbsent(key, unused -> new ArrayList<>()).add(new DirectedSpan(id, lo, hi));
    }

    /** The stop is in this block or the immediately following block along the selected turnout path. */
    public boolean withinOneSection(List<TrackEdge> path, double fromFraction, double toFraction) {
        UUID previous = null;
        int count = 0;
        for (int i=0; i<path.size(); i++) {
            var edge = path.get(i);
            var key = new DirectionKey(RailIds.edge(edge), RailIds.node(edge.node2));
            double start = i==0 ? fromFraction : 0;
            double end = i==path.size()-1 ? toFraction : 1;
            if (start > end) return false;
            double covered = start;
            for (var span : spansByDirection.getOrDefault(key,List.of())) {
                double a = Math.max(start, span.start), b = Math.min(end, span.end);
                if (b <= a) continue;
                if (Math.abs(a-covered)>1e-8) return false;
                if (!span.section.equals(previous) && ++count>2) return false;
                previous = span.section;
                covered = b;
            }
            if (covered < end-1e-8) return false;
        }
        return count>0;
    }

    public SignalRuntimeAccess.TrainSignal signalForTrain(PhysicalSignalSample sample) {
        if (sample == null || sample.edgeId() == null) return null;
        var matching=matchingSections(sample);
        if (matching.size() != 1) return null;
        SignalSection section = matching.getFirst();
        return trainSignal(section, sample, 2);
    }

    /** Stop at the entrance to the first forbidden span on this train's actual itinerary.
     * Directed spans are measured from node1, including cuts inside a Create edge.
     * Missing signals keep the existing per-edge authorisation at the current position.
     */
    public SignalRuntimeAccess.StopAhead firstStopAhead(PhysicalSignalSample train, List<TrackEdge> path,
                                                       double position, double horizon) {
        if (train == null || horizon <= 0) return null;
        double base = -position;
        for (var edge : path) {
            if (base > horizon) break;
            var key = new DirectionKey(RailIds.edge(edge), RailIds.node(edge.node2));
            for (var span : spansByDirection.getOrDefault(key, List.of())) {
                double meters = base + span.start * edge.getLength();
                if (meters > horizon) break;
                if (meters < 0) continue;
                var section = sections.get(span.section);
                var atEntry = new PhysicalSignalSample(train.trainId(), train.dimension(), key.edge, key.heading,
                        train.speed(), RailIds.fraction(edge, span.start * edge.getLength()));
                // Only direct restrictions matter here. Propagating aspects again would
                // also visit unplanned branches and repeat the full two-block search.
                if (!trainSignal(section, atEntry, 0).permitsMovement())
                    return new SignalRuntimeAccess.StopAhead(meters, key.edge, section.id().toString(), section.name());
            }
            base += edge.getLength();
        }
        return null;
    }

    private SignalRuntimeAccess.TrainSignal trainSignal(SignalSection section, PhysicalSignalSample sample, int depth) {
        String id = section.id().toString();
        var route=data.activeStationRoutes().values().stream().filter(r -> r.permits(sample.edgeId(),sample.headingNodeId()))
                .filter(r -> r.terminal()==null || !r.terminal().edge().equals(sample.edgeId())
                        || Double.isFinite(sample.fraction()) && !r.terminal().passed(sample.fraction(),sample.headingNodeId()))
                .filter(r -> !r.phase().equals("delay") && (r.occupyingTrainId().isEmpty() || r.occupyingTrainId().equals(sample.trainId())))
                .findFirst();
        if (route.isPresent()) {
            var active = route.get();
            int power = routePower(active, sample.edgeId(), sample.trainId(), depth);
            if (power == 6 && !active.couplingTarget().isEmpty()) {
                var station = data.getStation(active.stationId());
                boolean present = station != null && station.tracks().stream()
                        .filter(track -> track.id().equals(active.trackId())).flatMap(track -> track.edgeIds().stream())
                        .anyMatch(edge -> traffic.getOrDefault(edge, Map.of()).containsKey(active.couplingTarget()));
                if (!present || !sample.trainId().equals(active.occupyingTrainId()) || sample.trainId().equals(active.couplingTarget()))
                    return new SignalRuntimeAccess.TrainSignal(id, 9);
                return new SignalRuntimeAccess.TrainSignal(id, 6, active.couplingTarget());
            }
            return new SignalRuntimeAccess.TrainSignal(id, power);
        }
        boolean controlled = section.bidirectional() || data.activeStationRoutes().values().stream()
                .anyMatch(r -> r.pathEdgeIds().contains(sample.edgeId()));
        if (!controlled) {
            for (var be : jp.omiyalab.omiyasignals.block.OmiyaSignalBlockEntity.LOADED) {
                if (be.getLevel()==null || !be.getLevel().dimension().location().toString().equals(sample.dimension())) continue;
                String[] f = be.effectiveSource().split(";", -1);
                if (f.length!=4 || !Set.of("r","d").contains(f[0])) continue;
                StationZone station;
                try { station=data.getStation(UUID.fromString(f[1])); }
                catch(IllegalArgumentException malformed) {continue;}
                if (station == null) continue;
                if (f[0].equals("r") && station.approaches().stream().anyMatch(a->a.id().toString().equals(f[2]) && a.edgeId().equals(sample.edgeId()))
                        || f[0].equals("d") && station.tracks().stream().anyMatch(t->t.id().toString().equals(f[2]) && t.edgeIds().contains(sample.edgeId()))) {
                    controlled=true;
                    break;
                }
            }
        }
        return new SignalRuntimeAccess.TrainSignal(id, controlled ? 9 :
                power(section.id(), sample.trainId(), new HashSet<>(), depth));
    }

    private int routePower(jp.omiyalab.omiyasignals.model.ActiveStationRoute route,String start,String train) {
        return routePower(route,start,train,2);
    }
    private int routePower(jp.omiyalab.omiyasignals.model.ActiveStationRoute route,String start,String train,int depth) {
        int index=route.pathEdgeIds().indexOf(start);
        if(index<0 || route.phase().equals("delay")) return 9;
        for (String crossing : route.crossingEdges()) {
            if (traffic.getOrDefault(crossing,Map.of()).keySet().stream()
                    .anyMatch(id -> !id.equals(train) && !id.equals(route.occupyingTrainId()))) return 9;
        }
        for(var lock:route.switches().entrySet()) if(!lock.getValue().equals(data.getSwitchRoute(lock.getKey()))) return 9;
        var station=data.getStation(route.stationId());
        var track=station==null?null:station.tracks().stream().filter(t->t.id().equals(route.trackId())).findFirst().orElse(null);
        var berth=track==null?List.<String>of():track.edgeIds();
        if(track!=null && !route.departing(station) && berth.contains(route.pathEdgeIds().getLast())){
            for(String id:berth)for(var contact:traffic.getOrDefault(id,Map.of()).entrySet()){
                if(contact.getKey().equals(train) || contact.getKey().equals(route.occupyingTrainId())
                        || contact.getKey().equals(route.couplingTarget()))continue;
                var extent=contact.getValue();
                if(track.spans().isEmpty() || track.spans().stream().anyMatch(s->s.edgeId().equals(id)
                        && extent.intersects(Math.min(s.start(),s.end()),Math.max(s.start(),s.end()))))return 9;
            }
        }
        for(int i=index;i<route.pathEdgeIds().size();i++){
            String id=route.pathEdgeIds().get(i);
            Edge edge=edges.get(id); if(edge==null || data.isCrossingLocked(id)) return 9;
            if(edge.groups.stream().anyMatch(g->data.isSectionClosed(g)||data.isEmergencyGroup(g))) return 9;
            for(var section:sections.values()) if(section.edgeIds().contains(id) && (section.closed()||emergencySections.contains(section.id()))) return 9;
            for(String occupant:traffic.getOrDefault(id,Map.of()).keySet()){
                if(occupant.equals(train) || occupant.equals(route.occupyingTrainId())) continue;
                if(occupant.equals(route.couplingTarget()) && berth.contains(id)) continue;
                return 9;
            }
        }
        int aspect = route.source().equals("coupling") || !route.couplingTarget().isEmpty() ? 6 : 0;
        if (route.headings().size() != route.pathEdgeIds().size()) return 9;
        // A reception ends at its booked berth. Only occupancy on the reserved
        // traversal or a conflicting crossing restricts it; downstream tracks
        // beyond the stopping berth carry their own indications.
        if(depth==0 || !route.departing(station) && berth.contains(route.pathEdgeIds().getLast()))return aspect;
        String end = route.pathEdgeIds().getLast(), heading = route.headings().getLast();
        for (var section : sections.values()) for (var step : paths.getOrDefault(section.id(),List.of())) {
            if (!step.edge.id.equals(end)) continue;
            Step last = step.heading().equals(heading) ? step : section.bidirectional() ? new Step(step.edge,step.to,step.from) : null;
            if (last == null || !section.isExit(last.to)) continue;
            for (Entry next : successors(section,last)) {
                int ahead=entryPower(next,train,new HashSet<>(),depth-1);
                aspect=Math.max(aspect,ahead-3);
            }
        }
        return aspect;
    }

    /** Evaluate the signal a train would meet on this directed boundary. A public
     * indication can advertise a booked route, while a cab needs that train's authority. */
    private int entryPower(Entry entry,String train,Set<UUID> visited,int depth){
        var section=sections.get(entry.section());
        if(section==null || section.closed() || emergencySections.contains(section.id()) || visited.contains(section.id()))return 9;
        Step first=entry.step();
        boolean controlled=section.bidirectional();
        for(var route:data.activeStationRoutes().values()){
            if(!route.pathEdgeIds().contains(first.edge.id))continue;
            controlled=true;
            if(!route.permits(first.edge.id,first.heading()) || route.phase().equals("delay"))continue;
            if(train!=null && !route.occupyingTrainId().isEmpty() && !route.occupyingTrainId().equals(train))continue;
            if(route.terminal()!=null && route.terminal().edge().equals(first.edge.id)
                    && route.terminal().passed(first.position(first.from),first.heading()))continue;
            if(train==null && route.phase().equals("occupied"))continue;
            for(var contact:traffic.getOrDefault(first.edge.id,Map.of()).entrySet()){
                if(!contact.getKey().equals(train) && !contact.getKey().equals(route.couplingTarget())
                        && contact.getValue().intersects(first.low(),first.high()))return 9;
            }
            return routePower(route,first.edge.id,train,depth);
        }
        return controlled ? 9 : power(section.id(),train,visited,depth);
    }

    public SignalPoint locate(OmiyaSignalBlockEntity be){
        if(data==null || be.getLevel()==null)return null;
        String key=be.diagramSource();String[] f=key.split(";",-1);
        Collection<String> ids;
        String heading="";
        UUID sectionId=null;
        try{
            if(f.length==1){
                sectionId=UUID.fromString(key);
                var s=sections.get(sectionId);if(s==null)return null;ids=s.edgeIds();
            }else if(f.length!=4)return null;
            else if(f[0].equals("s")){sectionId=UUID.fromString(f[1]);ids=List.of(f[2]);heading=f[3];}
            else {
                var station=data.getStation(UUID.fromString(f[1]));if(station==null)return null;
                if(f[0].equals("r"))ids=station.approaches().stream().filter(a->a.id().toString().equals(f[2])).map(a->a.edgeId()).toList();
                else if(f[0].equals("d"))ids=station.tracks().stream().filter(t->t.id().toString().equals(f[2])).flatMap(t->t.edgeIds().stream()).toList();
                else return null;
            }
        }catch(IllegalArgumentException invalid){return null;}
        double radius=be.settings().radius();
        Vec3 center=be.getBlockPos().getCenter();
        var cfg=be.settings();
        Vec3 pivot=center.add(cfg.x()/16d,cfg.y()/16d,cfg.z()/16d);
        double best=Double.POSITIVE_INFINITY;
        SignalPoint found=null;
        for(String id:ids){
            Edge e=edges.get(id);
            if(e==null || !e.dimension.equals(be.getLevel().dimension().location().toString()))continue;
            var steps=sectionId==null?List.of(new Step(e,e.a,e.b)):paths.getOrDefault(sectionId,List.of());
            for(var step:steps){
                if(step.edge!=e)continue;
                var inRange=nearest(step,center);
                if(inRange.distanceSquared()>radius*radius)continue;
                var hit=center.equals(pivot)?inRange:nearest(step,pivot);
                if(hit.distanceSquared()>best)continue;
                best=hit.distanceSquared();
                String direction=heading;
                if(f.length==1 && !sections.get(sectionId).bidirectional())direction=step.heading();
                found=new SignalPoint(Long.toString(be.getBlockPos().asLong()),id,hit.fraction(),direction);
            }
        }
        return found;
    }

    private record Projection(double fraction,double distanceSquared){}
    /** Project onto the covered part of each sampled segment, including interior cuts. */
    private static Projection nearest(Step step,Vec3 center){
        var edge=step.edge;
        boolean forward=edge.a.compareTo(edge.b)<0;
        int count=edge.samples.size()-1;
        double start=(forward?step.low():1-step.high())*count;
        double end=(forward?step.high():1-step.low())*count;
        double best=Double.POSITIVE_INFINITY, fraction=0;
        for(int i=(int)Math.floor(start);i<count && i<end;i++){
            Vec3 a=edge.samples.get(i),d=edge.samples.get(i+1).subtract(a);
            double t=Math.clamp(center.subtract(a).dot(d)/Math.max(1e-12,d.lengthSqr()),Math.max(0,start-i),Math.min(1,end-i));
            double distance=center.distanceToSqr(a.add(d.scale(t)));
            if(distance<best){
                best=distance;
                fraction=(i+t)/count;
            }
        }
        return new Projection(forward?fraction:1-fraction,best);
    }

    private static final SignalRuntimeAccess.Indication STOP=new SignalRuntimeAccess.Indication(9,"");
    public SignalRuntimeAccess.Indication indication(String key) {
        return indication(key,null);
    }
    public SignalRuntimeAccess.Indication indication(String key,String block){
        if(data==null || key==null) return STOP;
        String[] fields=key.split(";",-1);
        try {
            // A selected interval mast also acts as the exact route entry. Keep it at
            // danger behind the owner until the rear has cleared the route.
            if(block!=null && (fields.length==1 || fields.length==4 && fields[0].equals("s"))){
                var active=data.activeStationRoutes().values();
                for(var route:active){
                    if(route.origin()==null || !route.origin().block().equals(block))continue;
                    var section=sections.get(UUID.fromString(fields.length==1?key:fields[1]));
                    String edge=route.origin().edge();
                    if(section==null || !section.edgeIds().contains(edge)
                            || fields.length==4 && (!edge.equals(fields[2]) || !route.permits(edge,fields[3])))return STOP;
                    if(!Set.of("set","approach").contains(route.phase()))return STOP;
                    return new SignalRuntimeAccess.Indication(routePower(route,edge,route.occupyingTrainId()),"");
                }
                if(active.stream().anyMatch(r->r.terminal()!=null && block.equals(r.terminal().block())))return STOP;
            }
            if(fields.length==1) {
                UUID id=UUID.fromString(key); var section=sections.get(id);
                return section==null || section.bidirectional()?STOP:new SignalRuntimeAccess.Indication(power(id),"");
            }
            if(fields.length!=4)return STOP;
            if(fields[0].equals("s")){
                var section=sections.get(UUID.fromString(fields[1]));
                if(section==null || !section.edgeIds().contains(fields[2]))return STOP;
                if(!section.bidirectional()){
                    for(var step:paths.getOrDefault(section.id(),List.of()))if(step.edge.id.equals(fields[2])){
                        var authority=reservedAspect(section,step,fields[3]);
                        if(authority!=null)return new SignalRuntimeAccess.Indication(authority,"");
                    }
                    return new SignalRuntimeAccess.Indication(power(section.id(),null),"");
                }
            }
            for(var r:data.activeStationRoutes().values()){
                boolean occupied=r.phase().equals("occupied");
                if(!r.phase().equals("set") && !r.phase().equals("approach") && !(occupied && fields[0].equals("s")))continue;
                if(block!=null && r.terminal()!=null && block.equals(r.terminal().block()))continue;
                if(!fields[0].equals("s") && block!=null && r.origin()!=null && !block.equals(r.origin().block()))continue;
                String edge=r.pathEdgeIds().getFirst();
                if(fields[0].equals("s")) {
                    if(!r.permits(fields[2],fields[3]))continue;
                    if(occupied && !traffic.getOrDefault(fields[2],Map.of()).isEmpty())continue;
                    edge=fields[2];
                } else {
                    boolean departing = r.departing(data.getStation(r.stationId()));
                    String origin = (departing?r.trackId():r.approachId()).toString();
                    String destination = (departing?r.approachId():r.trackId()).toString();
                    if (!fields[0].equals(departing?"d":"r") || !r.stationId().toString().equals(fields[1]) || !origin.equals(fields[2])
                            || !fields[3].equals("*") && !java.util.Arrays.asList(fields[3].split(",")).contains(destination)) continue;
                }
                var station=data.getStation(r.stationId());
                String name=station==null?"":station.tracks().stream().filter(t->t.id().equals(r.trackId())).map(t->t.name()).findFirst().orElse("");
                return new SignalRuntimeAccess.Indication(routePower(r,edge,r.occupyingTrainId()),name);
            }
        } catch(IllegalArgumentException ignored) {}
        return STOP;
    }
    public List<SignalRuntimeAccess.Source> sources(ServerLevel world,BlockPos pos,int radius) {
        List<SignalRuntimeAccess.Source> result=new ArrayList<>();
        if(data==null)return result;
        Vec3 center=pos.getCenter();
        double limit=(double)radius*radius;
        Map<String,Double> nearby=new LinkedHashMap<>();
        for(var edge:edges.values()){
            if(!edge.dimension.equals(world.dimension().location().toString()))continue;
            double distance=nearest(new Step(edge,edge.a,edge.b),center).distanceSquared();
            if(distance<=limit)nearby.put(edge.id,distance);
        }
        record SectionStep(SignalSection section,Step step){}
        Map<String,List<SectionStep>> byEdge=new HashMap<>();
        for(var section:sections.values())for(var step:paths.getOrDefault(section.id(),List.of())){
            if(nearby.containsKey(step.edge.id) && nearest(step,center).distanceSquared()<=limit)
                byEdge.computeIfAbsent(step.edge.id,unused->new ArrayList<>()).add(new SectionStep(section,step));
        }
        for(var entry:nearby.entrySet().stream().sorted(Map.Entry.comparingByValue()).toList()){
            Edge edge=edges.get(entry.getKey());
            var full = new Step(edge,edge.a,edge.b);
            var line = sourceLine(full,edge.b);
            for(var candidate:byEdge.getOrDefault(edge.id,List.of())){
                var section=candidate.section();
                var step=candidate.step();
                for(String head:section.bidirectional()?List.of(edge.a,edge.b):List.of(step.heading())){
                    var points=sourceLine(step,head);
                    result.add(new SignalRuntimeAccess.Source("s;"+section.id()+";"+edge.id+";"+head,
                            section.name()+" → "+BlockPos.containing(edge.samples.get(head.equals(edge.b)?edge.samples.size()-1:0)).toShortString(),points));
                }
            }
            for(var station:data.stations()) for(var track:station.tracks()) if(track.edgeIds().contains(edge.id)){
                String prefix="d;"+station.id()+";"+track.id()+";";
                result.add(new SignalRuntimeAccess.Source(prefix+"*",station.name()+" · "+track.name()+" → 全部出口",line));
                for(var exit:station.approaches()) result.add(new SignalRuntimeAccess.Source(prefix+exit.id(),
                        station.name()+" · "+track.name()+" → "+exit.name(),line));
            }
            for(var station:data.stations()) for(var approach:station.approaches()) if(approach.edgeId().equals(edge.id)){
                String prefix="r;"+station.id()+";"+approach.id()+";";
                result.add(new SignalRuntimeAccess.Source(prefix+"*",station.name()+" · "+approach.name()+" → 全部股道",line));
                for(var track:station.tracks()) result.add(new SignalRuntimeAccess.Source(prefix+track.id(),
                        station.name()+" · "+approach.name()+" → "+track.name(),line));
            }
        }
        return result;
    }

    private List<SignalRuntimeAccess.Vec> sourceLine(Step step, String heading) {
        var points = new ArrayList<SignalRuntimeAccess.Vec>();
        var edge = step.edge;
        double from = edge.a.compareTo(edge.b)<0 ? step.low() : 1-step.high();
        double to = from + step.high()-step.low();
        int count = Math.clamp((int)Math.ceil((to-from)*edge.track.getLength()/2),1,15);
        for (int i=0;i<=count;i++) {
            double at = from+(to-from)*i/count;
            var p=edge.track.getPosition(edge.graph,at);
            points.add(new SignalRuntimeAccess.Vec(p.x,p.y,p.z));
        }
        return heading.equals(edge.b) ? points : points.reversed();
    }

    private List<SignalSection> matchingSections(PhysicalSignalSample sample){
        return sections.values().stream().filter(s -> paths.getOrDefault(s.id(),List.of()).stream()
                .anyMatch(step->step.edge.id.equals(sample.edgeId()) && (step.heading().equals(sample.headingNodeId()) ? step.contains(sample.fraction()) : s.bidirectional() && new Step(step.edge,step.to,step.from).contains(sample.fraction())))).toList();
    }
    public SignalRuntimeAccess.SignalProblem diagnose(PhysicalSignalSample sample){
        String edge=sample.edgeId();
        var matches=matchingSections(sample);
        if(matches.isEmpty()){
            boolean configured=sections.values().stream().anyMatch(s -> paths.containsKey(s.id())
                    ? paths.get(s.id()).stream().anyMatch(step -> step.edge.id.equals(edge)
                        && (!Double.isFinite(sample.fraction()) || step.low() <= sample.fraction() && sample.fraction() <= step.high()))
                    : s.edgeIds().contains(edge));
            return new SignalRuntimeAccess.SignalProblem(configured?"此轨段已有信号区间，但当前行车方向没有有效路径。请核对区间方向和连通性。":"此轨段未配置当前行车方向的信号区间。",edge,"",false,!configured);
        }
        if(matches.size()>1)return new SignalRuntimeAccess.SignalProblem("同向信号区间重叠："+String.join("、",matches.stream().map(SignalSection::name).toList()),edge,"",false);
        var section=matches.getFirst();
        if(section.bidirectional())return new SignalRuntimeAccess.SignalProblem("此方向没有可用进路，或经由轨段已封锁、占用",edge,section.id().toString(),false);
        if(!blocked(section.id(),sample.trainId())){
            var current=section;
            var next=paths.get(current.id()).stream().flatMap(step->successors(current,step).stream())
                    .max(Comparator.comparingInt(entry->entryPower(entry,sample.trainId(),new HashSet<>(),1)))
                    .map(entry->sections.get(entry.section())).orElse(null);
            if(next==null)return new SignalRuntimeAccess.SignalProblem("无法确定前方信号区间，请核对出口道岔和相邻区间。",edge,section.id().toString(),false);
            section=next;
        }
        var id=section.id();
        String why=section.closed()?"区间已封锁":emergencySections.contains(id)?"区间有紧急停车命令":
                occupants.getOrDefault(id,Set.of()).stream().anyMatch(t->!t.equals(sample.trainId()))?"区间有其他车辆占用":
                !paths.containsKey(id)?"区间路径无效":blocked(id,sample.trainId())?"交叉轨段或闭塞分区已锁闭":"信号传播路径循环，无法取得许可";
        return new SignalRuntimeAccess.SignalProblem(section.name()+" · "+why,edge,id.toString(),false);
    }

    public List<View> views() {
        return sections.values().stream().map(s -> {
            int fallback=power(s.id(),null);
            var spans=new ArrayList<Span>();
            Integer best=null;
            for(var step:paths.getOrDefault(s.id(),List.of())){
                var span=step.span();
                var granted=reservedAspect(s,step,null);
                if(granted!=null)best=best==null?granted:Math.min(best,granted);
                spans.add(new Span(span.edgeId(),span.start(),span.end(),granted==null?fallback:granted));
            }
            var trains=occupants.getOrDefault(s.id(),Set.of());
            return new View(s.id(),s.name(),s.direction(),s.startNodeId(),s.endNodeId(),s.edgeIds(),s.boundaries(),
                    spans,s.closed(),!trains.isEmpty(),emergencySections.contains(s.id()),paths.containsKey(s.id()),
                    best==null?fallback:best,trains,s.group(),s.color(),stationOwners.get(s.id()));
        }).toList();
    }
    public record Span(String edgeId,double start,double end,Integer aspect) {
        public Span(String edgeId,double start,double end){this(edgeId,start,end,null);}
    }
    public record View(UUID id, String name, String direction, String startNodeId, String endNodeId, List<String> edgeIds,
                       List<String> endpointIds, List<Span> spans, boolean closed, boolean occupied, boolean emergency, boolean valid, int aspect, Set<String> trains, String group, String color, UUID stationId) {}
}
