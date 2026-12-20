package com.shanhaii.omiyadashpanels.crew;

import net.minecraft.core.BlockPos;

import java.util.*;

import static com.shanhaii.omiyadashpanels.crew.CrowdPlan.*;

/** One observer in one level. Only successfully included rows become references. */
final class CrowdStream {
    static final int LAYOUT_BUDGET = 64 * 1024;
    static final int MAX_SINGLE_LAYOUT = 800 * 1024;
    static final int REFRESH = 200;
    private record Key(BlockPos anchor, UUID body) {
        static Key of(Row<?> row) {
            return new Key(row.anchor(),row instanceof Coach car ? car.body() : null);
        }
    }
    private record Sent(int index, Row<?> row, long refreshed) {}

    private Map<Key,Sent> previous = Map.of();
    private List<PlatformPhotography> targets = List.of();
    private long lastTick = -1;
    private long targetsSent = -1;
    private final int budget;
    private Map<Key,Long> waiting = Map.of();

    CrowdStream() {
        this(LAYOUT_BUDGET);
    }

    CrowdStream(int budget) {
        this.budget = budget;
    }

    boolean active() {
        return !previous.isEmpty();
    }

    private static final class Batch {
        final int[] refs;
        final Map<Object,Integer> shared = new HashMap<>();
        int size;

        Batch(int capacity) {
            refs = new int[capacity];
        }

        int[] references() {
            return size == refs.length ? refs : Arrays.copyOf(refs,size);
        }
    }

    private final class Frame {
        final long tick;
        final Map<Key,Sent> next = new HashMap<>();
        final Set<Object> reserved = new HashSet<>();
        final Map<Key,Long> deferred = new HashMap<>();
        int remaining = budget;

        Frame(CrowdPlan plan) {
            tick = plan.tick();
            // Let one visibly pending item (including a periodic refresh) age ahead
            // of fresh arrivals. Select its CURRENT row, never a stale door call.
            if (!waiting.isEmpty()) {
                Row<?> oldest = null;
                long since = Long.MAX_VALUE;
                for (var group : List.of(plan.stations(),plan.cars())) {
                    for (Row<?> row : group) {
                        Long queued = waiting.get(Key.of(row));
                        if (queued != null && queued < since) {
                            oldest = row;
                            since = queued;
                        }
                    }
                }
                if (oldest != null) reserve(oldest);
            }
            // Reserve cold layouts for active calls first, without reordering the simulation.
            var calling = new HashSet<UUID>();
            for (var car : plan.cars()) if (car.call() != null) calling.add(car.call().station());
            if (calling.isEmpty()) return;
            for (var station : plan.stations()) if (calling.contains(station.station())) reserve(station);
            for (var car : plan.cars()) if (car.call() != null) reserve(car);
        }

        private void reserve(Row<?> row) {
            Sent old = previous.get(Key.of(row));
            if (old != null && tick-old.refreshed < REFRESH && row.layout().equals(old.row.layout())) return;
            if (!reserved.contains(row.layout()) && spend(row.layoutBytes())) reserved.add(row.layout());
        }

        private boolean spend(int bytes) {
            // A single indivisible layout can borrow the old v3 allowance, once per frame.
            if (bytes > remaining && (remaining != budget || bytes > MAX_SINGLE_LAYOUT)) return false;
            remaining = Math.max(0, remaining - bytes);
            return true;
        }

        private boolean admit(Row<?> row) {
            if (!reserved.isEmpty() && reserved.remove(row.layout())) return true;
            return spend(row.layoutBytes());
        }

        <T extends Row<T>> int[] encode(List<T> rows, List<T> changes) {
            Batch batch = new Batch(rows.size());
            for (T row : rows) {
                Key key = Key.of(row);
                Sent old = previous.get(key);
                boolean known = old != null && Objects.equals(row.layout(),old.row.layout());
                boolean refresh = known && tick - old.refreshed >= REFRESH;
                if (!known || refresh) {
                    Integer source = batch.shared.get(row.layout());
                    if (source != null || admit(row)) {
                        if (source == null) {
                            batch.shared.put(row.layout(),batch.size);
                            batch.refs[batch.size] = CrowdDelta.INLINE;
                            changes.add(row);
                        } else {
                            batch.refs[batch.size] = source << 2 | CrowdDelta.SHARED_LAYOUT;
                            changes.add(row.withLayoutOf(null));
                        }
                        next.put(key,new Sent(batch.size++,row,tick));
                        continue;
                    }
                    deferred.put(key,waiting.getOrDefault(key,tick));
                    // A delayed refresh still carries live counts and calls. A new layout
                    // must be available before its row can be referenced by the observer.
                    if (!known) continue;
                }
                if (row.equals(old.row)) {
                    batch.refs[batch.size] = old.index << 2 | CrowdDelta.UNCHANGED;
                } else {
                    batch.refs[batch.size] = old.index << 2 | CrowdDelta.PREVIOUS_LAYOUT;
                    changes.add(row.withLayoutOf(null));
                }
                next.put(key,new Sent(batch.size++,row,old.refreshed));
            }
            return batch.references();
        }
    }

    CrowdDelta next(CrowdPlan plan) {
        long now = plan.tick();
        if (now <= lastTick) return null;
        if (plan.stations().isEmpty() && plan.cars().isEmpty() && previous.isEmpty()) return null;
        var frame = new Frame(plan);
        var stations = new ArrayList<Station>();
        var cars = new ArrayList<Coach>();
        int[] stationRefs = frame.encode(plan.stations(),stations);
        int[] carRefs = frame.encode(plan.cars(),cars);
        boolean keep = targetsSent >= 0 && now - targetsSent < REFRESH && targets.equals(plan.targets());
        var changes = new CrowdPlan(now,stations,cars,keep ? List.of() : plan.targets());
        var packet = new CrowdDelta(lastTick,stationRefs,carRefs,keep,changes);
        if (!keep) targetsSent = now;
        targets = plan.targets();
        lastTick = now;
        previous = frame.next;
        waiting = frame.deferred;
        return packet;
    }
}
