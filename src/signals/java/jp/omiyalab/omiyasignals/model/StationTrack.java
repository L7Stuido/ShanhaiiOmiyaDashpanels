package jp.omiyalab.omiyasignals.model;

import java.util.List;
import java.util.UUID;

public record StationTrack(UUID id, String name, List<String> edgeIds, String matchPattern) {
    public StationTrack {
        edgeIds = List.copyOf(edgeIds);
    }
}
