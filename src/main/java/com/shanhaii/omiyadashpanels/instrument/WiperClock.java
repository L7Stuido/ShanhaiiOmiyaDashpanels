package com.shanhaii.omiyadashpanels.instrument;

/** Render time follows the world's tick rate. Never replay a tick when a time packet corrects the clock. */
public final class WiperClock {
    private long previousNanos;
    private double time = Double.NaN;
    private boolean paused;

    public double advance(long tick, float partial, long nanos, float rate, boolean frozen) {
        double target = tick + (double)(Float.isFinite(partial) ? Math.clamp(partial, 0, 1) : 0);
        if (!Double.isFinite(time)) {
            time = target;
        } else if (!frozen && !paused) {
            double delta = Math.clamp((nanos - previousNanos) * 1e-9 * rate, 0, 2);
            double error = target - (time + delta);
            // A stable render cadence must not turn a one-tick correction into a visible jump.
            time += delta + Math.clamp(error * delta * .08, -.12 * delta, .12 * delta);
        }
        previousNanos = nanos;
        paused = frozen;
        return time;
    }
}
