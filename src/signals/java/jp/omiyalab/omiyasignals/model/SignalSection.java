package jp.omiyalab.omiyasignals.model;

import java.util.List;
import java.util.UUID;

/** Boundary nodes remain stable across Create graph split/merge operations. */
public record SignalSection(UUID id, String name, String direction, String startNodeId,
                            String endNodeId, List<String> edgeIds, boolean closed, List<String> endpointIds,
                            String group, String color, boolean shortestPaths) {
    public static final String DEFAULT_COLOR = "#8095AC";

    public SignalSection {
        group = group == null ? "" : group.trim();
        color = color == null || color.isEmpty() ? DEFAULT_COLOR : color;
        endpointIds = endpointIds == null ? List.of() : List.copyOf(endpointIds);
        edgeIds = edgeIds == null ? List.of() : List.copyOf(edgeIds);
    }

    public SignalSection(UUID id, String name, String direction, String startNodeId, String endNodeId,
                         List<String> edgeIds, boolean closed) {
        this(id, name, direction, startNodeId, endNodeId, edgeIds, closed, List.of());
    }

    public SignalSection(UUID id, String name, String direction, String startNodeId, String endNodeId,
                         List<String> edgeIds, boolean closed, List<String> endpointIds) {
        this(id, name, direction, startNodeId, endNodeId, edgeIds, closed, endpointIds, "", DEFAULT_COLOR);
    }

    public SignalSection(UUID id, String name, String direction, String startNodeId, String endNodeId,
                         List<String> edgeIds, boolean closed, List<String> endpointIds, String group, String color) {
        this(id, name, direction, startNodeId, endNodeId, edgeIds, closed, endpointIds, group, color, false);
    }

    public SignalSection withLabel(String name, String group, String color) {
        return new SignalSection(id, name, direction, startNodeId, endNodeId, edgeIds, closed, endpointIds, group, color, shortestPaths);
    }

    public List<String> boundaries() {
        return endpointIds.isEmpty() ? List.of(startNodeId, endNodeId) : endpointIds;
    }

    public boolean bidirectional() { return "both".equals(direction); }

    public boolean isExit(String vertex) {
        return bidirectional() ? boundaries().contains(vertex) : "down".equals(direction) ? vertex.equals(startNodeId)
                : !vertex.equals(startNodeId) && boundaries().contains(vertex);
    }

    public boolean isEntry(String vertex) {
        return bidirectional() ? boundaries().contains(vertex) : "down".equals(direction) ? !vertex.equals(startNodeId) && boundaries().contains(vertex)
                : vertex.equals(startNodeId);
    }

    public String entryNodeId() { return "down".equals(direction) ? endNodeId : startNodeId; }
    public String exitNodeId() { return "down".equals(direction) ? startNodeId : endNodeId; }
    public List<String> directedEdges() { return "down".equals(direction) ? edgeIds.reversed() : edgeIds; }
}
