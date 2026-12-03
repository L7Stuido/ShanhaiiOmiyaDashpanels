package cn.wanggong.railbrakes.compat;

import cn.wanggong.railbrakes.api.RailDataSample;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;

/**
 * Read-only adapters for the two external sensors requested by the dashboard
 * system. Reflection keeps CEE and Simulated optional and prevents either
 * missing mod from breaking a dedicated server.
 */
public final class ExternalRailDataSources {
    private static final String CEE_GAUGE = "com.george_vi.electroenergetics.content.gauge.ElectricGaugeBlockEntity";
    private static final String VELOCITY_SENSOR = "dev.simulated_team.simulated.content.blocks.velocity_sensor.VelocitySensorBlockEntity";

    private ExternalRailDataSources() { }

    public static List<String> channels(final Level level, final BlockPos pos) {
        return channels(blockEntity(level, pos));
    }

    public static List<String> channels(final BlockEntity be) {
        if (be == null) return List.of();
        try {
            if (is(be, CEE_GAUGE)) {
                return List.of(boolField(be, "voltmeter") ? "VOLTAGE" : "CURRENT");
            }
            if (is(be, VELOCITY_SENSOR)) return List.of("SPEED");
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Optional compatibility must fail closed.
        }
        return List.of();
    }

    public static Optional<RailDataSample> read(final Level level, final BlockPos pos, final String channel) {
        return read(blockEntity(level, pos), channel);
    }

    public static Optional<RailDataSample> read(final BlockEntity be, final String channel) {
        if (be == null || channel == null) return Optional.empty();
        try {
            if (is(be, CEE_GAUGE)) {
                final boolean voltmeter = boolField(be, "voltmeter");
                final String expected = voltmeter ? "VOLTAGE" : "CURRENT";
                if (!expected.equals(channel)) return Optional.empty();
                final double voltage = numberField(be, "voltage");
                final double scale = invokeScale(be);
                final double value = Math.abs(voltmeter ? voltage : voltage / 0.01) * scale;
                return finite(new RailDataSample(channel, value, voltmeter ? "V" : "A", voltmeter ? 1000.0 : 40.0));
            }
            if (is(be, VELOCITY_SENSOR) && "SPEED".equals(channel)) {
                final double value = Math.abs(numberMethod(be, "getAdjustedVelocity"));
                return finite(new RailDataSample(channel, value, "m/s", 50.0));
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Optional compatibility must fail closed.
        }
        return Optional.empty();
    }

    private static Optional<RailDataSample> finite(final RailDataSample sample) {
        return Double.isFinite(sample.value()) ? Optional.of(sample) : Optional.empty();
    }

    private static BlockEntity blockEntity(final Level level, final BlockPos pos) {
        return level == null || pos == null ? null : level.getBlockEntity(pos);
    }

    private static boolean is(final Object object, final String name) {
        return object.getClass().getName().equals(name);
    }

    private static boolean boolField(final Object object, final String name) throws ReflectiveOperationException {
        final Field field = object.getClass().getField(name);
        return field.getBoolean(object);
    }

    private static double numberField(final Object object, final String name) throws ReflectiveOperationException {
        final Field field = object.getClass().getField(name);
        return ((Number) field.get(object)).doubleValue();
    }

    private static double invokeScale(final Object object) throws ReflectiveOperationException {
        final Field scaling = object.getClass().getField("scaling");
        final Object behaviour = scaling.get(object);
        if (behaviour == null) return 1.0;
        try {
            return ((Number) behaviour.getClass().getMethod("getScale").invoke(behaviour)).doubleValue();
        } catch (NoSuchMethodException ignored) {
            return 1.0;
        }
    }

    private static double numberMethod(final Object object, final String name) throws ReflectiveOperationException {
        final Method method = object.getClass().getMethod(name);
        return ((Number) method.invoke(object)).doubleValue();
    }
}
