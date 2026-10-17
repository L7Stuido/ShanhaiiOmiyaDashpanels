package com.shanhaii.omiyadashpanels.api;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Uses reflection so ShanhaiiOmiyaDashpanels remains loadable without Simulated/Aeronautics.
 * The public block entity methods are the stable integration point for the current 1.3 line.
 */
final class SimulatedInstrumentDataSource implements InstrumentDataSource {
    static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("shanhaii_omiya_dashpanels", "simulated");
    private static final String VELOCITY_SENSOR = "dev.simulated_team.simulated.content.blocks.velocity_sensor.VelocitySensorBlockEntity";
    private static final String ALTITUDE_SENSOR = "dev.simulated_team.simulated.content.blocks.altitude_sensor.AltitudeSensorBlockEntity";

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public InstrumentReading read(Level level, InstrumentDataTarget target) {
        BlockPos pos = target.sourcePos();
        if (pos == null) {
            return InstrumentReading.unavailable("");
        }

        BlockEntity blockEntity = SableDashpanelsAccess.findBlockEntity(level, pos);
        if (blockEntity == null) {
            return InstrumentReading.unavailable("");
        }

        try {
            String className = blockEntity.getClass().getName();
            if (VELOCITY_SENSOR.equals(className)) {
                double metersPerSecond = ((Number) blockEntity.getClass().getMethod("getAdjustedVelocity").invoke(blockEntity)).doubleValue();
                return InstrumentReading.of(Math.abs(metersPerSecond) * 3.6, "km/h");
            }
            if (ALTITUDE_SENSOR.equals(className)) {
                double pressure = ((Number) blockEntity.getClass().getMethod("getAirPressure").invoke(blockEntity)).doubleValue();
                return InstrumentReading.of(pressure * 100.0, "%");
            }
        } catch (ReflectiveOperationException ignored) {
            return InstrumentReading.unavailable("");
        }

        return InstrumentReading.unavailable("");
    }
}
