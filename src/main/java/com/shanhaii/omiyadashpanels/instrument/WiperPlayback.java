package com.shanhaii.omiyadashpanels.instrument;

import static com.shanhaii.omiyadashpanels.instrument.WiperMotion.*;

/** One client-side motor per physical car end. Time is in ticks, independent of render passes. */
public final class WiperPlayback {
    private double last = Double.NaN;
    private double cycleTicks;
    private WiperMotion motor;

    public float[] sample(WiperMotion incoming, double now) {
        if (motor == null || now < last || now - last > INTERVAL_TICKS) {
            motor = incoming;
            cycleTicks = target(incoming, now);
        } else if (now > last) {
            double dt = now - last;
            if (!motor.equals(incoming)) {
                // A late packet may be several ticks into the new speed. Keep the current
                // stroke and its direction, then converge towards the new server phase.
                double phase = cycleTicks < motor.period() ? cycleTicks / motor.period() : 0;
                cycleTicks = phase * incoming.period();
                if (phase == 0 && incoming.mode() == OFF) cycleTicks = incoming.period();
                motor = incoming;
            }
            int period = motor.period();
            if (motor.mode() == OFF || motor.mode() == SINGLE) {
                cycleTicks = Math.min(period, cycleTicks + dt);
            } else {
                int length = motor.mode() == INTERMITTENT ? INTERVAL_TICKS : period;
                double predicted = cycleTicks + dt;
                double error = Math.IEEEremainder(target(motor, now) - predicted, length);
                double correction = Math.clamp(error * dt * .15, -.25 * dt, .25 * dt);
                cycleTicks = (predicted + correction) % length;
            }
        }
        last = now;
        double phase = cycleTicks < motor.period() ? cycleTicks / motor.period() : 0;
        int mode = motor.mode() == SINGLE && cycleTicks >= motor.period() ? OFF : motor.mode();
        return WiperMotion.frame(mode, phase);
    }

    private static double target(WiperMotion motor, double now) {
        if (motor.mode() == OFF && motor.phaseAtAnchor() == 0) return motor.period();
        double elapsed = motor.phaseAtAnchor() * motor.period() + Math.max(0, now - motor.anchor());
        return switch (motor.mode()) {
            case OFF, SINGLE -> Math.min(elapsed, motor.period());
            case INTERMITTENT -> elapsed % INTERVAL_TICKS;
            default -> elapsed % motor.period();
        };
    }
}
