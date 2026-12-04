package jp.omiyalab.omiyasignals.rail;

import java.util.*;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;

/** Contact extents on physical edges, including the track between successive axles. */
public final class TrainOccupancy {
    private TrainOccupancy() {}

    public record Extent(double low, double high) {
        public static Extent point(double position) { return new Extent(position, position); }
        public Extent union(Extent other) { return new Extent(Math.min(low, other.low), Math.max(high, other.high)); }
        public boolean intersects(double from, double to) { return low <= to && from <= high; }
    }

    public static Set<String> collect(TrackGraph graph, List<TravellingPoint> wheels) {
        return extents(graph, wheels).keySet();
    }

    public static Map<String, Extent> extents(TrackGraph graph, List<TravellingPoint> wheels) {
        Map<String, Extent> spans = new LinkedHashMap<>();
        TravellingPoint previous = null;
        for (TravellingPoint wheel : wheels) {
            if (wheel == null || wheel.edge == null) { previous = null; continue; }
            String id = RailIds.edge(wheel.edge);
            spans.merge(id, Extent.point(RailIds.fraction(wheel.edge, wheel.position)), Extent::union);
            if (previous != null && !id.equals(RailIds.edge(previous.edge)))
                bridge(graph, previous, wheel, spans);
            previous = wheel;
        }
        return spans;
    }

    private record Bridge(TrackNode start, TrackNode end, List<String> edges, double meters) {}

    private static void bridge(TrackGraph graph, TravellingPoint first, TravellingPoint last, Map<String, Extent> spans) {
        if (graph == null) return;
        TrackEdge from = first.edge, to = last.edge;
        Bridge best = null;
        for (TrackNode start : List.of(from.node1, from.node2)) {
            TrackNode node = start;
            double meters = start == from.node1 ? first.position : from.getLength() - first.position;
            String incoming = RailIds.edge(from);
            Set<String> between = new LinkedHashSet<>();
            while (true) {
                if (node == to.node1 || node == to.node2) {
                    meters += node == to.node1 ? last.position : to.getLength() - last.position;
                    if (best == null || meters < best.meters) best = new Bridge(start,node,List.copyOf(between),meters);
                    break;
                }
                var connections = graph.getConnectionsFrom(node);
                if (connections.size() != 2) break;
                String arrivedOn = incoming;
                var next = connections.values().stream().filter(e -> !RailIds.edge(e).equals(arrivedOn)).findFirst().orElse(null);
                if (next == null) break;
                incoming = RailIds.edge(next);
                if (incoming.equals(RailIds.edge(from)) || !between.add(incoming)) break;
                meters += next.getLength();
                node = next.node2;
            }
        }
        if (best == null) return;
        spans.merge(RailIds.edge(from), endpoint(from,best.start), Extent::union);
        spans.merge(RailIds.edge(to), endpoint(to,best.end), Extent::union);
        for (String edge : best.edges) spans.put(edge, new Extent(0,1));
    }

    private static Extent endpoint(TrackEdge edge, TrackNode node) {
        return Extent.point(RailIds.fraction(edge, node == edge.node1 ? 0 : edge.getLength()));
    }
}
