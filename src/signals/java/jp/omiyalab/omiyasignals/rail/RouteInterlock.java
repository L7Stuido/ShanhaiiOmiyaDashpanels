package jp.omiyalab.omiyasignals.rail;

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
            || ActiveStationRoute.PHASE_SET.equals(phase)
            || ActiveStationRoute.PHASE_DELAY.equals(phase);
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
