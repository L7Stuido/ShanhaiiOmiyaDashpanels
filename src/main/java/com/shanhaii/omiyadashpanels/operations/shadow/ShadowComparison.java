package com.shanhaii.omiyadashpanels.operations.shadow;

import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Compare one second of motion against consecutive physical samples, never write train commands. */
public final class ShadowComparison {
    public static final boolean ENABLED = Boolean.getBoolean("omiya.local.shadow");
    private static final Map<RailwayOperations.Run, Prediction> pending = new WeakHashMap<>();
    private static long compared;
    private static long rejected;
    private static double metres;
    private static double speedError;

    private record Prediction(UUID body, int revision, int cycle, int step, long tick, ShadowMotion.State state) {}

    private ShadowComparison() {}

    public static void observe(RailwayOperations.Run run, long tick, double remaining, double speed,
                               double limit, double authority, double acceleration, double deceleration) {
        if (run.vehicle == null || run.route == null) return;
        Prediction last = pending.get(run);
        if (last != null && last.body.equals(run.vehicle) && last.revision == run.route.revision()
                && last.cycle == run.cycle && last.step == run.step && tick >= last.tick) {
            if (tick < last.tick + 20) return;
            if (tick == last.tick + 20 && Double.isFinite(remaining) && Double.isFinite(speed)) {
                compared++;
                metres += Math.abs(last.state.position() + remaining);
                speedError += Math.abs(last.state.speed() - speed);
            }
        }
        // The caller already supplies a slope-adjusted braking curve. Use the target stop as zero.
        try {
            var initial = new ShadowMotion.State(-remaining, speed);
            var predicted = ShadowMotion.advance(initial, Math.min(0, authority - remaining),
                    limit, acceleration, deceleration, 0, 20);
            pending.put(run, new Prediction(run.vehicle, run.route.revision(), run.cycle, run.step, tick, predicted));
        } catch (IllegalArgumentException | IllegalStateException unavailable) {
            pending.remove(run);
            rejected++;
        }
    }

    static String report() {
        return String.format(Locale.ROOT, "Shadow comparison n=%d rejected=%d meanAbsMetres=%.4f meanAbsSpeed=%.4f",
                compared, rejected, metres / Math.max(1, compared), speedError / Math.max(1, compared));
    }

    static void clear() {
        pending.clear();
        compared = rejected = 0;
        metres = speedError = 0;
    }
}
