package jp.omiyalab.omiyasignals.rail;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import jp.omiyalab.omiyasignals.model.ActiveStationRoute;
import org.junit.jupiter.api.Test;

class ReceptionInterlockTest {
    private static final List<String> APPROACH = List.of("block", "entry", "berth");
    private static final List<String> HEADINGS = List.of("towards-entry", "towards-berth", "stop");

    private static ActiveStationRoute route(String source, String owner, List<String> edges,
            List<String> headings, String phase, Set<String> crossings, String switchSetting) {
        return new ActiveStationRoute(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), source, phase, Map.of("points", switchSetting), edges,
                Set.of(), Set.of(), Set.of(), 0, 0, owner, crossings, "", headings, null, null,
                source.equals("manual") ? "arrival" : "departure");
    }

    private static ActiveStationRoute previous(String owner) {
        return route("run:S11", owner, List.of("departure", "block"), List.of("out", "towards-entry"),
                "occupied", Set.of(), "normal");
    }

    private static ActiveStationRoute arrival(String owner) {
        return route("manual", owner, APPROACH, HEADINGS, "set", Set.of(), "normal");
    }

    @Test void waitingConsistCanContinueAlongOneDirectedBlock() {
        var leaving = previous("S11");
        var entering = arrival("S11");
        assertTrue(RouteInterlock.conflicts(leaving, entering));
        assertTrue(RouteInterlock.connectsReception(leaving, entering, 2));
        assertFalse(RouteInterlock.connectsReception(leaving, arrival("S12"), 2));
        assertFalse(RouteInterlock.connectsReception(previous(""), arrival(""), 2));
        assertFalse(RouteInterlock.connectsReception(leaving.withReleaseAt(10, 50), entering, 2));
    }

    @Test void interlockingKeepsOpposingCrossingAndSwitchLocks() {
        var leaving = previous("S11");
        var reverse = List.of("towards-exit", "towards-berth", "stop");
        assertFalse(RouteInterlock.connectsReception(leaving,
                route("manual", "S11", APPROACH, reverse, "set", Set.of(), "normal"), 2));
        assertFalse(RouteInterlock.connectsReception(leaving,
                route("manual", "S11", APPROACH, HEADINGS, "set", Set.of("departure"), "normal"), 2));
        assertFalse(RouteInterlock.connectsReception(leaving,
                route("manual", "S11", APPROACH, HEADINGS, "set", Set.of(), "reverse"), 2));
    }

    @Test void overlapMayNotReachBeyondTheEntranceOrReenterThePath() {
        var entering = arrival("S11");
        var overlap = route("run:S11", "S11", APPROACH.subList(0, 2), HEADINGS.subList(0, 2),
                "occupied", Set.of(), "normal");
        assertTrue(RouteInterlock.connectsReception(overlap, entering, 2));
        assertFalse(RouteInterlock.connectsReception(overlap, entering, 1));
        var loop = route("run:S11", "S11", List.of("berth", "block"), List.of("stop", "towards-entry"),
                "occupied", Set.of(), "normal");
        assertFalse(RouteInterlock.connectsReception(loop, entering, 2));
    }
}
