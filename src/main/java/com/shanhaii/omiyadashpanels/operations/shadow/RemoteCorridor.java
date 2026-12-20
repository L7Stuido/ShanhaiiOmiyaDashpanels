package com.shanhaii.omiyadashpanels.operations.shadow;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.*;
import com.shanhaii.omiyadashpanels.operations.RailPosition;
import jp.omiyalab.omiyasignals.rail.RailIds;
import jp.omiyalab.omiyasignals.rail.TrainOccupancy.Extent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Distances are relative to the controlling desk at capture. Only a constant tangent can
 * translate all coupled bodies without changing their relative poses or spring preload. */
record RemoteCorridor(UUID graphId, Vec3 origin, Vec3 tangent, double back, double front, List<Span> spans) {
    record Span(String edge, String from, double start, double end, UUID group) {
        String heading() {
            int split = edge.indexOf('~');
            return edge.startsWith(from + "~") ? edge.substring(split+1) : edge.substring(0,split);
        }

        boolean overlaps(double lo, double hi) { return start <= hi && end >= lo; }

        Extent extent(double lo, double hi) {
            double a = Math.clamp((lo - start) / (end - start), 0, 1);
            double b = Math.clamp((hi - start) / (end - start), 0, 1);
            return edge.startsWith(from + "~") ? new Extent(a, b) : new Extent(1 - b, 1 - a);
        }
    }

    Vec3 at(double metres) { return origin.add(tangent.scale(metres)); }

    double clearance() { return spans.getLast().end - front - 1; }

    Map<String,Extent> occupied(double distance) {
        Map<String,Extent> result = new LinkedHashMap<>();
        for (Span span : spans) {
            if (span.overlaps(distance - back, distance + front))
                result.put(span.edge, span.extent(distance - back, distance + front));
        }
        return result;
    }

    Set<String> reservation(double distance) {
        Set<String> result = new HashSet<>();
        for (Span span : spans) if (span.end >= distance - back) result.add(span.edge);
        return result;
    }

    Set<UUID> groups(double distance) {
        Set<UUID> result = new HashSet<>();
        for (Span span : spans)
            if (span.group != null && span.overlaps(distance - back, distance + front)) result.add(span.group);
        return result;
    }

    static RemoteCorridor scan(RailPosition p, double back, double front, double target) {
        TrackGraph graph = p.graph();
        TrackEdge e = p.edge();
        Vec3 origin = e.getPosition(graph, p.position() / e.getLength());
        Vec3 tangent = e.getPosition(graph, 1).subtract(e.getPosition(graph, 0)).normalize();
        double start = -p.position();
        while (start > -back) {
            var links = graph.getConnectionsFrom(e.node1);
            if (links.size() != 2) throw new IllegalStateException("车尾跨越岔区或断轨");
            TrackNode previous = null;
            for (var node : links.keySet()) if (node != e.node2) previous = node;
            if (previous == null) throw new IllegalStateException("缺少反向轨段");
            e = graph.getConnectionsFrom(previous).get(e.node1);
            if (e == null || !(e.getLength() > .001)) throw new IllegalStateException("缺少车尾轨段");
            start -= e.getLength();
        }
        List<Span> spans = new ArrayList<>();
        while (e != null && spans.size() < 2048 && start < front + target + 1) {
            double end = start + e.getLength();
            if (e.isTurn() || !(end > start)
                    || e.getPosition(graph, 0).distanceTo(origin.add(tangent.scale(start))) > .002
                    || e.getPosition(graph, 1).distanceTo(origin.add(tangent.scale(end))) > .002) break;
            var data = e.getEdgeData();
            var group = data.getGroupAtPosition(graph, e.getLength() * .5);
            if (!Objects.equals(group, data.getGroupAtPosition(graph, .0001))
                    || !Objects.equals(group, data.getGroupAtPosition(graph, e.getLength() - .0001))) break;
            spans.add(new Span(RailIds.edge(e), RailIds.node(e.node1), start, end, group));
            var links = graph.getConnectionsFrom(e.node2);
            if (links.size() != 2) break;
            TrackEdge next = null;
            for (var link : links.values()) if (link.node2 != e.node1 && e.canTravelTo(link)) next = link;
            e = next;
            start = end;
        }
        if (spans.isEmpty() || spans.getLast().end < front) throw new IllegalStateException("车辆跨越变坡点或曲线");
        return new RemoteCorridor(graph.id, origin, tangent, back, front, List.copyOf(spans));
    }

    /** Resolve the original directed edges against the current graph, also after a restart. */
    Map<String,TrackEdge> resolve() {
        TrackGraph graph = Create.RAILWAYS.trackNetworks.get(graphId);
        if (graph == null) throw new IllegalStateException("等待原轨网加载");
        Map<String,TrackEdge> edges = new HashMap<>();
        Set<String> needed = reservation(0);
        for (var location : graph.getNodes()) {
            var node = graph.locateNode(location);
            if (node == null) continue;
            for (var edge : graph.getConnectionsFrom(node).values()) {
                String key = RailIds.edge(edge);
                if (needed.contains(key) && !edge.isTurn()
                        && edge.getPosition(graph, 1).subtract(edge.getPosition(graph, 0)).dot(tangent) > 0)
                    edges.put(key, edge);
            }
        }
        if (!edges.keySet().containsAll(needed)) throw new IllegalStateException("原轨道已发生变化");
        return edges;
    }

    void relocateAxle(CompoundTag axle, double metres, Map<String,TrackEdge> edges) {
        var segment = axle.getCompound("segment");
        if (!"straight".equals(segment.getString("type"))) throw new IllegalStateException("转向架不在直线段");
        var first = TrackNodeLocation.read(segment.getCompound("start"), null);
        var last = TrackNodeLocation.read(segment.getCompound("end"), null);
        boolean forward = last.getLocation().subtract(first.getLocation()).dot(tangent) > 0;
        for (var span : spans) {
            if (!span.overlaps(metres, metres)) continue;
            var edge = edges.get(span.edge);
            segment.put("start", (forward ? edge.node1 : edge.node2).getLocation().write(null));
            segment.put("end", (forward ? edge.node2 : edge.node1).getLocation().write(null));
            return;
        }
        throw new IllegalStateException("轮轴超出已核对区间");
    }
}
