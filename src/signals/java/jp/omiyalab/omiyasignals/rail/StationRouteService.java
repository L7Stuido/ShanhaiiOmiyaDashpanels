package jp.omiyalab.omiyasignals.rail;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.signal.SignalBoundary;
import com.simibubi.create.content.trains.signal.SignalEdgeGroup;

import jp.omiyalab.omiyasignals.DispatchManager;
import jp.omiyalab.omiyasignals.compat.PhysicalTrainView;
import jp.omiyalab.omiyasignals.data.DispatchLog;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.ActiveStationRoute;
import jp.omiyalab.omiyasignals.model.StationApproach;
import jp.omiyalab.omiyasignals.model.StationTrack;
import jp.omiyalab.omiyasignals.model.SignalPoint;
import jp.omiyalab.omiyasignals.model.StationZone;
import jp.omiyalab.omiyasignals.model.TimetableEntry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.phys.Vec3;

public class StationRouteService {
    private static final Map<DispatchSavedData, Map<UUID,Long>> REQUESTED = new java.util.WeakHashMap<>();
    private long lastGeometryAttempt = -1;
    private final Map<UUID, Long> autoLastSeen = new HashMap<>();

    public ActiveStationRoute openRoute(
        DispatchSavedData data,
        UUID stationId,
        UUID approachId,
        UUID trackId,
        String source
    ) {
        return openRoute(data, stationId, approachId, trackId, source, 0);
    }

    public ActiveStationRoute openRoute(
        DispatchSavedData data,
        UUID stationId,
        UUID approachId,
        UUID trackId,
        String source,
        long tick
    ) {
        return prepareRoute(data,stationId,approachId,trackId,source,tick,null,true);
    }
    public ActiveStationRoute prepareRoute(DispatchSavedData data,UUID stationId,UUID approachId,UUID trackId,
            String source,long tick,List<String> expected,boolean commit) {
        return prepareRoute(data,stationId,approachId,trackId,source,tick,expected,commit,null,null);
    }

    public ActiveStationRoute prepareRoute(DispatchSavedData data,UUID stationId,UUID approachId,UUID trackId,
            String source,long tick,List<String> expected,boolean commit,SignalPoint origin,SignalPoint terminal) {
        StationZone station=data.getStation(stationId);
        if(station==null)throw new IllegalArgumentException("车站不存在");
        StationApproach approach=station.approaches().stream().filter(a->a.id().equals(approachId)).findFirst().orElse(null);
        StationTrack track=station.tracks().stream().filter(t->t.id().equals(trackId)).findFirst().orElse(null);
        if(origin==null && terminal==null && (approach==null || track==null))throw new IllegalArgumentException("入口或股道不存在");
        boolean departure = source.equals("departure");
        if (track != null && track.edgeIds().isEmpty()) throw new IllegalArgumentException("股道范围失效，请重新选择本站信号区间");
        String start=origin!=null?origin.edge():departure && track!=null?track.edgeIds().getFirst():approach!=null?approach.edgeId():null;
        List<String> targets=terminal!=null?List.of(terminal.edge()):departure && approach!=null?List.of(approach.edgeId()):track!=null?track.edgeIds():List.of();
        if(start==null || targets.isEmpty())throw new IllegalArgumentException("请选择始端和终端");
        Set<String> unavailable=new HashSet<>();
        Map<String,String> fixedTurnouts=new HashMap<>();
        for(var r:data.activeStationRoutes().values()){
            if(r.stationId().equals(stationId)&&r.approachId().equals(approachId)&&r.trackId().equals(trackId)&&r.source().equals(source) && (origin==null || origin.equals(r.origin())) && java.util.Objects.equals(terminal,r.terminal())
                    && (expected==null || expected.equals(r.pathEdgeIds()))
                    && (r.phase().equals("set") || r.phase().equals("approach"))) return r;
            unavailable.addAll(r.pathEdgeIds());unavailable.addAll(r.crossingEdges());
            fixedTurnouts.putAll(r.switches());
        }
        var traffic = TRAFFIC.getOrDefault(data,List.of());
        var waiting = departure && track != null ? traffic.stream().filter(t -> overlaps(track,t)).toList() : List.<TrainPosition>of();
        var owner = waiting.size() == 1 && outside(track,waiting.getFirst()) == null ? waiting.getFirst() : null;
        for(var t:traffic)for(String edge:t.occupiedEdges()){
            if (t == owner && track.edgeIds().contains(edge)) continue;
            if(!edge.equals(start) && !(source.equals("coupling") && targets.contains(edge))) unavailable.add(edge);
        }
        List<String> starts = List.of(start);
        if (departure && origin == null && track != null) {
            starts = track.edgeIds();
            if (approach != null) {
                var heads = boundHeads("d;" + station.id() + ";" + track.id() + ";", approach.id().toString());
                if (!heads.isEmpty()) starts = heads.stream().map(SignalPoint::edge).distinct().toList();
            }
        }
        RoutePlan plan=null;
        for(boolean fallback:List.of(false,true)){
            double best=Double.POSITIVE_INFINITY;
            for(String entry:starts){
                var candidate=findRoute(station,entry,targets,fallback?Set.of():unavailable,fallback?Map.of():fixedTurnouts,origin,terminal);
                if(candidate!=null){
                    double length=0;
                    for(String edge:candidate.pathEdgeIds())length+=findEdge(edge).edge().getLength();
                    if(length<best){plan=candidate;best=length;}
                }
            }
            if(plan!=null)break;
        }
        if(plan==null)throw new IllegalArgumentException("所选端点之间没有方向匹配的站内经由");
        if(expected!=null&&!plan.pathEdgeIds().equals(expected))throw new IllegalArgumentException("预览经由已变化，请重新选择股道");
        return reserve(data,stationId,approachId,trackId,source,tick,plan,null,commit,source.equals("coupling"),null,origin,terminal);
    }

