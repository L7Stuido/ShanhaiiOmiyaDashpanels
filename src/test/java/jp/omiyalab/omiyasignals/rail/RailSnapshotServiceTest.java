package jp.omiyalab.omiyasignals.rail;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RailSnapshotServiceTest {
    @Test
    void directedIntersectionCyclePropagatesFromTheOccupiedGroup() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        UUID unrelated = UUID.randomUUID();

        Map<UUID, List<UUID>> intersections = Map.of(
            a, List.of(b, c),
            b, List.of(a),
            c, List.of(),
            unrelated, List.of()
        );

        assertEquals(Set.of(a, b, c), RailSnapshotService.propagateEffectiveOccupancy(
            intersections, Set.of(c)));
    }
}
