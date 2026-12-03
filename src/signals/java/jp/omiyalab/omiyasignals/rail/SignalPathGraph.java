package jp.omiyalab.omiyasignals.rail;

import java.util.*;
import java.util.function.BiPredicate;

/** Finds every directed track arc that belongs to at least one valid route between two boundaries. */
public final class SignalPathGraph {
    public record Arc<T>(String edgeId, String from, String to, T value) { }
    private record Key(String edgeId, String from, String to) { }

    private SignalPathGraph() { }

    public static <T> List<Arc<T>> onRoutes(String start, String end, List<Arc<T>> arcs,
                                             BiPredicate<Arc<T>, Arc<T>> canFollow) {
        Map<String, List<Arc<T>>> outgoing = new HashMap<>();
        for (Arc<T> arc : arcs) outgoing.computeIfAbsent(arc.from(), ignored -> new ArrayList<>()).add(arc);

        Map<Key, Arc<T>> reachable = new LinkedHashMap<>();
        Map<Key, Set<Key>> previous = new HashMap<>();
        Deque<Arc<T>> pending = new ArrayDeque<>();
        for (Arc<T> arc : outgoing.getOrDefault(start, List.of())) {
            if (reachable.putIfAbsent(key(arc), arc) == null) pending.addLast(arc);
        }

        while (!pending.isEmpty()) {
            Arc<T> current = pending.removeFirst();
            if (current.to().equals(end)) continue;
            Key currentKey = key(current);
            for (Arc<T> next : outgoing.getOrDefault(current.to(), List.of())) {
                if (current.edgeId().equals(next.edgeId()) || !canFollow.test(current, next)) continue;
                Key nextKey = key(next);
                previous.computeIfAbsent(nextKey, ignored -> new LinkedHashSet<>()).add(currentKey);
                if (reachable.putIfAbsent(nextKey, next) == null) pending.addLast(next);
            }
        }

        Set<Key> onRoute = new HashSet<>();
        Deque<Key> reverse = new ArrayDeque<>();
        reachable.forEach((key, arc) -> {
            if (arc.to().equals(end) && onRoute.add(key)) reverse.addLast(key);
        });
        while (!reverse.isEmpty()) {
            for (Key prior : previous.getOrDefault(reverse.removeFirst(), Set.of())) {
                if (onRoute.add(prior)) reverse.addLast(prior);
            }
        }

        List<Arc<T>> result = arcs.stream().filter(arc -> onRoute.contains(key(arc))).toList();
        if (result.stream().map(Arc::edgeId).distinct().count() > 256)
            throw new IllegalArgumentException("A signal interval can contain at most 256 tracks");
        return result;
    }

    private static Key key(Arc<?> arc) {
        return new Key(arc.edgeId(), arc.from(), arc.to());
    }
}
