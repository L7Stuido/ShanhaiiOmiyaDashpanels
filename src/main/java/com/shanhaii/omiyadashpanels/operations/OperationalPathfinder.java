package com.shanhaii.omiyadashpanels.operations;

import com.google.gson.JsonObject;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import jp.omiyalab.omiyasignals.rail.RailIds;

import java.util.*;

/** Plans on track geometry, independently of temporary signal aspects and switch settings. */
public final class OperationalPathfinder {
    public record Point(String edgeId, String fromNodeId, double position) {}
    public record Waypoint(String edgeId, String fromNodeId, double position, double distanceMeters) {}
    public record Result(Point start, List<Waypoint> points, double distanceMeters) {}
    private record Located(TrackGraph graph, TrackEdge edge) {}
    private record Visit(TrackEdge edge, double entryDistance, Visit parent, Point start) {}

    private OperationalPathfinder() {}

    public static Result find(JsonObject request) {
        return find(point(request.getAsJsonObject("start")), point(request.getAsJsonObject("end")),
            request.has("reverse") && request.get("reverse").getAsBoolean(),
            request.has("allowStartReverse") && request.get("allowStartReverse").getAsBoolean(),
            request.has("targetDirected") && request.get("targetDirected").getAsBoolean());
    }

    public record ViaResult(Result first,Result second,boolean reverseAtVia) {
        public ViaResult(Result first,Result second){this(first,second,false);}
    }
    public static ViaResult through(JsonObject request){
        var start=point(request.getAsJsonObject("start"));var end=point(request.getAsJsonObject("end"));
        var via=point(request.getAsJsonObject("via"));
        validate(via);
        var at=locate(via);
        if(at==null)throw new IllegalArgumentException("插入点的轨道已失效");
        var other=new Point(via.edgeId,RailIds.node(at.edge.node2),1-via.position);
        ViaResult best=null;
        for(var facing:List.of(via,other)){
            try{
                var first=find(start,facing,request.get("reverse").getAsBoolean(),request.get("allowStartReverse").getAsBoolean(),true);
                Result second;
                boolean reverseAtVia=false;
                try {
                    second=find(facing,end,false,false,true);
                } catch(IllegalArgumentException forwardUnreachable) {
                    second=find(facing,end,true,false,true);
                    reverseAtVia=true;
                }
                if(best==null || first.distanceMeters+second.distanceMeters<best.first.distanceMeters+best.second.distanceMeters)
                    best=new ViaResult(first,second,reverseAtVia);
            }catch(IllegalArgumentException unreachable){ /* Try the other direction at this waypoint. */ }
        }
        if(best==null)throw new IllegalArgumentException("插入点无法连续连接所选两点，请检查行车方向或换向作业");
        return best;
    }

    private static Point point(JsonObject value) {
        if (value == null) throw new IllegalArgumentException("缺少寻路起点或终点");
        return new Point(value.get("edgeId").getAsString(), value.get("fromNodeId").getAsString(), value.get("position").getAsDouble());
    }

