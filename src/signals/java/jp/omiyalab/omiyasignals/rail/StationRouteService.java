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

import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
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
        List<DirectedEdge> path=null;
        for(boolean fallback:List.of(false,true)){
            double best=Double.POSITIVE_INFINITY;
            for(String entry:starts){
                var candidate=findRoute(station,entry,targets,fallback?Set.of():unavailable,fallback?Map.of():fixedTurnouts,origin,terminal);
                if(candidate!=null){
                    double length=0;
                    for(var leg:candidate)length+=leg.edge().getLength();
                    if(length<best){path=candidate;best=length;}
                }
            }
            if(path!=null)break;
        }
        if(path==null)throw new IllegalArgumentException("所选端点之间没有方向匹配的站内经由");
        var plan=planFor(path);
        if(origin==null)origin=boundOrigin(station,approachId,trackId,plan,source);
        // Retain the signal's real position while reserving the connected berth up to it.
        if(track!=null && (departure || terminal==null)){
            var extra=continuation(path,new HashSet<>(track.edgeIds()),departure);
            if(departure)path.addAll(0,extra.reversed());else path.addAll(extra);
        }
        if(!departure && approach!=null && (origin==null || origin.edge().equals(approach.edgeId()))){
            String entry=RailIds.edge(path.getFirst().edge());
            if(entry.equals(approach.edgeId()) && traffic.stream().noneMatch(t->t.occupiedEdges().contains(entry))){
                var sections=data.signalSections().stream().filter(s->s.edgeIds().contains(entry)).toList();
                if(sections.size()==1){
                    var approachLegs=continuation(path,new HashSet<>(sections.getFirst().edgeIds()),true);
                    // Reserve back only as far as the nearest train waiting on this approach.
                    for(int i=0;i<approachLegs.size();i++){
                        String edge=RailIds.edge(approachLegs.get(i).edge());
                        if(traffic.stream().anyMatch(t->t.occupiedEdges().contains(edge))){
                            path.addAll(0,approachLegs.subList(0,i+1).reversed());
                            break;
                        }
                    }
                }
            }
        }
        plan=planFor(path);
        if(expected!=null&&!plan.pathEdgeIds().equals(expected))throw new IllegalArgumentException("预览经由已变化，请重新选择股道");
        return reserve(data,stationId,approachId,trackId,source,tick,plan,null,commit,source.equals("coupling"),null,origin,terminal,departure?"departure":"arrival");
    }

    public static final class RouteBlocked extends IllegalArgumentException {
        public final com.shanhaii.omiyadashpanels.operations.RailwayOperations.Issue issue;
        RouteBlocked(String message,String edge,String node,UUID station,String owner){
            super(message);
            issue=new com.shanhaii.omiyadashpanels.operations.RailwayOperations.Issue("进路",edge,node,"",station==null?"":station.toString(),owner);
        }
    }
    static void checkPlacement(DispatchSavedData data, String dimension, UUID station,
                               java.util.Collection<String> path, java.util.Collection<String> crossings) {
        boolean onPath=data.placementBlocks(dimension,path);
        if (!onPath && (crossings.isEmpty() || !data.placementBlocks(dimension,crossings))) return;
        var blocked=onPath ? path : crossings;
        // Only the conflict path needs a second pass to pinpoint the edge in the inspector.
        for (String edge:blocked) {
            if (data.placementBlocks(dimension,List.of(edge)))
                throw new RouteBlocked("整列放车已预留"+(onPath?"进路":"交叉")+"轨段，等待作业释放 · "+edge,
                        edge,"",station,"placement");
        }
        throw new RouteBlocked("整列放车正在占用进路，等待作业释放","","",station,"placement");
    }

    private void checkAutomaticPlacement(DispatchSavedData data, TrackGraph graph, List<TrackEdge> itinerary,
                                         double horizon, double startPosition) {
        // Check the horizon before any turnout can move, including the outgoing leg of the last switch.
        double distance=-startPosition;
        String dimension=null;
        var path=new LinkedHashSet<String>();
        var crossings=new LinkedHashSet<String>();
        for (int i=0;i<itinerary.size() && distance<=horizon;i++) {
            var edge=itinerary.get(i);
            var key=edge.node1.getLocation().getDimension();
            if (key==null) throw new RouteBlocked("无法确定自动进路维度",RailIds.edge(edge),"",null,"");
            String next=key.location().toString();
            if (dimension!=null && !dimension.equals(next)) {
                checkPlacement(data,dimension,null,path,crossings);
                path.clear();
                crossings.clear();
            }
            dimension=next;
            path.add(RailIds.edge(edge));
            addCrossings(crossings,edge);
            distance+=edge.getLength();
            if (distance>horizon && i+1<itinerary.size() && graph.getConnectionsFrom(edge.node2).size()>2) {
                var outgoing=itinerary.get(i+1);
                path.add(RailIds.edge(outgoing));
                addCrossings(crossings,outgoing);
            }
        }
        if (dimension!=null) checkPlacement(data,dimension,null,path,crossings);
    }
    /** Reserve the directed portion of this itinerary that the train is approaching. */
    public void lineAutomatic(DispatchSavedData data,TrackGraph graph,List<TrackEdge> itinerary,
            com.shanhaii.omiyadashpanels.operations.RailwayOperations.Run run,long tick,String trainId,double horizon,double startPosition) {
        lineAutomatic(data,graph,itinerary,run,tick,trainId,horizon,startPosition,null);
    }

    public void lineAutomatic(DispatchSavedData data,TrackGraph graph,List<TrackEdge> itinerary,
            com.shanhaii.omiyadashpanels.operations.RailwayOperations.Run run,long tick,String trainId,double horizon,
            double startPosition,String couplingTrain) {
        lineAutomatic(data,graph,itinerary,run,tick,trainId,horizon,startPosition,couplingTrain,run.nextOperation());
    }

    public void lineAutomatic(DispatchSavedData data,TrackGraph graph,List<TrackEdge> itinerary,
            RailwayOperations.Run run,long tick,String trainId,double horizon,double startPosition,
            String couplingTrain,RailwayOperations.Step operation) {
        checkAutomaticPlacement(data,graph,itinerary,horizon,startPosition);
        reconcileConsist(data, run, trainId);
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
            if(trainId==null || trainId.isBlank())
                throw new RouteBlocked("等待识别本列编组，暂缓办理自动进路",RailIds.edge(edge),"",station.id(),"");
            var ids=path.stream().map(d->RailIds.edge(d.edge())).toList();
            boolean scheduledHere=station.id().equals(operation.stationId());
            var tracks=station.tracks().stream().filter(t->t.edgeIds().stream().anyMatch(ids::contains)).toList();
            StationTrack berth=null;
            if(scheduledHere && operation.trackId()!=null){
                berth=tracks.stream().filter(t->t.id().equals(operation.trackId())).findFirst().orElseThrow(()->
                        new RouteBlocked("时刻表指定股道与实际经由不符",ids.getLast(),"",station.id(),""));
            } else if(tracks.size()==1)berth=tracks.getFirst();
            boolean arrival=berth!=null && scheduledHere && berth.edgeIds().contains(ids.getLast());
            boolean departure=berth!=null && !arrival && berth.edgeIds().contains(ids.getFirst());
            var entrances=station.approaches().stream().filter(a->ids.contains(a.edgeId()))
                    .sorted(Comparator.comparingInt(a->ids.indexOf(a.edgeId()))).toList();
            var approach=entrances.isEmpty()?null:departure?entrances.getLast():entrances.getFirst();
            if(arrival && operation.approachId()!=null && (approach==null || !approach.id().equals(operation.approachId()))
                    && run.arrived<0 && run.step==0)
                throw new RouteBlocked("实际进路入口与始发点指定入口不一致",ids.getFirst(),"",station.id(),"");
            // Double use of the approach edge outside the station rectangle adds a
            // spurious conflict with a manual route ending at that same signal.
            if(approach!=null){
                int at=ids.indexOf(approach.edgeId());
                if(departure)path.subList(at+1,path.size()).clear();
                else if(arrival && at>0 && start>0)path.subList(0,at).clear();
            }
            var traversal=List.copyOf(path);
            var traversalIds=traversal.stream().map(d->RailIds.edge(d.edge())).toList();
            if(berth!=null && (arrival || departure)){
                var extra=continuation(path,new HashSet<>(berth.edgeIds()),departure);
                if(departure)path.addAll(0,extra.reversed());else path.addAll(extra);
            }
            String owner="run:"+run.id;
            String movement=departure?"departure":arrival?"arrival":"through";
            boolean coupling=scheduledHere && operation.action()==RailwayOperations.Action.ATTACH;
            UUID entry=approach!=null?approach.id():UUID.nameUUIDFromBytes(ids.getFirst().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            UUID goal=berth!=null?berth.id():UUID.nameUUIDFromBytes(ids.getLast().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            // As the train advances the itinerary becomes a suffix of its authority.
            // Never reuse a reservation of another consist, even with the same run.
            UUID berthId=berth==null?null:berth.id();
            var existing=data.routesForStation(station.id()).stream().filter(r->{
                if(r.phase().equals("delay") || Collections.indexOfSubList(r.pathEdgeIds(),traversalIds)<0
                        || traversal.stream().anyMatch(d->!r.permits(RailIds.edge(d.edge()),RailIds.node(d.to()))))return false;
                if(!r.couplingTarget().isEmpty() && (!coupling || !r.couplingTarget().equals(couplingTrain)))return false;
                if(r.source().startsWith("run:"))return r.source().equals(owner) && trainId.equals(r.occupyingTrainId());
                if(r.terminal()!=null)return false;
                if(coupling){
                    if(!r.source().equals("coupling") || r.couplingTarget().isEmpty()
                            || operation.trackId()!=null && !operation.trackId().equals(r.trackId()))return false;
                } else if(r.source().equals("coupling") || approach!=null && !r.approachId().equals(entry)
                        || berthId!=null && !r.trackId().equals(berthId))return false;
                if(!r.occupyingTrainId().isEmpty())return trainId.equals(r.occupyingTrainId());
                // An unused manually set route can be claimed at its named entrance;
                // a train already waiting on that route takes precedence.
                return r.phase().equals("set") && approach!=null && berthId!=null
                        && r.approachId().equals(entry) && r.trackId().equals(berthId)
                        && r.departing(station)==departure && TRAFFIC.getOrDefault(data,List.of()).stream()
                        .filter(t->!t.id().equals(trainId) && !t.id().equals(r.couplingTarget()))
                        .noneMatch(t->t.occupiedEdges().stream().anyMatch(e->r.pathEdgeIds().contains(e) || r.crossingEdges().contains(e)));
            }).findFirst();
            if(existing.isPresent()){
                var authority=existing.get();
                checkPlacement(data,station.dimension(),station.id(),authority.pathEdgeIds(),authority.crossingEdges());
                if(authority.occupyingTrainId().isEmpty())data.replaceStationRoute(authority.withPhase(authority.phase(),tick,trainId));
                if(authority.source().equals(owner)){
                    REQUESTED.computeIfAbsent(data,k->new HashMap<>()).put(authority.id(),tick);
                    remember(data, authority, run);
                    removeCoveredRoutes(data,authority);
                }
                continue;
            }
            var reserved = reserve(data,station.id(),entry,goal,owner,tick,planFor(path),trainId,true,coupling,couplingTrain,null,null,movement);
            remember(data, reserved, run);
        }
    }

    private static boolean covers(ActiveStationRoute full,ActiveStationRoute part){
        if(full.id().equals(part.id()) || !full.source().startsWith("run:") || !full.source().equals(part.source())
                || !full.stationId().equals(part.stationId()) || full.occupyingTrainId().isEmpty()
                || !full.occupyingTrainId().equals(part.occupyingTrainId()) || !full.movement().equals(part.movement())
                || !full.couplingTarget().equals(part.couplingTarget()) || part.terminal()!=null
                || part.phase().equals(ActiveStationRoute.PHASE_DELAY) || part.pathEdgeIds().isEmpty()
                || !full.switches().entrySet().containsAll(part.switches().entrySet())
                || !full.lockedSections().containsAll(part.lockedSections())
                || !full.overlapSections().containsAll(part.overlapSections()))return false;
        if(!full.movement().equals("through") && !full.trackId().equals(part.trackId()))return false;
        int at=Collections.indexOfSubList(full.pathEdgeIds(),part.pathEdgeIds());
        return at>=0 && part.headings().size()==part.pathEdgeIds().size()
                && full.headings().size()==full.pathEdgeIds().size()
                && full.headings().subList(at,at+part.headings().size()).equals(part.headings());
    }

    private static void removeCoveredRoutes(DispatchSavedData data,ActiveStationRoute authority){
        for(var other:data.routesForStation(authority.stationId())){
            if(!covers(authority,other) || other.approachLocked() && !authority.approachLocked())continue;
            if(other.origin()!=null && !other.origin().equals(authority.origin()))continue;
            data.releaseStationRoute(other.id());
        }
    }

    private static final Map<DispatchSavedData,List<TrainPosition>> TRAFFIC = new java.util.WeakHashMap<>();

    /** A stopped train can still occupy the final edge when its next duty starts. */
    public static void handOverCompletedRoutes(MinecraftServer server, RailwayOperations.Run run, String train) {
        if(train==null || train.isBlank() || run.vehicle==null)return;
        var data=DispatchSavedData.get(server);
        if(data.activeStationRoutes().isEmpty())return;
        var completed=new HashSet<String>();
        for(var previous:RailwayOperations.get(server).runs()){
            if(run.vehicle.equals(previous.vehicle) && previous.state.equals("COMPLETE")
                    || run.vehicle.equals(previous.releasedVehicle))
                completed.add("run:"+previous.id);
        }
        for(var route:List.copyOf(data.activeStationRoutes().values())){
            if(!completed.contains(route.source()) || !train.equals(route.occupyingTrainId())
                    || !route.couplingTarget().isEmpty() || route.phase().equals(ActiveStationRoute.PHASE_DELAY))continue;
            transferRoute(data,route,"run:"+run.id,train);
        }
    }

    // The consist hash changes even when the same cab continues the same run.
    // Keep proof of the actual reservation in this server session only.
    private record Reservation(UUID vehicle, UUID controller, String consist) {}
    private static final Map<DispatchSavedData, Map<UUID, Reservation>> RESERVATIONS = new java.util.WeakHashMap<>();

    private static void remember(DispatchSavedData data, ActiveStationRoute route, RailwayOperations.Run run) {
        if (run.vehicle == null || run.controller == null || !route.couplingTarget().isEmpty()) return;
        RESERVATIONS.computeIfAbsent(data, ignored -> new HashMap<>()).putIfAbsent(route.id(),
                new Reservation(run.vehicle, run.controller, route.occupyingTrainId()));
    }

    private static void reconcileConsist(DispatchSavedData data, RailwayOperations.Run run, String trainId) {
        var known = RESERVATIONS.get(data);
        if (known == null || trainId == null || !trainId.startsWith("consist:")) return;
        String source = "run:" + run.id;
        var traffic = TRAFFIC.getOrDefault(data, List.of());
        for (var route : List.copyOf(data.activeStationRoutes().values())) {
            if (!source.equals(route.source()) || trainId.equals(route.occupyingTrainId())
                    || !route.couplingTarget().isEmpty() || ActiveStationRoute.PHASE_DELAY.equals(route.phase())) continue;
            var previous = known.get(route.id());
            if (previous == null || !previous.vehicle().equals(run.vehicle) || !previous.controller().equals(run.controller)
                    || !previous.consist().equals(route.occupyingTrainId())) continue;

            // The new footprint must be visible on the locked path. During a split
            // the detached portion remains a foreign train until physically clear.
            boolean onPath = false;
            boolean conflict = false;
            for (var train : traffic) {
                boolean overlaps = !Collections.disjoint(train.occupiedEdges(), route.pathEdgeIds());
                if (train.id().equals(trainId)) {
                    onPath = overlaps;
                } else if (train.id().equals(previous.consist()) || overlaps
                        || !Collections.disjoint(train.occupiedEdges(), route.crossingEdges())
                        || !Collections.disjoint(train.occupiedGroups(), route.lockedSections())
                        || !Collections.disjoint(train.occupiedGroups(), route.overlapSections())) {
                    conflict = true;
                    break;
                }
            }
            if (!onPath || conflict) continue;
            transferRoute(data, route, source, trainId);
            known.put(route.id(), new Reservation(run.vehicle, run.controller, trainId));
        }
    }

    private static void transferRoute(DispatchSavedData data,ActiveStationRoute route,String owner,String train){
        data.replaceStationRoute(new ActiveStationRoute(route.id(),route.stationId(),route.approachId(),route.trackId(),
                owner,route.phase(),route.switches(),route.pathEdgeIds(),route.pathSections(),route.lockedSections(),
                route.overlapSections(),route.changedTick(),route.releaseAtTick(),train,route.crossingEdges(),"",
                route.headings(),route.origin(),route.terminal(),route.movement()));
    }

    /** Keep the original locks and travel direction when the physical consist changes. */
    public static void rebindCoupling(MinecraftServer server, RailwayOperations.Run run, String train, boolean joined) {
        var data=DispatchSavedData.get(server);
        String owner="run:"+run.id;
        for(var route:List.copyOf(data.activeStationRoutes().values())){
            if(!route.occupyingTrainId().equals(run.couplingOwner) || route.phase().equals(ActiveStationRoute.PHASE_DELAY))continue;
            boolean designated=joined && route.couplingTarget().equals(run.couplingPartner);
            if(!owner.equals(route.source()) && !(designated && route.source().equals("coupling")))continue;
            if(!route.couplingTarget().isEmpty() && !designated)continue;
            transferRoute(data,route,owner,train);
        }
        var snapshots=jp.omiyalab.omiyasignals.OmiyaEvents.snapshotsFor(server);
        if(snapshots!=null){
            snapshots.updateSignals(server,data);
            TRAFFIC.put(data,List.copyOf(collectTrains(snapshots.physicalTrains())));
        }
    }

    private SignalPoint boundOrigin(StationZone station,UUID approach,UUID track,RoutePlan plan,String source){
        if(station==null)return null;
        boolean dep=source.equals("departure");
        String prefix=(dep?"d;":"r;")+station.id()+";"+(dep?track:approach)+";";
        String goal=(dep?approach:track).toString();
        SignalPoint first=null;
        for(var point:boundHeads(prefix,goal)){
            int index=plan.pathEdgeIds().indexOf(point.edge());
            if(index<0)continue;
            if(first==null || index<plan.pathEdgeIds().indexOf(first.edge()) ||
                    point.edge().equals(first.edge()) && !first.passed(point.fraction(),plan.headings().get(index)))first=point;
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
            String source,long tick,RoutePlan plan,String allowedTrain,boolean commit,boolean coupling,String requestedTarget,SignalPoint origin,SignalPoint terminal,String movement) {
        var station = data.getStation(stationId);
        checkPlacement(data,station.dimension(),stationId,plan.pathEdgeIds(),plan.crossingEdges());
        if(origin==null && source.startsWith("run:"))origin=boundOrigin(data.getStation(stationId),approachId,trackId,plan,movement);

        for (var existing : data.routesForStation(stationId)) {
            if (!existing.phase().equals("delay") && (allowedTrain==null || allowedTrain.equals(existing.occupyingTrainId()))
                    && existing.source().equals(source) && existing.approachId().equals(approachId) && existing.trackId().equals(trackId) && existing.pathEdgeIds().equals(plan.pathEdgeIds())
                    && existing.headings().equals(plan.headings()) && java.util.Objects.equals(existing.origin(),origin)
                    && java.util.Objects.equals(existing.terminal(),terminal) && existing.switches().equals(plan.switches())) return existing;
        }
        var traffic = TRAFFIC.getOrDefault(data, List.of());
        String entryEdge = plan.pathEdgeIds().getFirst();
        var destination = station.tracks().stream().filter(t -> t.id().equals(trackId)).findFirst();
        List<String> departureBerth=source.equals("departure")?destination.map(StationTrack::edgeIds).orElse(List.of()):List.of();
        String entrance=origin!=null?origin.edge():station.approaches().stream().filter(a->a.id().equals(approachId))
                .map(StationApproach::edgeId).findFirst().orElse(entryEdge);
        int entranceIndex=plan.pathEdgeIds().indexOf(entrance);
        var approachEdges=plan.pathEdgeIds().subList(0,Math.max(0,entranceIndex)+1);
        String waitingTrain = null;
        if (allowedTrain == null) {
            List<TrainPosition> waiting;
            if (departureBerth.isEmpty()) {
                final var signal=origin;
                waiting = traffic.stream().filter(t -> awaitingEntry(t,plan,approachEdges,signal)).toList();
                if(waiting.size()>1)throw new RouteBlocked("进口有多列候车，无法唯一确定接车对象",entrance,"",stationId,"");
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
                        && !(train.id().equals(waitingTrain) && (departureBerth.isEmpty()?approachEdges.contains(edge):departureBerth.contains(edge)))
                        && !(train.id().equals(targetTrain) && berth.contains(edge)))
                    throw new RouteBlocked("申请的进路或交叉轨段已有车辆占用",edge,"",stationId,train.id());
            }
        }
        ActiveStationRoute active = new ActiveStationRoute(
            UUID.randomUUID(), stationId, approachId, trackId, source, ActiveStationRoute.PHASE_SET,
            plan.switches(), plan.pathEdgeIds(), plan.pathSections(), plan.lockedSections(),
            plan.overlapSections(), tick, 0, allowedTrain == null ? waitingTrain : allowedTrain, plan.crossingEdges(),targetTrain,plan.headings(),origin,terminal,movement
        );
        for (var reserved : data.activeStationRoutes().values()) {
            boolean sameRun = source.startsWith("run:") && reserved.source().equals(source)
                    && reserved.occupyingTrainId().equals(allowedTrain) && !reserved.phase().equals(ActiveStationRoute.PHASE_DELAY);
            if (sameRun && RouteInterlock.compatibleLocks(reserved, active)) continue;
            String location = RouteInterlock.conflictLocation(active, reserved);
            if (location == null) continue;
            if (waitingTrain != null && entranceIndex >= 0
                    && RouteInterlock.connectsReception(reserved, active, approachEdges.size())) continue;
            boolean turnout = active.switches().containsKey(location);
            String reason = turnout ? "同一道岔锁向冲突" : "相同或交叉轨段冲突";
            String heldBy = routeLabel(data.getStation(reserved.stationId()), reserved);
            throw new RouteBlocked(reason + " · " + heldBy + " · " + phaseLabel(reserved.phase()),
                    turnout ? "" : location, turnout ? location : "", stationId, reserved.source());
        }
        if(!commit)return active;
        ActiveStationRoute updated=active;
        if(source.startsWith("run:")){
            // A longer request may include a prefix just released behind the tail.
            // Preserve the identity and phase of the original reservation.
            for(var previous:data.routesForStation(stationId)){
                if(!covers(active,previous))continue;
                updated=new ActiveStationRoute(previous.id(),stationId,
                        station.approaches().stream().anyMatch(a->a.id().equals(previous.approachId()))?previous.approachId():approachId,
                        trackId,source,previous.phase(),plan.switches(),plan.pathEdgeIds(),plan.pathSections(),
                        plan.lockedSections(),plan.overlapSections(),previous.changedTick(),0,allowedTrain,
                        plan.crossingEdges(),targetTrain,plan.headings(),previous.origin()!=null?previous.origin():origin,terminal,movement);
                break;
            }
            removeCoveredRoutes(data,updated);
        }
        if(source.startsWith("run:")) REQUESTED.computeIfAbsent(data,key->new HashMap<>()).put(updated.id(),tick);
        data.applyStationRoute(updated);
        DispatchManager.rerouteCreateTrains();
        return updated;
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
        var reservations = RESERVATIONS.get(data);
        if (reservations != null) reservations.keySet().removeIf(id -> data.getActiveRoute(id) == null);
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

    private static List<TrainPosition> collectTrains(List<PhysicalTrainView> physicalTrains) {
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
                Math.abs(train.speed())<.0025, train.occupiedGroups(),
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

    /** Only a confirmed removal can explain an absent owner. Recheck the full footprint before release. */
    public static void releaseRetired(DispatchSavedData data, UUID run, List<PhysicalTrainView> physicalTrains) {
        var traffic=collectTrains(physicalTrains);
        String source="run:"+run;
        boolean changed=false;
        for(var route:List.copyOf(data.activeStationRoutes().values())) {
            if(!source.equals(route.source()) || ActiveStationRoute.PHASE_DELAY.equals(route.phase())) continue;
            boolean occupied=traffic.stream().anyMatch(train->train.id().equals(route.occupyingTrainId())
                    || !Collections.disjoint(train.occupiedEdges(),route.pathEdgeIds())
                    || !Collections.disjoint(train.occupiedEdges(),route.crossingEdges())
                    || !Collections.disjoint(train.occupiedGroups(),route.lockedSections())
                    || !Collections.disjoint(train.occupiedGroups(),route.overlapSections()));
            if(!occupied) {
                data.releaseStationRoute(route.id());
                changed=true;
            }
        }
        if(changed) DispatchManager.rerouteCreateTrains();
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
            String entrySignal=route.origin()!=null?route.origin().edge():entry;
            if(route.origin()==null && approach!=null && !route.departing(station) && route.pathEdgeIds().contains(approach.edgeId()))
                entrySignal=approach.edgeId();
            int signalIndex=route.pathEdgeIds().indexOf(entrySignal);
            int frontIndex=occupant==null || occupant.headEdgeId()==null?-1:route.pathEdgeIds().indexOf(occupant.headEdgeId());
            boolean onApproach=!previouslyEntered && frontIndex>=0 && frontIndex<=signalIndex;
            if(onApproach && frontIndex==signalIndex && route.origin()!=null && occupant.front()!=null && signalIndex<route.headings().size()){
                String heading=route.headings().get(signalIndex);
                double front=entrySignal.endsWith("~"+heading)?occupant.front().high():occupant.front().low();
                if(route.origin().passed(front,heading))onApproach=false;
            }
            if (!previouslyEntered && !onApproach && occupant != null && station != null
                    && route.departing(station) && occupant.headEdgeId() != null
                    && (route.origin()==null || !route.pathEdgeIds().contains(occupant.headEdgeId()))) {
                onApproach = station.tracks().stream().anyMatch(t -> t.id().equals(route.trackId())
                        && t.edgeIds().contains(occupant.headEdgeId()) && t.edgeIds().containsAll(occupant.occupiedEdges()));
            }
            boolean onPath = occupant != null && (!onApproach || route.origin()==null && route.pathEdgeIds().size()==1)
                    && occupies(occupant, occupancy.getOrDefault(occupant.id(), Set.of()), route);
            String nextPhase = RouteInterlock.nextPhase(onApproach, onPath);
            boolean ownerMissing = !route.occupyingTrainId().isEmpty()
                    && trains.stream().noneMatch(train -> train.id().equals(route.occupyingTrainId()) && !train.occupiedEdges().isEmpty());
            boolean delayed=ActiveStationRoute.PHASE_DELAY.equals(route.phase());
            // Without an entrance mast, the first edge can itself be part of a
            // multi-edge berth. A stopped arrival may never leave APPROACH.
            boolean unboundArrival = route.origin() == null && route.source().startsWith("run:")
                    && "arrival".equals(route.movement());
            if ((previouslyEntered || delayed || unboundArrival) && (!delayed || tick >= route.releaseAtTick())
                    && berthedOwner(route,station,occupant,trains)){
                data.releaseStationRoute(route.id());
                autoLastSeen.remove(route.id());
                DispatchManager.rerouteCreateTrains();
                DispatchLog.record(data,server,DispatchLog.ACTOR_SYSTEM,"route.release",route.id().toString(),
                        routeLabel(station,route)+" / 本列已在目标股道停妥，咽喉出清");
                continue;
            }
            if (delayed) {
                if (tick >= route.releaseAtTick() && !onPath && !ownerMissing && !foreignOccupancy(route,trains)) {
                    data.releaseStationRoute(route.id());
                    DispatchManager.rerouteCreateTrains();
                    DispatchLog.record(data, server, DispatchLog.ACTOR_SYSTEM, "route.release", route.id().toString(),
                        routeLabel(station, route) + " / 延时解锁完成");
                }
                continue;
            }

            if (ActiveStationRoute.PHASE_OCCUPIED.equals(route.phase()) && occupant==null) {
                if (ownerMissing || foreignOccupancy(route,trains)) continue;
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

    private static boolean berthedOwner(ActiveStationRoute route,StationZone station,TrainPosition train,List<TrainPosition> traffic){
        if(station==null || train==null || !train.stopped() || !train.id().equals(route.occupyingTrainId())
                || route.departing(station) || !route.couplingTarget().isEmpty()
                || train.occupiedEdges().isEmpty() || train.headEdgeId()==null || route.pathEdgeIds().isEmpty())return false;
        var berth=station.tracks().stream().filter(t->t.id().equals(route.trackId())).findFirst().orElse(null);
        if(berth==null || !berth.edgeIds().contains(route.pathEdgeIds().getLast())
                || !berth.edgeIds().contains(train.headEdgeId()) || outside(berth,train)!=null)return false;
        return !foreignOccupancy(route,traffic);
    }

    private static boolean foreignOccupancy(ActiveStationRoute route,List<TrainPosition> traffic){
        for(var other:traffic){
            if(other.id().equals(route.occupyingTrainId()) || other.id().equals(route.couplingTarget()))continue;
            for(String edge:other.occupiedEdges()){
                if(route.pathEdgeIds().contains(edge) || route.crossingEdges().contains(edge))return true;
            }
        }
        return false;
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
                route.headings().subList(tail, path.size()),route.origin(),route.terminal(),route.movement());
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

    private static boolean awaitingEntry(TrainPosition train,RoutePlan plan,List<String> approach,SignalPoint origin){
        // At rest a bogey group may report an arbitrary travel direction. Its physical
        // footprint and the side of the entrance mast identify the waiting consist.
        String contact=train.headEdgeId();
        if(contact==null || !approach.contains(contact)){
            if(!train.stopped || train.occupiedEdges().stream().noneMatch(approach::contains))return false;
            contact=approach.stream().filter(train.occupiedEdges()::contains).reduce((a,b)->b).orElseThrow();
        }
        if(!train.stopped && !(contact.equals(train.edgeId()) && plan.headings().get(plan.pathEdgeIds().indexOf(contact)).equals(train.headingNodeId())))return false;
        if(origin!=null){
            var extent=train.extents().get(origin.edge());
            if(extent==null && train.occupiedEdges().contains(origin.edge()))return false;
            if(extent!=null){
                int index=plan.pathEdgeIds().indexOf(origin.edge());
                String heading=plan.headings().get(index);
                double nose=origin.edge().endsWith("~"+heading)?extent.high():extent.low();
                if(origin.passed(nose,heading) && Math.abs(nose-origin.fraction())>1e-8)return false;
            }
        }
        return true;
    }

    private boolean occupies(TrainPosition train, Set<UUID> groups, ActiveStationRoute route) {
        if (train.occupiedEdges().stream().anyMatch(route.pathEdgeIds()::contains)) {
            return true;
        }
        return train.occupiedEdges().isEmpty() && groups.stream().anyMatch(route.pathSections()::contains);
    }

    private static TrainPosition createPosition(Train train) {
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
            RailIds.edge(point.edge), Math.abs(train.speed)<.0025, Set.copyOf(train.occupiedSignalBlocks.keySet()), spans.keySet(),spans,TrainOccupancy.Extent.point(RailIds.fraction(point.edge,point.position))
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

    private List<DirectedEdge> findRoute(StationZone station, String sourceEdgeId, List<String> targetEdgeIds,Set<String> unavailable, Map<String,String> fixedTurnouts,SignalPoint origin,SignalPoint terminal) {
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

        return path;
    }

    /** Follow the selected track through its subdivisions. Stop at ambiguous branches. */
    private List<DirectedEdge> continuation(List<DirectedEdge> path, Set<String> allowed, boolean before){
        var leg=before?path.getFirst():path.getLast();
        var result=new ArrayList<DirectedEdge>();
        if(!allowed.contains(RailIds.edge(leg.edge())))return result;
        for(var existing:path)allowed.remove(RailIds.edge(existing.edge()));
        while(!allowed.isEmpty()){
            var nextNode=before?leg.from():leg.to();
            var graph=leg.graph();
            DirectedEdge next=null;
            for(var adjacent:graph.getConnectionsFrom(nextNode).keySet()){
                var from=before?adjacent:nextNode;
                var to=before?nextNode:adjacent;
                if(!allowed.contains(RailIds.edge(from,to)))continue;
                var edge=graph.getConnectionsFrom(from).get(to);
                if(edge==null || !(before?geometricallyCompatible(edge,leg.edge()):geometricallyCompatible(leg.edge(),edge)))continue;
                if(next!=null)return result;
                next=new DirectedEdge(graph,from,to,edge);
            }
            if(next==null)break;
            result.add(next);allowed.remove(RailIds.edge(next.edge()));leg=next;
        }
        return result;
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
        return station.name()+" "+(route.departing(station)?track+" → "+approach:approach+" → "+track);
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
        String headEdgeId, boolean stopped,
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
