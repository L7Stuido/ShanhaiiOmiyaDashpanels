package jp.omiyalab.omiyasignals.model;

import java.util.List;
import java.util.UUID;

public record RailLine(UUID id, String name, String color, List<String> edgeIds, List<String> endpointIds, LineLayout layout, PassengerSigns.Line passenger) {
    public RailLine(UUID id, String name, String color, List<String> edgeIds, List<String> endpointIds, LineLayout layout) {
        this(id,name,color,edgeIds,endpointIds,layout,null);
    }
    public RailLine(UUID id, String name, String color, List<String> edgeIds, List<String> endpointIds) {
        this(id, name, color, edgeIds, endpointIds, LineLayout.EMPTY);
    }
    public RailLine {
        edgeIds = List.copyOf(edgeIds);
        endpointIds = List.copyOf(endpointIds);
    }
}
