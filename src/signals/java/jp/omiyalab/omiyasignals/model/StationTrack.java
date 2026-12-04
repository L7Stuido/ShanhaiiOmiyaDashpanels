package jp.omiyalab.omiyasignals.model;

import java.util.List;
import java.util.UUID;

public record StationTrack(UUID id, String name, List<String> edgeIds, String matchPattern,
                           List<String> endpointIds, UUID sectionId, List<Span> spans) {
    public record Span(String edgeId, double start, double end) {}
    public StationTrack(UUID id, String name, List<String> edgeIds, String matchPattern) {
        this(id, name, edgeIds, matchPattern, List.of(), null, List.of());
    }
    public StationTrack withSpans(List<Span> resolved) {
        return new StationTrack(id, name, resolved.stream().map(Span::edgeId).distinct().toList(),
                matchPattern, endpointIds, sectionId, resolved);
    }
    public boolean contains(String edge, double low, double high) {
        if (spans.isEmpty()) return edgeIds.contains(edge);
        double end = low;
        for (var s : spans.stream().filter(s -> s.edgeId.equals(edge))
                .sorted(java.util.Comparator.comparingDouble(s -> Math.min(s.start,s.end))).toList()) {
            if (Math.min(s.start,s.end) > end+1e-8) break;
            if (Math.max(s.start,s.end) < low-1e-8) continue;
            end = Math.max(end, Math.max(s.start,s.end));
            if (end >= high-1e-8) return true;
        }
        return false;
    }

    public StationTrack {
        endpointIds = List.copyOf(endpointIds);
        spans = List.copyOf(spans);
        edgeIds = List.copyOf(edgeIds);
    }
}
