package com.shanhaii.omiyadashpanels.instrument;

import moth.boxxed.panels.api.module.Module;

/** A single signed detent. Negative is braking, zero is coast, positive is traction. */
public final class CombinedHandle {
    public int[] power = {3, 6, 9, 12, 15};
    public int[] brake = {2, 4, 6, 8, 10, 12, 14, 15};
    public boolean pullPower = true;

    public static boolean matches(Module module) {
        return module instanceof Instruments.Control control && control.combined() != null;
    }

    public void validate() {
        validateSignals(power);
        validateSignals(brake);
        if (brake[0] < 2 || brake[0] == 15)
            throw new IllegalArgumentException("制动侧至少需要一挡常用制动，信号从 2 起");
    }

    private static void validateSignals(int[] signals) {
        if (signals == null || signals.length == 0)
            throw new IllegalArgumentException("动力与制动均需配置挡位");
        int previous = 0;
        for (int signal : signals) {
            if (signal <= previous || signal > 15)
                throw new IllegalArgumentException("各侧信号必须从近到远递增，范围 1–15");
            previous = signal;
        }
    }

    public int clamp(int notch) {
        return Math.clamp(notch, -brake.length, power.length);
    }

    public int signal(int notch, int channel) {
        int n = clamp(notch);
        if (channel == 0 && n > 0) return power[n - 1];
        if (channel == 1 && n < 0) return brake[-n - 1];
        return 0;
    }

    public int serviceNotches() {
        return brake.length - (brake[brake.length - 1] == 15 ? 1 : 0);
    }

    public int brakeCommand(double demand, boolean emergency) {
        if (emergency) return -brake.length;
        return -(int) Math.ceil(Math.clamp(demand, 0, 1) * serviceNotches());
    }

    public String label(int notch) {
        if (notch > 0) return "P" + notch;
        if (notch == 0) return "N 惰行";
        return signal(notch, 1) == 15 ? "EB 非常" : "B" + -notch;
    }

    public int index(int notch) {
        return pullPower ? brake.length + notch : power.length - notch;
    }

    public int intervals() {
        return power.length + brake.length;
    }

    /** Both sides share the midpoint even if their detent counts differ. */
    public double travel(int notch) {
        double ratio = notch / (double) (notch < 0 ? brake.length : power.length);
        return .5 + (pullPower ? .5 : -.5) * ratio;
    }

    public int axis(float value) {
        float signed = Math.clamp(pullPower ? value : -value, -1f, 1f);
        return Math.round(signed * (signed < 0 ? brake.length : power.length));
    }
}
