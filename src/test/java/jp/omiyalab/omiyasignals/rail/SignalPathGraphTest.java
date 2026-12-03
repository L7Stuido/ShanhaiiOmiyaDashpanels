package jp.omiyalab.omiyasignals.rail;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class SignalPathGraphTest {
    @Test
    void includesEachBranchThatCanReachTheExit() {
        List<SignalPathGraph.Arc<String>> arcs = List.of(
            new SignalPathGraph.Arc<>("stem", "start", "junction", "stem"),
            new SignalPathGraph.Arc<>("main", "junction", "end", "main"),
            new SignalPathGraph.Arc<>("branch-a", "junction", "branch", "branch-a"),
            new SignalPathGraph.Arc<>("branch-b", "branch", "end", "branch-b"),
            new SignalPathGraph.Arc<>("dead-end", "junction", "buffer", "dead-end")
        );

        Set<String> result = SignalPathGraph.onRoutes("start", "end", arcs, (from, to) -> true)
            .stream().map(SignalPathGraph.Arc::edgeId).collect(Collectors.toSet());

        assertEquals(Set.of("stem", "main", "branch-a", "branch-b"), result);
    }

    @Test
    void requiresCompatibleTurnsBetweenTrackArcs() {
        List<SignalPathGraph.Arc<String>> arcs = List.of(
            new SignalPathGraph.Arc<>("stem", "start", "junction", "straight"),
            new SignalPathGraph.Arc<>("blocked", "junction", "end", "turnout-a"),
            new SignalPathGraph.Arc<>("valid", "junction", "end", "straight")
        );

        Set<String> result = SignalPathGraph.onRoutes("start", "end", arcs,
                (from, to) -> !from.edgeId().equals("stem") || !to.edgeId().equals("blocked"))
            .stream().map(SignalPathGraph.Arc::edgeId).collect(Collectors.toSet());

        assertEquals(Set.of("stem", "valid"), result);
    }

    @Test
    void enforcesThe256TrackLimit() {
        List<SignalPathGraph.Arc<String>> arcs = new ArrayList<>();
        for (int i = 0; i < 257; i++) {
            arcs.add(new SignalPathGraph.Arc<>("edge-" + i, "start", "end", ""));
        }

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
            () -> SignalPathGraph.onRoutes("start", "end", arcs, (from, to) -> true));
        assertTrue(failure.getMessage().contains("256"));
    }
}
