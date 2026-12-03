package jp.omiyalab.omiyasignals.rail;

import java.util.HashSet;
import java.util.function.Function;
import java.util.function.Predicate;

/** Computes four-aspect propagation along a directed successor chain. */
public final class SignalPropagation {
    private SignalPropagation() {}

    public static <T> int power(T section, Predicate<T> blocked, Function<T, T> successor) {
        var visited = new HashSet<T>();
        T current = section;
        // Three successive protected blocks produce red/yellow/green-yellow;
        // a fourth block is beyond the propagation distance and remains green.
        for (int distance = 0; distance < 3; distance++) {
            if (current == null) return 0;
            // Re-entering a section means the directed graph is cyclic; stop
            // propagation rather than allowing a stale cycle to claim green.
            if (!visited.add(current)) return 9;
            if (blocked.test(current)) return 9 - distance * 3;
            current = successor.apply(current);
        }
        return 0;
    }
}