    public static Result find(Point start, Point end, boolean reverse, boolean allowStartReverse, boolean targetDirected) {
        validate(start); validate(end);
        Located source = locate(start), target = locate(end);
        if (source == null || target == null) throw new IllegalArgumentException("起点或终点轨道已失效，请刷新地图后重新选择");
        if (source.graph != target.graph) throw new IllegalArgumentException("两点不在同一连通轨道网络，无法自动寻路");
        if (!usable(source.edge) || !usable(target.edge)) throw new IllegalArgumentException("当前自动寻路不支持跨维度轨道");
        TrackGraph graph = source.graph;
        TrackEdge initial = reverse ? reversed(graph, source.edge) : source.edge;
        double initialPosition = reverse ? 1 - start.position : start.position;
        if (initial == null) throw new IllegalArgumentException("起点反向轨道不存在");

        Comparator<Visit> order = Comparator.comparingDouble(Visit::entryDistance)
            .thenComparing(v -> key(v.edge));
        PriorityQueue<Visit> frontier = new PriorityQueue<>(order);
        Map<String, Double> distances = new HashMap<>();
        seed(frontier, distances, initial, initialPosition);
        if (allowStartReverse && !reverse) {
            TrackEdge other = reversed(graph, initial);
            if (other != null) seed(frontier, distances, other, 1 - initialPosition);
        }

        Visit goal = null;
        double goalDistance = Double.POSITIVE_INFINITY, goalPosition = 0;
        while (!frontier.isEmpty()) {
            Visit current = frontier.remove();
            if (current.entryDistance > distances.getOrDefault(key(current.edge), Double.POSITIVE_INFINITY)) continue;
            if (current.entryDistance > goalDistance) break;
            boolean sameTarget = RailIds.edge(current.edge).equals(end.edgeId);
            boolean targetForward = RailIds.node(current.edge.node1).equals(end.fromNodeId);
            if (sameTarget && (!targetDirected || targetForward)) {
                double position = targetForward ? end.position : 1 - end.position;
                double distance = current.entryDistance + position * current.edge.getLength();
                if (distance >= -1.0e-6 && distance < goalDistance) {
                    goal = current; goalDistance = Math.max(0, distance); goalPosition = position;
                }
            }
            // A point behind the current position requires an explicit REVERSE, not a hidden loop.
            if (start.edgeId.equals(end.edgeId)) continue;
            var outgoing = new ArrayList<>(graph.getConnectionsFrom(current.edge.node2).values());
            outgoing.sort(Comparator.comparing(OperationalPathfinder::key));
            for (TrackEdge next : outgoing) {
                if (!usable(next) || !canFollow(current.edge, next)) continue;
                double nextDistance = current.entryDistance + current.edge.getLength();
                String key = key(next);
                if (nextDistance >= distances.getOrDefault(key, Double.POSITIVE_INFINITY)) continue;
                distances.put(key, nextDistance);
                frontier.add(new Visit(next, nextDistance, current, current.start));
            }
        }
        if (goal == null) throw new IllegalArgumentException("按当前行驶方向无法到达所选点；请检查轨道连接，或将上一作业点设为换向");

        List<Visit> path = new ArrayList<>();
        for (Visit v = goal; v.parent != null; v = v.parent) path.add(v);
        Collections.reverse(path);
        if (path.isEmpty()) path.add(goal);
        List<Waypoint> points = new ArrayList<>();
        for (Visit v : path) {
            double position = v == goal ? goalPosition : .5;
            points.add(new Waypoint(RailIds.edge(v.edge), RailIds.node(v.edge.node1), position,
                Math.max(0, v.entryDistance + position * v.edge.getLength())));
        }
        return new Result(goal.start, List.copyOf(points), goalDistance);
    }

    /** Same geometric test as Create/Signals station planning; execution still obeys interlocking. */
    public static boolean canFollow(TrackEdge incoming, TrackEdge outgoing) {
        if (incoming.node2 != outgoing.node1 || incoming.node1 == outgoing.node2) return false;
        return incoming.isInterDimensional() || outgoing.isInterDimensional()
            || incoming.getDirection(false).dot(outgoing.getDirection(true)) > 7.0 / 8.0;
    }

    private static boolean usable(TrackEdge edge) {
        return !edge.isInterDimensional() && Double.isFinite(edge.getLength()) && edge.getLength() > 0;
    }
    private static void validate(Point p) {
        if (p == null || p.edgeId == null || p.fromNodeId == null || p.edgeId.length() > 512 || p.fromNodeId.length() > 256
            || !Double.isFinite(p.position) || p.position < 0 || p.position > 1) throw new IllegalArgumentException("轨道位置或方向无效");
    }
    private static Located locate(Point p) {
        for (var graph : Create.RAILWAYS.trackNetworks.values()) for (var location : graph.getNodes()) {
            var node = graph.locateNode(location);
            if (node == null || !RailIds.node(node).equals(p.fromNodeId)) continue;
            for (var edge : graph.getConnectionsFrom(node).values())
                if (RailIds.edge(edge).equals(p.edgeId)) return new Located(graph, edge);
        }
        return null;
    }
    private static TrackEdge reversed(TrackGraph graph, TrackEdge edge) { return graph.getConnectionsFrom(edge.node2).get(edge.node1); }
    private static String key(TrackEdge edge) { return RailIds.edge(edge) + "|" + RailIds.node(edge.node1); }
    private static void seed(Queue<Visit> frontier, Map<String, Double> distances, TrackEdge edge, double position) {
        double distance = -position * edge.getLength();
        distances.put(key(edge), distance);
        frontier.add(new Visit(edge, distance, null, new Point(RailIds.edge(edge), RailIds.node(edge.node1), position)));
    }
}
