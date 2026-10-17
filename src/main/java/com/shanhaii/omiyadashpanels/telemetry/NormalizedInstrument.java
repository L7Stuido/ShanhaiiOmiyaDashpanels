package com.shanhaii.omiyadashpanels.telemetry;

/** Accepts a full-precision display position after source-unit and range mapping. */
public interface NormalizedInstrument {
    /** Empty channel identifies a single input; multi-input names match DashPanels setValues. */
    void setNormalizedValue(String channel, double normalized);

    static double clamp(double value, double minimum, double maximum) {
        return Double.isFinite(value) ? Math.max(minimum, Math.min(maximum, value)) : minimum;
    }
}
