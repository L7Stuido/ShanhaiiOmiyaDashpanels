package jp.omiyalab.omiyasignals.rail;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import jp.omiyalab.omiyasignals.model.ActiveStationRoute;

public final class RouteInterlock {
    public static final int RELEASE_DELAY_TICKS = 100;
    public static final int AUTO_CLEAR_TICKS = 100;

    private RouteInterlock() {}

    public static boolean conflicts(ActiveStationRoute left, ActiveStationRoute right) {
        return conflictLocation(left,right) != null;
    }

    public static String conflictLocation(ActiveStationRoute left, ActiveStationRoute right) {
        if (left==null || right==null || left.id().equals(right.id())) return null;
        for (String edge : left.pathEdgeIds())
            if (right.pathEdgeIds().contains(edge) || right.crossingEdges().contains(edge)) return edge;
        for (String edge : right.pathEdgeIds()) if (left.crossingEdges().contains(edge)) return edge;
        for (var turnout : left.switches().entrySet()) {
            String other=right.switches().get(turnout.getKey());
            if (other!=null && !other.equals(turnout.getValue())) return turnout.getKey();
        }
        return null;
    }

    /**
     * A manual reception may extend back to the waiting train on the last
     * interstation block. Only the incoming suffix and the approach prefix
     * may coincide. The upstream lock remains in force until the tail clears.
     */
    static boolean connectsReception(ActiveStationRoute upstream, ActiveStationRoute reception, int approachLength) {
        if (!"manual".equals(reception.source()) || !"arrival".equals(reception.movement())
                || !upstream.source().startsWith("run:") || upstream.stationId().equals(reception.stationId())
                || !("departure".equals(upstream.movement()) || "through".equals(upstream.movement()))
                || ActiveStationRoute.PHASE_DELAY.equals(upstream.phase())
                || upstream.terminal() != null || reception.terminal() != null
                || !upstream.couplingTarget().isEmpty() || !reception.couplingTarget().isEmpty()
                || reception.occupyingTrainId().isEmpty()
                || !reception.occupyingTrainId().equals(upstream.occupyingTrainId())) return false;

        var incoming = upstream.pathEdgeIds();
        var path = reception.pathEdgeIds();
        if (incoming.size() != upstream.headings().size() || path.size() != reception.headings().size()
                || approachLength <= 0 || approachLength >= path.size()) return false;
        int first = incoming.indexOf(path.getFirst());
        int overlap = incoming.size() - first;
        if (first < 0 || overlap > approachLength
                || !incoming.subList(first, incoming.size()).equals(path.subList(0, overlap))
                || !upstream.headings().subList(first, incoming.size()).equals(reception.headings().subList(0, overlap))
                || !Collections.disjoint(incoming, path.subList(overlap, path.size()))) return false;
        return compatibleLocks(upstream, reception);
    }

    static boolean compatibleLocks(ActiveStationRoute left, ActiveStationRoute right) {
        for (var lock : left.switches().entrySet()) {
            String other = right.switches().get(lock.getKey());
            if (other != null && !other.equals(lock.getValue())) return false;
        }
        return Collections.disjoint(left.crossingEdges(), right.pathEdgeIds())
                && Collections.disjoint(right.crossingEdges(), left.pathEdgeIds());
    }

    public static String nextPhase(boolean onApproach, boolean onPath) {
        if (onPath) {
            return ActiveStationRoute.PHASE_OCCUPIED;
        }
        if (onApproach) {
            return ActiveStationRoute.PHASE_APPROACH;
        }
        return ActiveStationRoute.PHASE_SET;
    }

    public static boolean immediateReleaseAllowed(String phase) {
        return phase == null
            || ActiveStationRoute.PHASE_SET.equals(phase);
    }

    public static Set<UUID> sectionalUnlock(List<UUID> orderedPath, Set<UUID> occupied, Set<UUID> overlap) {
        Set<UUID> keep = new HashSet<>(overlap);
        int lastOccupied = -1;
        for (int index = 0; index < orderedPath.size(); index++) {
            if (occupied.contains(orderedPath.get(index))) {
                lastOccupied = index;
            }
        }
        if (lastOccupied < 0) {
            keep.addAll(orderedPath);
            return keep;
        }
        for (int index = lastOccupied; index < orderedPath.size(); index++) {
            keep.add(orderedPath.get(index));
        }
        return keep;
    }

}
