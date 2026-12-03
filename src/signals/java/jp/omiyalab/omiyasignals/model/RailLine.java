package jp.omiyalab.omiyasignals.model;

import java.util.List;
import java.util.UUID;

public record RailLine(UUID id, String name, String color, List<String> edgeIds, List<String> endpointIds) {
    public RailLine {
        edgeIds = List.copyOf(edgeIds);
        endpointIds = List.copyOf(endpointIds);
    }
}
