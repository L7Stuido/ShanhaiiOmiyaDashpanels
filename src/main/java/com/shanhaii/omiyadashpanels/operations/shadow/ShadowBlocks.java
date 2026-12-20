package com.shanhaii.omiyadashpanels.operations.shadow;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Read-only projection of one forward corridor. All distances are metres from its entrance. */
public final class ShadowBlocks {
    public record Section(String id, double start, double end) {}

    // Same nose clearance as AutomaticDriving. The supplied front is already the nose.
    private static final double CLEARANCE_METRES = 2.0;
    private final List<Section> sections;

    public ShadowBlocks(List<Section> sections) {
        this.sections = List.copyOf(sections);
        if (this.sections.isEmpty()) throw new IllegalArgumentException("Empty corridor");
        Set<String> ids = new HashSet<>();
        double nextStart = 0;
        for (Section section : this.sections) {
            if (section.id() == null || section.id().isBlank() || !ids.add(section.id())) {
                throw new IllegalArgumentException("Missing or repeated section ID: " + section.id());
            }
            if (section.start() != nextStart || !Double.isFinite(section.end()) || section.end() <= nextStart) {
                throw new IllegalArgumentException("Invalid corridor at " + section.id() + ", expected start " + nextStart);
            }
            nextStart = section.end();
        }
    }

    public Set<String> occupied(double front, double length) {
        return occupied(front, length, Set.of());
    }

    /** During handover retain every physical contact, including those outside this corridor. */
    public Set<String> occupied(double front, double length, Set<String> physical) {
        int first = firstContact(front, length);
        Set<String> result = new LinkedHashSet<>();
        for (int i = first; i < sections.size(); i++) {
            Section section = sections.get(i);
            if (section.start() > front) break;
            result.add(section.id());
        }
        result.addAll(physical);
        return Collections.unmodifiableSet(result);
    }

    /** Limit from the interlocking's current permits. A missing body permit prevents any advance. */
    public double authority(double front, double length, Set<String> permitted) {
        int first = firstContact(front, length);
        double end = sections.getLast().end();
        if (front < 0 || front >= end || permitted == null) return front;
        for (int i = first; i < sections.size(); i++) {
            Section section = sections.get(i);
            if (!permitted.contains(section.id())) {
                double stop = Math.min(section.start() - CLEARANCE_METRES, Math.nextDown(section.start()));
                return Math.max(front, stop);
            }
        }
        return end;
    }

    // Closed spans match TrainOccupancy.Extent. Also compare in front coordinates so a
    // rounded subtraction such as 0.4 - 0.3 cannot release the 0.1 boundary early.
    private int firstContact(double front, double length) {
        if (!Double.isFinite(front) || !Double.isFinite(length) || length <= 0) {
            throw new IllegalArgumentException("Expected a finite front and positive finite length");
        }
        double tail = front - length;
        int low = 0;
        int high = sections.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            double end = sections.get(mid).end();
            if (end < tail && end + length < front) low = mid + 1;
            else high = mid;
        }
        return low;
    }
}
