package com.shanhaii.omiyadashpanels.operations.shadow;

import com.shanhaii.omiyadashpanels.operations.shadow.ShadowBlocks.Section;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ShadowBlocksTest {
    private static final List<Section> CORRIDOR = List.of(
            new Section("A", 0, 100), new Section("B", 100, 140),
            new Section("C", 140, 210), new Section("D", 210, 350));
    private static final Set<String> ALL = Set.of("A", "B", "C", "D");
    private final ShadowBlocks blocks = new ShadowBlocks(CORRIDOR);

    @Test
    void bothNoseAndTailHoldSharedBoundary() {
        assertEquals(Set.of("A", "B"), blocks.occupied(100, 15));
        assertEquals(Set.of("A", "B", "C", "D"), blocks.occupied(210, 110));
        assertEquals(Set.of("B", "C", "D"), blocks.occupied(Math.nextUp(210.0), 110));
        assertEquals(210, blocks.authority(210, 110, Set.of("B", "C", "D")));
        assertEquals(350, blocks.authority(Math.nextUp(210.0), 110, Set.of("B", "C", "D")));
    }

    @Test
    void roundedTailDoesNotClearEarly() {
        var fractional = new ShadowBlocks(List.of(new Section("P", 0, 0.1), new Section("Q", 0.1, 1)));
        assertEquals(Set.of("P", "Q"), fractional.occupied(0.4, 0.3));
        assertEquals(Set.of("Q"), fractional.occupied(Math.nextUp(0.4), 0.3));
    }

    @Test
    void entryExitAndLongTrainsKeepAllInCorridorContacts() {
        assertEquals(Set.of(), blocks.occupied(-1, 60));
        assertEquals(Set.of("A"), blocks.occupied(0, 60));
        assertEquals(350, blocks.authority(0, 60, ALL));
        assertEquals(ALL, blocks.occupied(400, 450));
        assertEquals(Set.of("D"), blocks.occupied(410, 60));
        assertEquals(Set.of(), blocks.occupied(Math.nextUp(410.0), 60));
        assertEquals(-1, blocks.authority(-1, 60, ALL));
        assertEquals(410, blocks.authority(410, 60, ALL));
    }

    @Test
    void noAuthorityAcrossGapsOrUnpermittedBody() {
        assertEquals(98, blocks.authority(70, 40, Set.of("A", "C", "D")));
        assertEquals(208, blocks.authority(70, 40, Set.of("A", "B", "C")));
        assertEquals(99, blocks.authority(99, 40, Set.of("A")));
        assertEquals(100, blocks.authority(100, 40, Set.of("A")));
        assertEquals(170, blocks.authority(170, 100, Set.of("A", "C", "D")));
        assertEquals(170, blocks.authority(170, 100, Set.of("B", "C", "D")));
        assertEquals(170, blocks.authority(170, 100, Set.of()));
        assertEquals(170, blocks.authority(170, 100, null));
        assertEquals(350, blocks.authority(170, 20, Set.of("C", "D")));
    }

    @Test
    void physicalContactsSurviveHandoverUntilBothSourcesRelease() {
        var physical = new HashSet<>(Set.of("A", "B", "siding"));
        var held = blocks.occupied(155, 45, physical);
        assertEquals(Set.of("A", "B", "C", "siding"), held);
        assertEquals(Set.of("A", "B", "siding"), physical);
        physical.clear();
        assertEquals(Set.of("B", "C"), blocks.occupied(155, 45, physical));
        assertEquals(Set.of("A", "B", "C", "siding"), held);
        assertThrows(UnsupportedOperationException.class, () -> held.remove("A"));
        assertEquals(Set.of("D"), blocks.occupied(500, 45, Set.of("D")));
    }

    @Test
    void physicalBlockageCutsFollowingTrainsPermitUntilLastContactClears() {
        var permitted = new HashSet<>(ALL);
        permitted.removeAll(blocks.occupied(300, 50, Set.of("C")));
        assertEquals(138, blocks.authority(120, 45, permitted));
        permitted = new HashSet<>(ALL);
        permitted.removeAll(blocks.occupied(300, 50));
        assertEquals(208, blocks.authority(120, 45, permitted));
    }

    @Test
    void rejectsRepeatedIdsAndBrokenGeometryAndFreezesTheInput() {
        var mutable = new ArrayList<>(CORRIDOR);
        var copy = new ShadowBlocks(mutable);
        mutable.clear();
        assertEquals(ALL, copy.occupied(350, 350));
        assertThrows(IllegalArgumentException.class, () -> new ShadowBlocks(List.of()));
        assertThrows(IllegalArgumentException.class, () -> new ShadowBlocks(List.of(new Section("A", 1, 10))));
        for (Section bad : List.of(new Section("A", 100, 120), new Section(" ", 100, 120),
                new Section("B", 101, 120), new Section("B", 99, 120), new Section("B", 100, 100),
                new Section("B", 100, 90), new Section("B", 100, Double.NaN),
                new Section("B", 100, Double.POSITIVE_INFINITY))) {
            assertThrows(IllegalArgumentException.class, () -> new ShadowBlocks(List.of(CORRIDOR.getFirst(), bad)));
        }
    }

    @Test
    void invalidTrainCannotGenerateAnEmptyReleaseOrAnAdvance() {
        for (double length : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> blocks.occupied(100, length));
            assertThrows(IllegalArgumentException.class, () -> blocks.authority(100, length, ALL));
        }
        assertThrows(IllegalArgumentException.class, () -> blocks.occupied(Double.NaN, 30));
        assertThrows(IllegalArgumentException.class, () -> blocks.authority(Double.NEGATIVE_INFINITY, 30, ALL));
    }

    @Test
    void compareAgainstClosedSpanScanAndEveryPermitSubset() {
        for (int front = -5; front <= 510; front++) {
            for (int length : new int[]{1, 40, 120, 160, 400}) {
                Set<String> actual = blocks.occupied(front, length);
                Set<String> reference = new HashSet<>();
                for (Section section : CORRIDOR) {
                    if (section.start() <= front && front - length <= section.end()) reference.add(section.id());
                }
                assertEquals(reference, actual);
                for (int mask = 0; mask < 16; mask++) {
                    Set<String> permits = new HashSet<>();
                    for (int i = 0; i < CORRIDOR.size(); i++) {
                        if ((mask & (1 << i)) != 0) permits.add(CORRIDOR.get(i).id());
                    }
                    double limit = front;
                    if (front >= 0 && front < 350 && permits.containsAll(reference)) {
                        limit = 350;
                        for (Section section : CORRIDOR) {
                            if (section.start() > front && !permits.contains(section.id())) {
                                limit = Math.max(front, section.start() - 2);
                                break;
                            }
                        }
                    }
                    assertEquals(limit, blocks.authority(front, length, permits));
                }
            }
        }
    }
}
