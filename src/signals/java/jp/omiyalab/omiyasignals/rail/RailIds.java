package jp.omiyalab.omiyasignals.rail;

import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;

public final class RailIds {
    private RailIds() {
    }

    public static String node(TrackNode node) {
        return node(node.getLocation());
    }

    public static String node(TrackNodeLocation location) {
        String dimension = location.getDimension() == null ? "unknown" : location.getDimension().location().toString();
        return dimension + "@" + location.getX() + "," + location.getY() + "," + location.getZ()
            + "," + location.yOffsetPixels;
    }

    public static String edge(TrackEdge edge) {
        return edge(edge.node1, edge.node2);
    }

    public static String edge(TrackNode first, TrackNode second) {
        String a = node(first);
        String b = node(second);
        return a.compareTo(b) <= 0 ? a + "~" + b : b + "~" + a;
    }

    /** Fraction from the lexically smaller endpoint, independent of the graph traversal direction. */
    public static double fraction(TrackEdge edge, double meters) {
        double t = Math.clamp(meters / edge.getLength(), 0, 1);
        return node(edge.node1).compareTo(node(edge.node2)) < 0 ? t : 1-t;
    }

    public static String route(String firstEdge, String secondEdge) {
        return firstEdge.compareTo(secondEdge) <= 0
            ? firstEdge + "|" + secondEdge
            : secondEdge + "|" + firstEdge;
    }
}
