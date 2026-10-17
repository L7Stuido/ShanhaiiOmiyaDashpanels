package com.shanhaii.omiyadashpanels.telemetry.api;

import java.util.function.BiConsumer;

public interface IMultiFloatInput {
    void getFloatValues(BiConsumer<String, FloatResult> consumer);
    interface FloatResult { double getAnalogFloat(); }
}
