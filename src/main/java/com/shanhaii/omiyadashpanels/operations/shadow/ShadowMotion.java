package com.shanhaii.omiyadashpanels.operations.shadow;

/** Forward-only SI motion for an isolated corridor. One tick is 50 ms. */
public final class ShadowMotion {
    private static final double DT = 0.05;
    private static final double GRAVITY = 9.81;

    private ShadowMotion() {}

    public record State(double position, double speed) {
        public State {
            if (!Double.isFinite(position) || !Double.isFinite(speed) || speed < 0) {
                throw new IllegalArgumentException("Expected finite position and non-negative speed");
            }
        }
    }

    /**
     * Advance under constant authority, speed cap and grade (positive uphill).
     * Supply level-track net acceleration and positive service deceleration in m/s².
     * An infeasible stop throws before returning any new state to the caller.
     */
    public static State advance(State state, double stopAt, double speedLimit, double acceleration,
                                double braking, double grade, int ticks) {
        if (!Double.isFinite(stopAt) || !Double.isFinite(speedLimit) || speedLimit < 0
                || !Double.isFinite(acceleration) || acceleration < 0
                || !Double.isFinite(braking) || braking <= 0 || !Double.isFinite(grade) || ticks < 0) {
            throw new IllegalArgumentException("Invalid shadow motion parameters");
        }
        double gravity = GRAVITY * grade;
        double drive = acceleration - gravity;
        double brake = braking + gravity;
        if (brake <= 0 || !Double.isFinite(brake) || !Double.isFinite(drive)) {
            throw new IllegalStateException("Insufficient braking on this grade");
        }
        for (int tick = 0; tick < ticks; tick++) {
            state = step(state, stopAt, speedLimit, drive, brake);
            if (state.position == stopAt && state.speed == 0) break;
        }
        return state;
    }

    private static State step(State state, double stopAt, double limit, double drive, double brake) {
        double x = state.position;
        double v = state.speed;
        double remaining = stopAt - x;
        double margin = remaining - v * v / (2 * brake);
        // At the braking boundary, subtracting two large mileages can lose a few ulps.
        double tolerance = 8 * Math.ulp(Math.max(Math.abs(stopAt), Math.abs(x)));
        if (remaining < 0 || !Double.isFinite(margin) || margin < -tolerance || remaining == 0 && v > 0) {
            throw new IllegalStateException("Service braking cannot stop within authority");
        }
        if (margin <= 0) return brakingState(stopAt, v, brake, DT);

        double time = DT;
        // A lowered cap requires real braking. Full braking preserves the stopping margin.
        if (v > limit) {
            double duration = Math.min(time, (v - limit) / brake);
            double next = Math.max(limit, v - brake * duration);
            x += (v + next) * 0.5 * duration;
            time -= duration;
            v = next;
        }

        if (time > 0 && drive != 0 && (v < limit || drive < 0)) {
            double boundary = drive > 0 ? limit : 0;
            double duration = Math.min(time, (boundary - v) / drive);
            double next = Math.clamp(v + drive * duration, 0, limit);
            double distance = (v + next) * 0.5 * duration;
            // Each metre under power also increases stopping distance by drive / brake.
            double toSwitch = margin * brake / (brake + drive);
            if (distance >= toSwitch && distance > 0) {
                double peak = Math.sqrt(Math.max(0, v * v + 2 * drive * toSwitch));
                double poweredTime = 2 * toSwitch / (v + peak);
                return brakingState(stopAt, peak, brake, time - poweredTime);
            }
            margin -= distance * (brake + drive) / brake;
            x += distance;
            time -= duration;
            v = next;
        }

        // Cruise until the braking point, including a switch inside this tick.
        if (v > 0 && v * time >= margin) {
            return brakingState(stopAt, v, brake, time - margin / v);
        }
        return new State(x + v * time, v);
    }

    private static State brakingState(double stopAt, double speed, double brake, double time) {
        double next = Math.max(0, speed - brake * time);
        double position = stopAt - next * next / (2 * brake);
        return position == stopAt ? new State(stopAt, 0) : new State(position, next);
    }
}
