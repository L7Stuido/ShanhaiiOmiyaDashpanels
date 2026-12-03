package com.shanhaii.dashpanels.reverser.content;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class TrainControlNetworkTest {
    @Test
    void headlightTargetsTheOppositeTerminalOfAConsist() {
        var graph = path("A", "B", "C", "D");
        assertEquals(Set.of("D"), TrainControlNetwork.oppositeTerminalVehicles(graph, graph.keySet(), "A"));
        assertEquals(Set.of("A"), TrainControlNetwork.oppositeTerminalVehicles(graph, graph.keySet(), "D"));
    }

    @Test
    void branchedConsistTargetsFarthestTerminalVehicles() {
        var graph = path("A", "B", "C");
        graph.put("D", new LinkedHashSet<>(Set.of("A")));
        graph.get("A").add("D");
        graph.get("D").add("A");
        graph.put("E", new LinkedHashSet<>(Set.of("D", "F")));
        graph.get("D").add("E");
        graph.put("F", new LinkedHashSet<>(Set.of("E")));

        assertEquals(Set.of("F"), TrainControlNetwork.oppositeTerminalVehicles(graph, graph.keySet(), "A"));
    }

    private static Map<String, Set<String>> path(String... vehicles) {
        var graph = new LinkedHashMap<String, Set<String>>();
        for (String vehicle : vehicles) graph.put(vehicle, new LinkedHashSet<>());
        for (int i = 1; i < vehicles.length; i++) {
            graph.get(vehicles[i - 1]).add(vehicles[i]);
            graph.get(vehicles[i]).add(vehicles[i - 1]);
        }
        return graph;
    }
}
