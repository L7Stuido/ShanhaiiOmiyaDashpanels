package com.shanhaii.omiyadashpanels.operations.shadow;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Detached corridor replay. This state has no reference to a real level, vehicle or interlocking. */
public final class ShadowRun {
    public enum Phase { READY, MOVING, WAITING, DWELL, RESTORING, COMPLETE, HOLD }
    public enum Series {
        BP101(100, 1200 / 315.48), JNR151(163, 1040 / 252.0);

        final double maximumKmh;
        final double wattsPerKg;

        Series(double maximumKmh, double wattsPerKg) {
            this.maximumKmh = maximumKmh;
            this.wattsPerKg = wattsPerKg;
        }
    }

    public record Identity(UUID train, UUID service, long consistVersion, long handoffSeq) {
        public Identity {
            Objects.requireNonNull(train);
            Objects.requireNonNull(service);
            if (consistVersion < 1 || handoffSeq < 1) throw new IllegalArgumentException("Invalid consist or handoff version");
        }
    }

    public record Car(ShadowBrakes brakes, boolean reversed, int capacity, int onboard) {
        public Car {
            Objects.requireNonNull(brakes);
            if (capacity < 0 || onboard < 0 || onboard > capacity) throw new IllegalArgumentException("Invalid passenger ledger");
        }
    }

    public record Stop(double metres, int dwellTicks, int boarding, int alighting) {
        public Stop {
            if (!Double.isFinite(metres) || dwellTicks < 0 || boarding < 0 || alighting < 0)
                throw new IllegalArgumentException("Invalid stop");
        }
    }

    public record Plan(Identity identity, Series series, boolean closed, boolean automatic, boolean unattended,
                       boolean secured, double length, double grade, double limitKmh, double acceleration,
                       double braking, List<Car> cars, List<ShadowBlocks.Section> sections, List<Stop> stops) {
        public Plan {
            Objects.requireNonNull(identity);
            Objects.requireNonNull(series);
            if (!closed || !automatic || !unattended || !secured)
                throw new IllegalArgumentException("Requires a secured, unattended automatic consist on a closed line");
            cars = List.copyOf(cars);
            sections = List.copyOf(sections);
            stops = List.copyOf(stops);
            if (cars.isEmpty() || !ShadowBrakes.ready(pressures(cars)))
                throw new IllegalArgumentException("Invalid brake pipe or parking pressure");
            if (!Double.isFinite(length + grade + limitKmh + acceleration + braking)
                    || length <= 0 || Math.abs(grade) > .01 || limitKmh <= 0 || acceleration <= 0 || braking <= 0
                    || limitKmh > series.maximumKmh || acceleration <= grade * 9.81 || braking <= -grade * 9.81)
                throw new IllegalArgumentException("Invalid corridor performance");
            if (sections.isEmpty() || stops.isEmpty()) throw new IllegalArgumentException("Missing route");
            double previous = length;
            for (Stop stop : stops) {
                if (stop.metres <= previous || stop.metres > sections.getLast().end())
                    throw new IllegalArgumentException("Stop outside forward itinerary");
                previous = stop.metres;
            }
        }
    }

    public record Checkpoint(Plan plan, Phase phase, ShadowMotion.State motion, int nextStop, int dwell,
                             long elapsedTicks, int permits, List<Car> cars) {
        public Checkpoint {
            Objects.requireNonNull(phase);
            cars = List.copyOf(cars);
            if (nextStop < 0 || nextStop > plan.stops.size() || dwell < 0 || elapsedTicks < 0
                    || permits < 0 || permits > plan.sections.size() || cars.size() != plan.cars.size())
                throw new IllegalArgumentException("Invalid checkpoint");
            for (int i = 0; i < cars.size(); i++) {
                Car old = plan.cars.get(i);
                Car current = cars.get(i);
                if (!old.brakes.equals(current.brakes) || old.capacity != current.capacity || old.reversed != current.reversed)
                    throw new IllegalArgumentException("Checkpoint car mismatch");
            }
            double floor = nextStop == 0 ? plan.length : plan.stops.get(nextStop - 1).metres;
            double ceiling = nextStop == plan.stops.size() ? floor : plan.stops.get(nextStop).metres;
            boolean parked = phase != Phase.MOVING && phase != Phase.HOLD;
            if (motion.position() < floor || motion.position() > ceiling
                    || parked && (motion.speed() != 0 || phase != Phase.WAITING && motion.position() != floor)
                    || phase == Phase.READY && nextStop != 0
                    || phase == Phase.DWELL && (nextStop == 0 || dwell == 0)
                    || phase != Phase.DWELL && dwell != 0
                    || (phase == Phase.COMPLETE || phase == Phase.RESTORING) && nextStop != plan.stops.size()
                    || (phase == Phase.WAITING || phase == Phase.MOVING) && nextStop == plan.stops.size())
                throw new IllegalArgumentException("Position does not match transfer phase");
        }
    }

