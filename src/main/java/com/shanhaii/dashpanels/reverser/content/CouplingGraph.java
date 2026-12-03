package com.shanhaii.dashpanels.reverser.content;

import java.util.*;

/** Small deterministic graph helper shared by server control and regression checks. */
public final class CouplingGraph {
    private CouplingGraph() { }
    public static <T> List<Set<T>> components(Map<T, Set<T>> graph) {
        Set<T> visited = new HashSet<>();
        List<Set<T>> result = new ArrayList<>();
        for (T start : graph.keySet()) {
            if (visited.contains(start)) continue;
            Set<T> component = new LinkedHashSet<>();
            ArrayDeque<T> queue = new ArrayDeque<>(); queue.add(start);
            while (!queue.isEmpty()) {
                T next = queue.remove();
                if (!visited.add(next)) continue;
                component.add(next); queue.addAll(graph.getOrDefault(next, Set.of()));
            }
            result.add(component);
        }
        return result;
    }
    public static boolean canTransmit(int transmitters, boolean duplicateController) {
        return transmitters == 1 && !duplicateController;
    }
}
