package jp.omiyalab.omiyasignals.model;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public record ActiveStationRoute(
    UUID id,
    UUID stationId,
    UUID approachId,
    UUID trackId,
    String source,
    String phase,
    Map<String, String> switches,
    List<String> pathEdgeIds,
    Set<UUID> pathSections,
    Set<UUID> lockedSections,
    Set<UUID> overlapSections,
    long changedTick,
    long releaseAtTick,
    String occupyingTrainId,
    Set<String> crossingEdges, String couplingTarget, List<String> headings, SignalPoint origin, SignalPoint terminal,
    String movement
) {
    public static final String PHASE_SET = "set";
    public static final String PHASE_APPROACH = "approach";
    public static final String PHASE_OCCUPIED = "occupied";
    public static final String PHASE_DELAY = "delay";

    public ActiveStationRoute(UUID id, UUID stationId, UUID approachId, UUID trackId, String source,
            String phase, Map<String,String> switches, List<String> pathEdgeIds, Set<UUID> pathSections,
            Set<UUID> lockedSections, Set<UUID> overlapSections, long changedTick, long releaseAtTick,
            String occupyingTrainId) {
        this(id,stationId,approachId,trackId,source,phase,switches,pathEdgeIds,pathSections,lockedSections,
                overlapSections,changedTick,releaseAtTick,occupyingTrainId,Set.of());
    }
    public ActiveStationRoute(UUID id, UUID stationId, UUID approachId, UUID trackId, String source,
            String phase, Map<String,String> switches, List<String> pathEdgeIds, Set<UUID> pathSections,
            Set<UUID> lockedSections, Set<UUID> overlapSections, long changedTick, long releaseAtTick,
            String occupyingTrainId, Set<String> crossings) {
        this(id,stationId,approachId,trackId,source,phase,switches,pathEdgeIds,pathSections,lockedSections,
                overlapSections,changedTick,releaseAtTick,occupyingTrainId,crossings,"",List.of());
    }
    public ActiveStationRoute(UUID id, UUID stationId, UUID approachId, UUID trackId, String source,
            String phase, Map<String,String> switches,List<String> pathEdgeIds,Set<UUID> pathSections,
            Set<UUID> lockedSections,Set<UUID> overlapSections,long changedTick,long releaseAtTick,String owner,
            Set<String> crossingEdges,String couplingTarget,List<String> headings){
        this(id,stationId,approachId,trackId,source,phase,switches,pathEdgeIds,pathSections,lockedSections,
                overlapSections,changedTick,releaseAtTick,owner,crossingEdges,couplingTarget,headings,null,null);
    }

    public ActiveStationRoute(UUID id, UUID stationId, UUID approachId, UUID trackId, String source,
            String phase, Map<String,String> switches, List<String> pathEdgeIds, Set<UUID> pathSections,
            Set<UUID> lockedSections, Set<UUID> overlapSections, long changedTick, long releaseAtTick,
            String occupyingTrainId, Set<String> crossingEdges, String couplingTarget, List<String> headings,
            SignalPoint origin, SignalPoint terminal) {
        this(id,stationId,approachId,trackId,source,phase,switches,pathEdgeIds,pathSections,lockedSections,
                overlapSections,changedTick,releaseAtTick,occupyingTrainId,crossingEdges,couplingTarget,headings,origin,terminal,"");
    }

    public boolean departing(StationZone station) {
        if (!movement.isEmpty()) return movement.equals("departure");
        if (source.equals("departure")) return true;
        return source.startsWith("run:") && station!=null && !pathEdgeIds.isEmpty()
                && station.tracks().stream().anyMatch(t -> t.id().equals(trackId)
                        && t.edgeIds().contains(pathEdgeIds.getFirst()) && !t.edgeIds().contains(pathEdgeIds.getLast()));
    }

    public boolean permits(String edge, String heading) {
        int i=pathEdgeIds.indexOf(edge);
        return i>=0 && i<headings.size() && headings.get(i).equals(heading);
    }
    public ActiveStationRoute {
        headings = List.copyOf(headings);
        couplingTarget = couplingTarget == null ? "" : couplingTarget;
        crossingEdges=Set.copyOf(crossingEdges);
        source = source == null || source.isBlank() ? "manual" : source;
        phase = phase == null || phase.isBlank() ? PHASE_SET : phase;
        switches = Map.copyOf(switches);
        pathEdgeIds = List.copyOf(pathEdgeIds);
        pathSections = Set.copyOf(pathSections);
        lockedSections = Set.copyOf(lockedSections);
        overlapSections = Set.copyOf(overlapSections);
        occupyingTrainId = occupyingTrainId == null ? "" : occupyingTrainId;
    }

    public ActiveStationRoute withPhase(String nextPhase, long tick, String trainId) {
        return new ActiveStationRoute(
            id, stationId, approachId, trackId, source, nextPhase, switches, pathEdgeIds,
            pathSections, lockedSections, overlapSections, tick, releaseAtTick, trainId, crossingEdges, couplingTarget, headings,origin,terminal,movement
        );
    }

    public ActiveStationRoute withLocked(Set<UUID> nextLocked, long tick) {
        return new ActiveStationRoute(
            id, stationId, approachId, trackId, source, phase, switches, pathEdgeIds,
            pathSections, nextLocked, overlapSections, tick, releaseAtTick, occupyingTrainId, crossingEdges, couplingTarget, headings,origin,terminal,movement
        );
    }

    public ActiveStationRoute withReleaseAt(long tick, long releaseTick) {
        return new ActiveStationRoute(
            id, stationId, approachId, trackId, source, PHASE_DELAY, switches, pathEdgeIds,
            pathSections, lockedSections, overlapSections, tick, releaseTick, occupyingTrainId, crossingEdges, couplingTarget, headings,origin,terminal,movement
        );
    }

    public boolean approachLocked() {
        return PHASE_APPROACH.equals(phase) || PHASE_OCCUPIED.equals(phase) || PHASE_DELAY.equals(phase);
    }
}