    private final Plan plan;
    private final ShadowBlocks blocks;
    private Phase phase;
    private ShadowMotion.State motion;
    private int nextStop;
    private int dwell;
    private long elapsedTicks;
    private Set<String> permitted;
    private List<Car> cars;

    public ShadowRun(Plan plan) {
        this(new Checkpoint(plan, Phase.READY, new ShadowMotion.State(plan.length, 0), 0, 0, 0, 0, plan.cars));
    }

    public ShadowRun(Checkpoint checkpoint) {
        plan = checkpoint.plan;
        blocks = new ShadowBlocks(plan.sections);
        motion = checkpoint.motion;
        cars = checkpoint.cars;
        phase = checkpoint.phase;
        nextStop = checkpoint.nextStop;
        dwell = checkpoint.dwell;
        elapsedTicks = checkpoint.elapsedTicks;
        permit(checkpoint.permits);
    }

    public Checkpoint checkpoint() {
        return new Checkpoint(plan, phase, motion, nextStop, dwell, elapsedTicks, permitted.size(), cars);
    }

    public Set<String> occupied() {
        return blocks.occupied(motion.position(), plan.length);
    }

    /** Test authority is an explicitly granted prefix of the registered corridor. */
    public void permit(int count) {
        if (count < 0 || count > plan.sections.size()) throw new IllegalArgumentException("Invalid authority");
        permitted = plan.sections.stream().limit(count).map(ShadowBlocks.Section::id).collect(Collectors.toUnmodifiableSet());
    }

    public boolean active() {
        return phase == Phase.READY || phase == Phase.MOVING || phase == Phase.WAITING || phase == Phase.DWELL;
    }

    public void tick() {
        if (!active()) return;
        elapsedTicks++;
        if (phase == Phase.DWELL) {
            if (--dwell == 0) finishDwell();
            return;
        }
        double front = motion.position();
        double limit = blocks.authority(front, plan.length, permitted);
        if (limit <= front && motion.speed() == 0) {
            phase = Phase.WAITING;
            return;
        }
        phase = Phase.MOVING;
        Stop target = plan.stops.get(nextStop);
        double available = motion.speed() == 0 ? plan.acceleration
                : Math.min(plan.acceleration, plan.series.wattsPerKg / motion.speed());
        try {
            motion = ShadowMotion.advance(motion, Math.min(limit, target.metres), plan.limitKmh / 3.6,
                    available, plan.braking, plan.grade, 1);
        } catch (IllegalStateException infeasible) {
            // Freeze the entire last confirmed span until this isolated run is inspected.
            phase = Phase.HOLD;
            return;
        }
        if (motion.position() == target.metres && motion.speed() == 0) {
            if (target.dwellTicks > 0) settle(target);
            nextStop++;
            dwell = target.dwellTicks;
            phase = Phase.DWELL;
            if (dwell == 0) finishDwell();
        }
    }

    private void finishDwell() {
        phase = nextStop == plan.stops.size() ? Phase.RESTORING : Phase.MOVING;
    }

    // Inputs are the granted counts for this stop. Commit at the stop cursor, once per visit.
    private void settle(Stop stop) {
        int leaving = stop.alighting;
        int waiting = stop.boarding;
        List<Car> result = new ArrayList<>(cars.size());
        for (Car car : cars) {
            int off = Math.min(leaving, car.onboard);
            int on = Math.min(waiting, car.capacity - car.onboard + off);
            leaving -= off;
            waiting -= on;
            result.add(new Car(car.brakes, car.reversed, car.capacity, car.onboard - off + on));
        }
        cars = List.copyOf(result);
    }

    private static List<ShadowBrakes> pressures(List<Car> consist) {
        return consist.stream().map(Car::brakes).toList();
    }

    public boolean confirm(Identity identity, List<Car> restored) {
        if (phase != Phase.RESTORING || restored == null || !plan.identity.equals(identity)
                || !ShadowBrakes.restored(pressures(cars), pressures(restored))) return false;
        for (int i = 0; i < cars.size(); i++) {
            Car saved = cars.get(i);
            Car actual = restored.get(i);
            if (saved.reversed != actual.reversed || saved.capacity != actual.capacity || saved.onboard != actual.onboard)
                return false;
        }
        phase = Phase.COMPLETE;
        return true;
    }
}