    public static final class RouteBlocked extends IllegalArgumentException {
        public final com.shanhaii.omiyadashpanels.operations.RailwayOperations.Issue issue;
        RouteBlocked(String message,String edge,String node,UUID station,String owner){
            super(message);
            issue=new com.shanhaii.omiyadashpanels.operations.RailwayOperations.Issue("进路",edge,node,"",station==null?"":station.toString(),owner);
        }
    }
    /** Reserve the directed portion of this itinerary that the train is approaching. */
    public void lineAutomatic(DispatchSavedData data,TrackGraph graph,List<TrackEdge> itinerary,
            com.shanhaii.omiyadashpanels.operations.RailwayOperations.Run run,long tick,String trainId,double horizon,double startPosition) {
        lineAutomatic(data,graph,itinerary,run,tick,trainId,horizon,startPosition,null);
    }

    public void lineAutomatic(DispatchSavedData data,TrackGraph graph,List<TrackEdge> itinerary,
            com.shanhaii.omiyadashpanels.operations.RailwayOperations.Run run,long tick,String trainId,double horizon,
            double startPosition,String couplingTrain) {
        double distance=-startPosition;
        var stations=data.stations();
        for(int i=0;i<itinerary.size() && distance<=horizon;) {
            var edge=itinerary.get(i);
            var dimension=edge.node1.getLocation().getDimension();
            var matches=stations.stream().filter(station -> dimension!=null &&
                    station.dimension().equals(dimension.location().toString()) && insideStation(station,graph,edge)).toList();
            if(matches.size()>1) throw new RouteBlocked("多个站场的边界覆盖同一轨段，请核对站场范围",RailIds.edge(edge),"",null,"");
            if(matches.isEmpty()){
                if(i+1<itinerary.size() && graph.getConnectionsFrom(edge.node2).size()>2){
                    String node=RailIds.node(edge.node2), choice=RailIds.route(RailIds.edge(edge),RailIds.edge(itinerary.get(i+1)));
                    if(!choice.equals(data.getSwitchRoute(node))) {
                        if(data.activeStationRoutes().values().stream().anyMatch(r->r.switches().containsKey(node)))
                            throw new RouteBlocked("道岔已被其他进路锁定，所需方向无法开通","",node,null,"");
                        data.setSwitchRoute(node,choice);
                    }
                }
                distance+=edge.getLength();i++;continue;
            }
            var station=matches.getFirst();
            int start=Math.max(0,i-1);
            do {distance+=itinerary.get(i++).getLength();}
            while(i<itinerary.size() && insideStation(station,graph,itinerary.get(i)));
            var path=new ArrayList<DirectedEdge>();
            for(var e:itinerary.subList(start, Math.min(itinerary.size(),i+1)))
                path.add(new DirectedEdge(graph,e.node1,e.node2,e));
            var ids=path.stream().map(d->RailIds.edge(d.edge())).toList();
            String owner="run:"+run.id;
            var operation=run.nextOperation();
            var reserved=data.routesForStation(station.id()).stream().filter(r -> {
                boolean manualCoupling = r.source().equals("coupling") && station.id().equals(operation.stationId())
                        && operation.action()==com.shanhaii.omiyadashpanels.operations.RailwayOperations.Action.ATTACH
                        && (operation.trackId()==null || operation.trackId().equals(r.trackId()))
                        && !r.couplingTarget().isEmpty() && r.couplingTarget().equals(couplingTrain)
                        && !r.occupyingTrainId().isEmpty() && r.occupyingTrainId().equals(trainId);
                if (!r.source().equals(owner) && !manualCoupling || r.phase().equals("delay")) return false;
                return java.util.Collections.indexOfSubList(r.pathEdgeIds(),ids)>=0
                        && path.stream().allMatch(d -> r.permits(RailIds.edge(d.edge()),RailIds.node(d.to())));
            }).findFirst();
            if(reserved.isPresent()){
                if (reserved.get().source().equals(owner)) REQUESTED.computeIfAbsent(data,key->new HashMap<>()).put(reserved.get().id(),tick);
                continue;
            }
            var step=run.route.steps().get(run.step);
            UUID approach=station.approaches().stream().filter(a->ids.contains(a.edgeId()))
                    .min(Comparator.comparingInt(a->ids.indexOf(a.edgeId()))).map(StationApproach::id).orElse(null);
            if(station.id().equals(step.stationId()) && step.approachId()!=null && run.arrived<0 && run.step==0 &&
                    approach!=null && !step.approachId().equals(approach))
                throw new RouteBlocked("实际进路入口与始发点指定入口不一致",ids.getFirst(),"",station.id(),"");
            var tracks=station.tracks().stream().filter(t->t.edgeIds().stream().anyMatch(ids::contains)).toList();
            UUID track=station.id().equals(operation.stationId())?operation.trackId():null;
            if(track==null && tracks.size()==1) track=tracks.getFirst().id();
            // A through/departure route can run entirely between boundary edges.
            UUID entry=approach!=null?approach:UUID.nameUUIDFromBytes(ids.getFirst().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            UUID goal=track!=null?track:UUID.nameUUIDFromBytes(ids.getLast().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            reserve(data,station.id(),entry,goal,owner,tick,planFor(path),trainId,true,
                    station.id().equals(operation.stationId()) && operation.action()==com.shanhaii.omiyadashpanels.operations.RailwayOperations.Action.ATTACH,couplingTrain,null,null);
        }
    }

    private static final Map<DispatchSavedData,List<TrainPosition>> TRAFFIC = new java.util.WeakHashMap<>();

    private SignalPoint boundOrigin(StationZone station,UUID approach,UUID track,RoutePlan plan,String source){
        if(station==null)return null;
        boolean dep=source.equals("departure") || station.tracks().stream().anyMatch(t->t.id().equals(track) && t.edgeIds().contains(plan.pathEdgeIds().getFirst()));
        String prefix=(dep?"d;":"r;")+station.id()+";"+(dep?track:approach)+";";
        String goal=(dep?approach:track).toString();
        SignalPoint first=null;
        for(var point:boundHeads(prefix,goal)){
            if(!point.edge().equals(plan.pathEdgeIds().getFirst()))continue;
            if(first==null || !first.passed(point.fraction(),plan.headings().getFirst()))first=point;
        }
        return first;
    }

    private List<SignalPoint> boundHeads(String prefix,String goal){
        List<SignalPoint> points=new ArrayList<>();
        for(var be:jp.omiyalab.omiyasignals.block.OmiyaSignalBlockEntity.LOADED){
            String key=be.effectiveSource();
            if(!key.startsWith(prefix))continue;
            String exits=key.substring(prefix.length());
            if(!exits.equals("*") && !java.util.Arrays.asList(exits.split(",")).contains(goal))continue;
            var point=jp.omiyalab.omiyasignals.SignalRuntimeAccess.provider().locate(be);
            if(point!=null)points.add(point);
        }
        return points;
    }

    private ActiveStationRoute reserve(DispatchSavedData data, UUID stationId, UUID approachId, UUID trackId,
            String source,long tick,RoutePlan plan,String allowedTrain,boolean commit,boolean coupling,String requestedTarget,SignalPoint origin,SignalPoint terminal) {
        if(origin==null)origin=boundOrigin(data.getStation(stationId),approachId,trackId,plan,source);

        for (var existing : data.routesForStation(stationId)) {
            if (existing.source().equals(source) && existing.approachId().equals(approachId) && existing.trackId().equals(trackId) && existing.pathEdgeIds().equals(plan.pathEdgeIds())
                    && existing.headings().equals(plan.headings()) && java.util.Objects.equals(existing.origin(),origin)
                    && java.util.Objects.equals(existing.terminal(),terminal) && existing.switches().equals(plan.switches())) return existing;
        }
        var traffic = TRAFFIC.getOrDefault(data, List.of());
        String entryEdge = plan.pathEdgeIds().getFirst();
        var station = data.getStation(stationId);
        var destination = station.tracks().stream().filter(t -> t.id().equals(trackId)).findFirst();
        List<String> departureBerth=source.equals("departure")?destination.map(StationTrack::edgeIds).orElse(List.of()):List.of();
        String waitingTrain = null;
        if (allowedTrain == null) {
            List<TrainPosition> waiting;
            if (departureBerth.isEmpty()) {
                waiting = traffic.stream().filter(train -> entryEdge.equals(train.edgeId())
                        && plan.headings().getFirst().equals(train.headingNodeId())).toList();
            } else {
                waiting = traffic.stream().filter(train -> overlaps(destination.orElseThrow(),train)).toList();
                if (waiting.size() > 1)
                    throw new RouteBlocked("发车股道上有多列候发车，无法确定本次出站列车", entryEdge, "", stationId, "");
                if (waiting.size() == 1) {
                    var edge = outside(destination.orElseThrow(),waiting.getFirst());
                    if (edge != null) throw new RouteBlocked("候发列车尚未完全进入 " + destination.get().name() + " · 越界轨段 " + edge,
                            edge,"",stationId,waiting.getFirst().id());
                }
            }
            if (waiting.size() == 1) waitingTrain = waiting.getFirst().id();
        }
        String targetTrain = "";
        var berth = source.equals("departure") ? List.<String>of() : destination.map(StationTrack::edgeIds).orElse(List.of());
        for (var train : traffic) {
            if (train.id().equals(allowedTrain) || train.id().equals(waitingTrain)) continue;
            if (berth.isEmpty() || !overlaps(destination.orElseThrow(),train)) continue;
            if (!coupling || source.startsWith("run:") && !train.id().equals(requestedTarget)
                    || !targetTrain.isEmpty() || outside(destination.orElseThrow(),train) != null)
                throw new RouteBlocked("目标股道已占用或目标车辆尚未完全进入股道",plan.pathEdgeIds().getLast(),"",stationId,train.id());
            targetTrain = train.id();
        }
        for (var train : traffic) {
            if (train.id().equals(allowedTrain)) continue;
            for (var edge : train.occupiedEdges()) {
                if (plan.crossingEdges().contains(edge) || plan.pathEdgeIds().contains(edge)
                        && !(train.id().equals(waitingTrain) && (edge.equals(entryEdge) || departureBerth.contains(edge)))
                        && !(train.id().equals(targetTrain) && berth.contains(edge)))
                    throw new RouteBlocked("申请的进路或交叉轨段已有车辆占用",edge,"",stationId,train.id());
            }
        }
        ActiveStationRoute active = new ActiveStationRoute(
            UUID.randomUUID(), stationId, approachId, trackId, source, ActiveStationRoute.PHASE_SET,
            plan.switches(), plan.pathEdgeIds(), plan.pathSections(), plan.lockedSections(),
            plan.overlapSections(), tick, 0, allowedTrain == null ? waitingTrain : allowedTrain, plan.crossingEdges(),targetTrain,plan.headings(),origin,terminal
        );
        ActiveStationRoute conflict = data.activeStationRoutes().values().stream()
                .filter(r -> !(r.source().equals(source) && source.startsWith("run:")))
                .filter(r -> RouteInterlock.conflicts(r,active)).findFirst().orElse(null);
        if (conflict != null) {
            String location=RouteInterlock.conflictLocation(active,conflict);
            boolean turnout=active.switches().containsKey(location);
            throw new RouteBlocked(turnout?"另一条已开放进路要求同一道岔处于不同方向":"另一条已开放进路占用了相同或交叉轨段",
                    turnout?"":location,turnout?location:"",stationId,conflict.source());
        }
        if(!commit)return active;
        if (source.startsWith("run:")) {
            // Extend the owner's reservation across a stop without unlocking the rear of the train.
            var previous=data.routesForStation(stationId).stream().filter(r->r.source().equals(source)
                    && r.pathEdgeIds().stream().anyMatch(plan.pathEdgeIds()::contains)).toList();
            for(var prior:previous) {
                var occupiedSwitch=prior.switches().entrySet().stream().filter(e -> plan.switches().containsKey(e.getKey())
                        && !plan.switches().get(e.getKey()).equals(e.getValue()) &&
                        TRAFFIC.getOrDefault(data,List.of()).stream().anyMatch(t->t.occupiedEdges().stream()
                                .anyMatch(id->id.contains(e.getKey())))).findFirst();
                if(occupiedSwitch.isPresent())throw new RouteBlocked("道岔仍有车辆占用，暂时无法转换方向","",occupiedSwitch.get().getKey(),stationId,"");
            }
        }
        if(source.startsWith("run:")) REQUESTED.computeIfAbsent(data,key->new HashMap<>()).put(active.id(),tick);
        data.applyStationRoute(active);
        DispatchManager.rerouteCreateTrains();
        return active;
    }

    public boolean requestRelease(DispatchSavedData data, UUID routeId, long tick, boolean force) {
        ActiveStationRoute route = data.getActiveRoute(routeId);
        if (route == null) {
            return false;
        }
        if (force || RouteInterlock.immediateReleaseAllowed(route.phase())) {
            data.releaseStationRoute(routeId);
            DispatchManager.rerouteCreateTrains();
            return true;
        }
        if (ActiveStationRoute.PHASE_DELAY.equals(route.phase())) {
            return true;
        }
        data.replaceStationRoute(route.withReleaseAt(tick, tick + RouteInterlock.RELEASE_DELAY_TICKS));
        return true;
    }

    public boolean requestReleaseStation(DispatchSavedData data, UUID stationId, long tick, boolean force) {
        List<ActiveStationRoute> routes = data.routesForStation(stationId);
        if (routes.isEmpty()) {
            return false;
        }
        boolean changed = false;
        for (ActiveStationRoute route : routes) {
            changed |= requestRelease(data, route.id(), tick, force);
        }
        return changed;
    }

    public void tick(MinecraftServer server, DispatchSavedData data, List<PhysicalTrainView> physicalTrains) {
        long tick = server.overworld().getGameTime();
        if (data.hasLegacyRoutes() && (lastGeometryAttempt < 0 || tick < lastGeometryAttempt || tick - lastGeometryAttempt >= 20)) {
            migrateLegacyRoutes(data);
            lastGeometryAttempt = tick;
        }
        List<TrainPosition> trains = collectTrains(physicalTrains);
        Map<String, Set<UUID>> occupancy = occupancyByTrain(physicalTrains);
        TRAFFIC.put(data,List.copyOf(trains));
        var requests=REQUESTED.get(data);
        if(requests!=null)requests.keySet().removeIf(id->data.getActiveRoute(id)==null);
        updateRouteLifecycle(server, data, trains, occupancy, tick);
        applyTimetable(server, data, trains, tick);
        applyNameMatching(server, data, trains, tick);
    }

    private void migrateLegacyRoutes(DispatchSavedData data) {
        for (UUID id : data.routesNeedingGeometry()) {
            ActiveStationRoute route = data.getActiveRoute(id);
            Set<String> crossings = new HashSet<>();
            boolean loaded = true;
            for (String edgeId : route.pathEdgeIds()) {
                EdgeRef edge = findEdge(edgeId);
                if (edge == null) {
                    loaded = false;
                    break;
                }
                addCrossings(crossings, edge.edge());
            }
            if (loaded) {
                crossings.removeAll(route.pathEdgeIds());
                data.completeGeometryMigration(route, crossings);
            }
        }
    }

    private List<TrainPosition> collectTrains(List<PhysicalTrainView> physicalTrains) {
        List<TrainPosition> trains = new ArrayList<>();
        for (Train train : Create.RAILWAYS.trains.values()) {
            TrainPosition position = createPosition(train);
            if (position != null) {
                trains.add(position);
            }
        }
        for (PhysicalTrainView train : physicalTrains) {
            String headEdgeId = train.headEdgeId() != null ? train.headEdgeId() : train.edgeId();
            trains.add(new TrainPosition(
                train.id(),
                train.atsActive()?firstNonBlank(train.trainNumber(), train.name()):"",
                train.edgeId(),
                train.headingNodeId(),
                headEdgeId,
                train.occupiedGroups(),
                train.occupiedEdges(), train.occupiedSpans(),
                headEdgeId == null ? null : train.occupiedSpans().get(headEdgeId)
            ));
        }
        return trains;
    }

    private Map<String, Set<UUID>> occupancyByTrain(List<PhysicalTrainView> physicalTrains) {
        Map<String, Set<UUID>> occupancy = new HashMap<>();
        for (Train train : Create.RAILWAYS.trains.values()) {
            occupancy.put(train.id.toString(), Set.copyOf(train.occupiedSignalBlocks.keySet()));
        }
        for (PhysicalTrainView train : physicalTrains) {
            occupancy.put(train.id(), train.occupiedGroups());
        }
        return occupancy;
    }

    private void updateRouteLifecycle(
        MinecraftServer server,
        DispatchSavedData data,
        List<TrainPosition> trains,
        Map<String, Set<UUID>> occupancy,
        long tick
    ) {
        for (ActiveStationRoute route : List.copyOf(data.activeStationRoutes().values())) {
            StationZone station = data.getStation(route.stationId());
            StationApproach approach = station == null ? null : station.approaches().stream()
                .filter(candidate -> candidate.id().equals(route.approachId())).findFirst().orElse(null);
            TrainPosition occupant = findOccupant(route, approach, trains);
            String entry = route.pathEdgeIds().isEmpty() ? "" : route.pathEdgeIds().getFirst();
            boolean previouslyEntered = ActiveStationRoute.PHASE_OCCUPIED.equals(route.phase());
            boolean onApproach = !previouslyEntered && occupant != null && entry.equals(occupant.headEdgeId());
            if(onApproach && route.origin()!=null && occupant.front()!=null && !route.headings().isEmpty()){
                String heading=route.headings().getFirst();
                double front=entry.endsWith("~"+heading)?occupant.front().high():occupant.front().low();
                if(route.origin().passed(front,heading))onApproach=false;
            }
            if (!previouslyEntered && !onApproach && occupant != null && station != null
                    && route.source().equals("departure") && occupant.headEdgeId() != null
                    && !route.pathEdgeIds().contains(occupant.headEdgeId())) {
                onApproach = station.tracks().stream().anyMatch(t -> t.id().equals(route.trackId())
                        && t.edgeIds().contains(occupant.headEdgeId()) && t.edgeIds().containsAll(occupant.occupiedEdges()));
            }
            boolean onPath = occupant != null && (!onApproach || route.origin()==null && route.pathEdgeIds().size()==1)
                    && occupies(occupant, occupancy.getOrDefault(occupant.id(), Set.of()), route);
            String nextPhase = RouteInterlock.nextPhase(onApproach, onPath);
            boolean ownerMissing = !route.occupyingTrainId().isEmpty()
                    && trains.stream().noneMatch(train -> train.id().equals(route.occupyingTrainId()) && !train.occupiedEdges().isEmpty());
            if (ActiveStationRoute.PHASE_DELAY.equals(route.phase())) {
                if (tick >= route.releaseAtTick() && !onPath && !ownerMissing) {
                    data.releaseStationRoute(route.id());
                    DispatchManager.rerouteCreateTrains();
                    DispatchLog.record(data, server, DispatchLog.ACTOR_SYSTEM, "route.release", route.id().toString(),
                        routeLabel(station, route) + " / 延时解锁完成");
                }
                continue;
            }

            if (ActiveStationRoute.PHASE_OCCUPIED.equals(route.phase()) && occupant==null) {
                if (ownerMissing) continue;
                data.releaseStationRoute(route.id());
                autoLastSeen.remove(route.id());
                DispatchManager.rerouteCreateTrains();
                continue;
            }
            ActiveStationRoute updated = route.withPhase(nextPhase, tick, occupant == null ? route.occupyingTrainId() : occupant.id());
            if (onPath && !route.headings().isEmpty()) updated = clearBehindTail(updated, occupant);
            if (!updated.phase().equals(route.phase()) || !updated.pathEdgeIds().equals(route.pathEdgeIds())
                || !updated.lockedSections().equals(route.lockedSections())
                || !updated.occupyingTrainId().equals(route.occupyingTrainId())) {
                data.replaceStationRoute(updated);
                if (!updated.phase().equals(route.phase())) {
                    DispatchLog.record(data, server, DispatchLog.ACTOR_SYSTEM, "route.phase", route.id().toString(),
                        routeLabel(station, route) + " / " + phaseLabel(route.phase()) + " → " + phaseLabel(updated.phase()));
                }
            }

            if ((route.source().startsWith("run:") || "auto".equals(route.source()) || "timetable".equals(route.source()))
                && ActiveStationRoute.PHASE_SET.equals(updated.phase())
                && occupant == null) {
                long lastSeen = autoLastSeen.computeIfAbsent(route.id(), ignored -> tick);
                long lastRequest=REQUESTED.getOrDefault(data,Map.of()).getOrDefault(route.id(),lastSeen);
                if (tick - Math.max(lastRequest,lastSeen) > RouteInterlock.AUTO_CLEAR_TICKS) {
                    data.releaseStationRoute(route.id());
                    autoLastSeen.remove(route.id());
                    DispatchManager.rerouteCreateTrains();
                    DispatchLog.record(data, server, DispatchLog.ACTOR_SYSTEM, "route.release", route.id().toString(),
                        routeLabel(station, route) + " / 列车出清自动解锁");
                }
            } else if (occupant != null) {
                autoLastSeen.put(route.id(), tick);
            }
        }
    }

    private ActiveStationRoute clearBehindTail(ActiveStationRoute route, TrainPosition train) {
        var path = route.pathEdgeIds();
        int tail = 0;
        while (tail < path.size() && !train.occupiedEdges().contains(path.get(tail))) tail++;
        if (tail == 0 || tail == path.size() || route.headings().size() != path.size()) return route;
        var keep = path.subList(tail, path.size());
        var crossings = new HashSet<String>();
        for (String id : keep) {
            var ref = findEdge(id);
            if (ref == null) return route;
            addCrossings(crossings, ref.edge());
        }
        crossings.removeAll(keep);
        var switches = new HashMap<>(route.switches());
        // Keep both ends of any turnout touched by the train or its remaining path.
        switches.keySet().removeIf(node -> keep.stream().noneMatch(id -> id.startsWith(node+"~") || id.endsWith("~"+node)));
        return new ActiveStationRoute(route.id(), route.stationId(), route.approachId(), route.trackId(), route.source(),
                route.phase(), switches, keep, route.pathSections(), route.lockedSections(), route.overlapSections(),
                route.changedTick(), route.releaseAtTick(), train.id(), crossings, route.couplingTarget(),
                route.headings().subList(tail, path.size()),route.origin(),route.terminal());
    }

    private void applyTimetable(MinecraftServer server, DispatchSavedData data, List<TrainPosition> trains, long tick) {
        for (TimetableEntry entry : data.timetable()) {
            if (!entry.enabled()) {
                continue;
            }
            boolean alreadyOpen = data.routesForStation(entry.stationId()).stream()
                .anyMatch(route -> route.approachId().equals(entry.approachId()) && route.trackId().equals(entry.trackId()));
            if (alreadyOpen) {
                continue;
            }
            StationZone station = data.getStation(entry.stationId());
            if (station == null) {
                continue;
            }
            StationApproach approach = station.approaches().stream()
                .filter(candidate -> candidate.id().equals(entry.approachId())).findFirst().orElse(null);
            if (approach == null) {
                continue;
            }
            boolean approaching = trains.stream().anyMatch(train ->
                !automaticTrain(server,train) && TrainNumbers.matches(entry.trainNumber(), train.name())
                    && approach.edgeId().equals(train.edgeId())
                    && headingIntoStation(station, approach.edgeId(), train));
            if (!approaching) {
                continue;
            }
            try {
                ActiveStationRoute opened = openRoute(data, entry.stationId(), entry.approachId(), entry.trackId(), "timetable", tick);
                autoLastSeen.put(opened.id(), tick);
                DispatchLog.record(data, server, DispatchLog.ACTOR_SYSTEM, "timetable.open", opened.id().toString(),
                    station.name() + " 车次 " + entry.trainNumber());
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private void applyNameMatching(MinecraftServer server, DispatchSavedData data, List<TrainPosition> trains, long tick) {
        for (StationZone station : data.stations()) {
            AutoCandidate candidate = findAutoCandidate(station, trains.stream().filter(t->!automaticTrain(server,t)).toList());
            if (candidate == null) {
                continue;
            }
            boolean alreadyOpen = data.routesForStation(station.id()).stream()
                .anyMatch(route -> route.approachId().equals(candidate.approach().id())
                    && route.trackId().equals(candidate.track().id()));
            if (alreadyOpen) {
                continue;
            }
            try {
                ActiveStationRoute opened = openRoute(
                    data, station.id(), candidate.approach().id(), candidate.track().id(), "auto", tick);
                autoLastSeen.put(opened.id(), tick);
                DispatchLog.record(data, server, DispatchLog.ACTOR_SYSTEM, "route.auto", opened.id().toString(),
                    station.name() + " 名称匹配自动排列");
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private boolean automaticTrain(MinecraftServer server,TrainPosition train) {
        return com.shanhaii.omiyadashpanels.operations.RailwayOperations.get(server).runs().stream()
                .anyMatch(r -> r.controller!=null && !Set.of("MANUAL","CANCELLED","COMPLETE").contains(r.state)
                        && r.trainNumber.strip().equalsIgnoreCase(train.name().strip()));
    }

    private AutoCandidate findAutoCandidate(StationZone station, List<TrainPosition> trains) {
        for (StationApproach approach : station.approaches()) {
            for (TrainPosition train : trains) {
                if (!approach.edgeId().equals(train.edgeId()) || !headingIntoStation(station, approach.edgeId(), train)) {
                    continue;
                }
                for (StationTrack track : station.tracks()) {
                    if (TrainNumbers.matches(track.matchPattern(), train.name())) {
                        return new AutoCandidate(approach, track);
                    }
                }
            }
        }
        return null;
    }

    private boolean headingIntoStation(StationZone station, String edgeId, TrainPosition train) {
        EdgeRef edge = findEdge(edgeId);
        if (edge == null) {
            return true;
        }
        String innerNode = innerNode(station, edge);
        return innerNode == null || innerNode.equals(train.headingNodeId());
    }

    private TrainPosition findOccupant(ActiveStationRoute route, StationApproach approach, List<TrainPosition> trains) {
        for (TrainPosition train : trains) {
            if (train.id().equals(route.couplingTarget()) || (!route.occupyingTrainId().isEmpty() && !train.id().equals(route.occupyingTrainId()))) continue;
            if (approach != null && route.pathEdgeIds().contains(approach.edgeId()) && approach.edgeId().equals(train.edgeId())) {
                return train;
            }
            if (train.occupiedEdges().stream().anyMatch(route.pathEdgeIds()::contains)) {
                return train;
            }
        }
        return null;
    }

    private boolean occupies(TrainPosition train, Set<UUID> groups, ActiveStationRoute route) {
        if (train.occupiedEdges().stream().anyMatch(route.pathEdgeIds()::contains)) {
            return true;
        }
        return train.occupiedEdges().isEmpty() && groups.stream().anyMatch(route.pathSections()::contains);
    }

    private TrainPosition createPosition(Train train) {
        if (train.graph == null || train.carriages.isEmpty()) {
            return null;
        }
        TravellingPoint point = train.speed < 0
            ? train.carriages.getLast().getTrailingPoint()
            : train.carriages.getFirst().getLeadingPoint();
        if (point == null || point.edge == null || point.node1 == null || point.node2 == null) {
            return null;
        }
        TrackNode heading = train.speed < 0 ? point.node1 : point.node2;
        var wheels = new ArrayList<TravellingPoint>();
        train.forEachTravellingPointBackwards((wheel, distance) -> wheels.add(wheel));
        var spans = TrainOccupancy.extents(train.graph, wheels);
        return new TrainPosition(
            train.id.toString(), train.name.getString(), RailIds.edge(point.edge), RailIds.node(heading),
            RailIds.edge(point.edge), Set.copyOf(train.occupiedSignalBlocks.keySet()), spans.keySet(),spans,TrainOccupancy.Extent.point(RailIds.fraction(point.edge,point.position))
        );
    }

    private String innerNode(StationZone station, EdgeRef edge) {
        Vec3 first = edge.first().getLocation().getLocation();
        Vec3 second = edge.second().getLocation().getLocation();
        boolean firstInside = station.contains(first.x, first.z);
        boolean secondInside = station.contains(second.x, second.z);
        if (firstInside == secondInside) {
            return null;
        }
        return RailIds.node(firstInside ? edge.first() : edge.second());
    }

    private RoutePlan findRoute(StationZone station, String sourceEdgeId, List<String> targetEdgeIds,Set<String> unavailable, Map<String,String> fixedTurnouts,SignalPoint origin,SignalPoint terminal) {
        EdgeRef source = findEdge(sourceEdgeId);
        Set<String> targets = new HashSet<>(targetEdgeIds);
        boolean targetInGraph = targetEdgeIds.stream()
            .map(this::findEdge)
            .anyMatch(target -> target != null && source != null && source.graph() == target.graph());
        if (source == null || targets.isEmpty() || !targetInGraph) {
            return null;
        }

        PriorityQueue<SearchEntry> frontier = new PriorityQueue<>(Comparator.comparingDouble(SearchEntry::cost));
        Map<String, Double> distances = new HashMap<>();
        Map<String, String> parent = new HashMap<>();
        Map<String, DirectedEdge> states = new HashMap<>();

        addStart(frontier, distances, states, source.graph(), source.first(), source.second());
        addStart(frontier, distances, states, source.graph(), source.second(), source.first());

        String goal = null;
        while (!frontier.isEmpty()) {
            SearchEntry currentEntry = frontier.poll();
            if (currentEntry.cost() > distances.getOrDefault(currentEntry.key(), Double.MAX_VALUE)) {
                continue;
            }
            DirectedEdge current = states.get(currentEntry.key());
            String heading=RailIds.node(current.to());
            if(current.edge()!=null && RailIds.edge(current.edge()).equals(sourceEdgeId) && origin!=null
                    && !origin.heading().isEmpty() && !heading.equals(origin.heading()))continue;
            if (targets.contains(RailIds.edge(current.edge())) && (terminal==null || terminal.heading().isEmpty() || heading.equals(terminal.heading()))
                    && (origin==null || terminal==null || !origin.edge().equals(terminal.edge())
                        || Math.abs(origin.fraction()-terminal.fraction())>1e-6 && origin.passed(terminal.fraction(),heading))) {
                goal = currentEntry.key();
                break;
            }

            for (Map.Entry<TrackNode, TrackEdge> connection : current.graph().getConnectionsFrom(current.to()).entrySet()) {
                TrackNode next = connection.getKey();
                TrackEdge outgoing = connection.getValue();
                if (next == current.from() || !geometricallyCompatible(current.edge(), outgoing)) {
                    continue;
                }
                String outgoingId = RailIds.edge(outgoing);
                if(unavailable.contains(outgoingId))continue;
                String locked=fixedTurnouts.get(RailIds.node(current.to()));
                if(locked!=null && !locked.equals(RailIds.route(RailIds.edge(current.edge()),outgoingId)))continue;
                if (!outgoingId.equals(sourceEdgeId) && !targets.contains(outgoingId)
                    && !insideStation(station, current.graph(), outgoing)) {
                    continue;
                }

                String nextKey = stateKey(current.graph(), current.to(), next);
                double nextCost = currentEntry.cost() + Math.max(0.01, outgoing.getLength());
                if (nextCost >= distances.getOrDefault(nextKey, Double.MAX_VALUE)) {
                    continue;
                }
                distances.put(nextKey, nextCost);
                parent.put(nextKey, currentEntry.key());
                states.put(nextKey, new DirectedEdge(current.graph(), current.to(), next, outgoing));
                frontier.add(new SearchEntry(nextKey, nextCost));
            }
        }

        if (goal == null) {
            return null;
        }
        List<DirectedEdge> path = new ArrayList<>();
        for (String key = goal; key != null; key = parent.get(key)) {
            path.add(states.get(key));
        }
        Collections.reverse(path);

        return planFor(path);
    }

    private RoutePlan planFor(List<DirectedEdge> path) {
        Map<String, String> switches = new HashMap<>();
        for (int index = 1; index < path.size(); index++) {
            DirectedEdge incoming = path.get(index - 1);
            DirectedEdge outgoing = path.get(index);
            TrackNode junction = incoming.to();
            if (incoming.graph().getConnectionsFrom(junction).size() < 3) {
                continue;
            }
            switches.put(
                RailIds.node(junction),
                RailIds.route(RailIds.edge(incoming.edge()), RailIds.edge(outgoing.edge()))
            );
        }
        List<String> pathEdgeIds = path.stream()
            .map(directed -> RailIds.edge(directed.edge()))
            .distinct()
            .toList();
        Set<UUID> pathSections = new HashSet<>();
        path.forEach(edge -> pathSections.addAll(groupsForEdge(edge.graph(), edge.edge())));
        Set<String> crossings = new HashSet<>();
        for (var segment : path) addCrossings(crossings, segment.edge());
        crossings.removeAll(pathEdgeIds);
        return new RoutePlan(switches,pathEdgeIds,pathSections,Set.of(),Set.of(),crossings,path.stream().map(d -> RailIds.node(d.to())).toList());
    }

    private void addCrossings(Set<String> crossings, TrackEdge edge) {
        for (var hit : edge.getEdgeData().getIntersections()) {
            String a = RailIds.node(hit.target.getFirst());
            String b = RailIds.node(hit.target.getSecond());
            crossings.add(a.compareTo(b) <= 0 ? a + "~" + b : b + "~" + a);
        }
    }

    private Set<UUID> groupsForEdge(TrackGraph graph, TrackEdge edge) {
        Set<UUID> groups = new HashSet<>();
        double length = edge.getLength();
        if (length <= 0) return groups;
        addGroup(groups, edge.getEdgeData().getGroupAtPosition(graph, Math.min(length, 1.0e-4)));
        addGroup(groups, edge.getEdgeData().getGroupAtPosition(graph, length / 2));
        addGroup(groups, edge.getEdgeData().getGroupAtPosition(graph, Math.max(0, length - 1.0e-4)));
        for (var point : edge.getEdgeData().getPoints()) {
            if (!(point instanceof SignalBoundary)) continue;
            double position = point.getLocationOn(edge);
            addGroup(groups, edge.getEdgeData().getGroupAtPosition(graph, Math.max(0, position - 1.0e-4)));
            addGroup(groups, edge.getEdgeData().getGroupAtPosition(graph, Math.min(length, position + 1.0e-4)));
        }
        groups.removeIf(group -> !Create.RAILWAYS.signalEdgeGroups.containsKey(group));
        return groups;
    }

    private void addGroup(Set<UUID> groups, UUID group) {
        if (group != null) groups.add(group);
    }

    private void addStart(
        PriorityQueue<SearchEntry> frontier,
        Map<String, Double> distances,
        Map<String, DirectedEdge> states,
        TrackGraph graph,
        TrackNode from,
        TrackNode to
    ) {
        TrackEdge edge = graph.getConnectionsFrom(from).get(to);
        if (edge == null) {
            return;
        }
        String key = stateKey(graph, from, to);
        distances.put(key, 0.0);
        states.put(key, new DirectedEdge(graph, from, to, edge));
        frontier.add(new SearchEntry(key, 0.0));
    }

    private boolean insideStation(StationZone station, TrackGraph graph, TrackEdge edge) {
        Vec3 previous = edge.getPosition(graph, 0);
        if (station.contains(previous.x, previous.z)) return true;
        int samples = Math.max(1, Math.min(8192, (int) Math.ceil(edge.getLength() / 2)));
        for (int index = 1; index <= samples; index++) {
            Vec3 current = edge.getPosition(graph, index / (double) samples);
            if (station.contains(current.x, current.z) || crossesStationBoundary(station, previous, current)) return true;
            previous = current;
        }
        return false;
    }

    private boolean crossesStationBoundary(StationZone station, Vec3 from, Vec3 to) {
        List<jp.omiyalab.omiyasignals.model.ZonePoint> polygon = station.polygon();
        for (int index = 0; index < polygon.size(); index++) {
            var a = polygon.get(index);
            var b = polygon.get((index + 1) % polygon.size());
            if (segmentsIntersect(from.x, from.z, to.x, to.z, a.x(), a.z(), b.x(), b.z())) return true;
        }
        return false;
    }

    private boolean segmentsIntersect(double ax, double az, double bx, double bz,
                                      double cx, double cz, double dx, double dz) {
        double abC = cross(ax, az, bx, bz, cx, cz);
        double abD = cross(ax, az, bx, bz, dx, dz);
        double cdA = cross(cx, cz, dx, dz, ax, az);
        double cdB = cross(cx, cz, dx, dz, bx, bz);
        double epsilon = 1.0e-8;
        if (Math.abs(abC) <= epsilon && onSegment(ax, az, bx, bz, cx, cz, epsilon)) return true;
        if (Math.abs(abD) <= epsilon && onSegment(ax, az, bx, bz, dx, dz, epsilon)) return true;
        if (Math.abs(cdA) <= epsilon && onSegment(cx, cz, dx, dz, ax, az, epsilon)) return true;
        if (Math.abs(cdB) <= epsilon && onSegment(cx, cz, dx, dz, bx, bz, epsilon)) return true;
        return (abC > 0) != (abD > 0) && (cdA > 0) != (cdB > 0);
    }

    private double cross(double ax, double az, double bx, double bz, double px, double pz) {
        return (bx - ax) * (pz - az) - (bz - az) * (px - ax);
    }

    private boolean onSegment(double ax, double az, double bx, double bz, double px, double pz, double epsilon) {
        return px >= Math.min(ax, bx) - epsilon && px <= Math.max(ax, bx) + epsilon
            && pz >= Math.min(az, bz) - epsilon && pz <= Math.max(az, bz) + epsilon;
    }

    private boolean geometricallyCompatible(TrackEdge incoming, TrackEdge outgoing) {
        if (incoming.isInterDimensional() || outgoing.isInterDimensional()) {
            return true;
        }
        return incoming.getDirection(false).dot(outgoing.getDirection(true)) > 7.0 / 8.0;
    }

    private EdgeRef findEdge(String edgeId) {
        Set<String> visited = new HashSet<>();
        for (TrackGraph graph : Create.RAILWAYS.trackNetworks.values()) {
            for (var location : graph.getNodes()) {
                TrackNode first = graph.locateNode(location);
                if (first == null) {
                    continue;
                }
                for (Map.Entry<TrackNode, TrackEdge> connection : graph.getConnectionsFrom(first).entrySet()) {
                    String id = RailIds.edge(connection.getValue());
                    if (visited.add(graph.id + ":" + id) && id.equals(edgeId)) {
                        return new EdgeRef(graph, first, connection.getKey(), connection.getValue());
                    }
                }
            }
        }
        return null;
    }

    private String stateKey(TrackGraph graph, TrackNode from, TrackNode to) {
        return graph.id + ":" + RailIds.node(from) + ">" + RailIds.node(to);
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        return second == null ? "" : second;
    }

    private String routeLabel(StationZone station, ActiveStationRoute route) {
        if (station == null) {
            return "进路";
        }
        String approach = station.approaches().stream()
            .filter(item -> item.id().equals(route.approachId())).findFirst().map(StationApproach::name).orElse("入口");
        String track = station.tracks().stream()
            .filter(item -> item.id().equals(route.trackId())).findFirst().map(StationTrack::name).orElse("股道");
        return station.name()+" "+(route.source().equals("departure")?track+" → "+approach:approach+" → "+track);
    }

    private static String phaseLabel(String phase) {
        return switch (phase == null ? "" : phase) {
            case ActiveStationRoute.PHASE_APPROACH -> "接近锁闭";
            case ActiveStationRoute.PHASE_OCCUPIED -> "占用";
            case ActiveStationRoute.PHASE_DELAY -> "延时解锁";
            default -> "锁闭";
        };
    }

    private record EdgeRef(TrackGraph graph, TrackNode first, TrackNode second, TrackEdge edge) {
    }

    private record DirectedEdge(TrackGraph graph, TrackNode from, TrackNode to, TrackEdge edge) {
    }

    private record SearchEntry(String key, double cost) {
    }

    private record RoutePlan(
        Map<String, String> switches,
        List<String> pathEdgeIds,
        Set<UUID> pathSections,
        Set<UUID> lockedSections,
        Set<UUID> overlapSections, Set<String> crossingEdges, List<String> headings
    ) {
    }

    private static boolean overlaps(StationTrack track, TrainPosition train) {
        if (track.spans().isEmpty()) return train.occupiedEdges.stream().anyMatch(track.edgeIds()::contains);
        for (var s : track.spans()) {
            if (!train.occupiedEdges.contains(s.edgeId())) continue;
            var axle = train.extents.get(s.edgeId());
            if (axle == null || axle.intersects(Math.min(s.start(),s.end()),Math.max(s.start(),s.end()))) return true;
        }
        return false;
    }
    private static String outside(StationTrack track, TrainPosition train) {
        for (var id : train.occupiedEdges) {
            var axle = train.extents.get(id);
            if (!track.contains(id, axle == null ? 0 : axle.low(), axle == null ? 1 : axle.high())) return id;
        }
        return null;
    }

    private record TrainPosition(
        String id,
        String name,
        String edgeId,
        String headingNodeId,
        String headEdgeId,
        Set<UUID> occupiedGroups,
        Set<String> occupiedEdges, Map<String,TrainOccupancy.Extent> extents, TrainOccupancy.Extent front
    ) {
        private TrainPosition {
            occupiedGroups = occupiedGroups == null ? Set.of() : Set.copyOf(occupiedGroups);
            occupiedEdges = occupiedEdges == null ? Set.of() : Set.copyOf(occupiedEdges);
        }
    }

    private record AutoCandidate(StationApproach approach, StationTrack track) {
    }
}
