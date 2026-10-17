package com.shanhaii.omiyadashpanels.api;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

/**
 * A named, server-side value provider for an instrument installed on a panel.
 * Third-party mods can register providers through {@link InstrumentDataSources}.
 */
public interface InstrumentDataSource {
    ResourceLocation id();

    InstrumentReading read(Level level, InstrumentDataTarget target);

    /** Whether this provider may be selected by the continuous telemetry cable. */
    default boolean supportsTelemetryCable() {
        return true;
    }

    record InstrumentReading(double value, String unit, boolean available) {
        public static InstrumentReading unavailable(String unit) {
            return new InstrumentReading(0.0, unit, false);
        }

        public static InstrumentReading of(double value, String unit) {
            return new InstrumentReading(value, unit, Double.isFinite(value));
        }
    }

    record InstrumentDataTarget(@Nullable ResourceLocation sourceType, @Nullable BlockPos sourcePos) {
        public boolean isBound() {
            return sourceType != null && sourcePos != null;
        }
    }
}
