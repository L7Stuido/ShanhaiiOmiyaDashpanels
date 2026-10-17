package com.shanhaii.omiyadashpanels.telemetry.api;

import java.util.function.BiConsumer;

public interface IMultiFloatOutput {
    void setFloatValues(BiConsumer<String, FloatRunnable> consumer);
    interface FloatRunnable { void setAnalogFloat(double value, String unit, double sourceMaximum); }
}
