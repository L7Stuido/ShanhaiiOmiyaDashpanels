package com.shanhaii.omiyadashpanels.telemetry;

import java.util.Map;

/** Raw readings travel in the module's ordinary NBT update, encoded as doubles. */
public interface FloatReadingStore {
    Map<String, Reading> readings$values();
    record Reading(double value, String unit, double maximum, String sourceChannel) {
        public boolean valid() {
            return Double.isFinite(value) && Double.isFinite(maximum) && maximum > 0
                    && unit != null && unit.length() <= 32 && sourceChannel != null && sourceChannel.length() <= 128;
        }
    }
}
