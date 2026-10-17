package com.shanhaii.omiyadashpanels.telemetry.drive;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Optional RailBrakes contracts; no hard references to brake, CEE or Simulated classes. */
public final class FloatSources {
    public record Sample(double value, String unit, double maximum) {
        public boolean valid() {
            return Double.isFinite(value) && Double.isFinite(maximum) && maximum > 0
                    && unit != null && unit.length() <= 64;
        }
    }

    private static final Class<?> NATIVE = optionalClass("cn.wanggong.railbrakes.api.RailDataSource");
    private static final Class<?> EXTERNAL = optionalClass("cn.wanggong.railbrakes.compat.ExternalRailDataSources");
    private static final String PRESSURE_OUTPUT = "cn.wanggong.railbrakes.blockentity.PressureOutputBlockEntity";

    private FloatSources() {}

    public static boolean isLoaded(Level level, BlockPos pos) {
        if (level == null || pos == null) return false;
        try {
            if (!level.isClientSide()
                    && SableCompanion.INSTANCE.getContaining(level, pos) instanceof ServerSubLevel body) {
                var plot = body.getPlot();
                return plot != null && plot.getChunk(plot.toLocal(new ChunkPos(pos))) != null;
            }
            return level.hasChunkAt(pos);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    public static BlockEntity blockEntity(Level level, BlockPos pos) {
        if (!isLoaded(level, pos)) return null;
        BlockEntity entity = SableDashpanelsAccess.findBlockEntity(level, pos);
        return entity == null || entity.isRemoved() ? null : entity;
    }

    public static boolean hasNativeContract(BlockEntity entity) {
        return entity != null && NATIVE != null && NATIVE.isInstance(entity);
    }

    public static List<String> channels(Level level, BlockPos pos) {
        BlockEntity entity = blockEntity(level, pos);
        if (entity == null) return List.of();
        try {
            if (hasNativeContract(entity)) {
                return stringList(NATIVE.getMethod("railData$sourceChannels", Level.class, BlockPos.class)
                        .invoke(entity, level, pos));
            }
            if (entity.getClass().getName().equals(PRESSURE_OUTPUT)) {
                return List.of((String) entity.getClass().getMethod("getChannelName").invoke(entity));
            }
            if (EXTERNAL != null) {
                return stringList(EXTERNAL.getMethod("channels", Level.class, BlockPos.class)
                        .invoke(null, context(level, entity), pos));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Missing optional adapters are not fatal on either side.
        }
        return List.of();
    }

    /** Reads native RailDataSource first; adapter fallback is only for non-native blocks. */
    public static Sample read(Level level, BlockPos pos, String channel) {
        if (level == null || level.isClientSide() || channel == null) return null;
        BlockEntity entity = blockEntity(level, pos);
        if (entity == null || !channels(level, pos).contains(channel)) return null;
        try {
            Sample sample;
            if (hasNativeContract(entity)) {
                sample = new Sample(nativeNumber(entity, "railData$getValue", level, pos, channel),
                        (String) nativeMethod("railData$getUnit").invoke(entity, level, pos, channel),
                        nativeNumber(entity, "railData$getMaximum", level, pos, channel));
            } else if (entity.getClass().getName().equals(PRESSURE_OUTPUT)) {
                double maximum = switch (channel) {
                    case "MR" -> 900;
                    case "BP", "AUX" -> 500;
                    case "BC", "IBC" -> 400;
                    default -> Double.NaN;
                };
                sample = new Sample(((Number) entity.getClass().getMethod("getPressure").invoke(entity)).doubleValue(),
                        "kPa", maximum);
            } else if (EXTERNAL != null) {
                Object result = EXTERNAL.getMethod("read", Level.class, BlockPos.class, String.class)
                        .invoke(null, context(level, entity), pos, channel);
                if (!(result instanceof Optional<?> optional) || optional.isEmpty()) return null;
                Object reading = optional.get();
                sample = new Sample(number(reading, "value"),
                        (String) reading.getClass().getMethod("unit").invoke(reading), number(reading, "maximum"));
            } else return null;
            return sample.valid() ? sample : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    private static Method nativeMethod(String name) throws NoSuchMethodException {
        return NATIVE.getMethod(name, Level.class, BlockPos.class, String.class);
    }

    private static double nativeNumber(Object instance, String name, Level level, BlockPos pos, String channel)
            throws ReflectiveOperationException {
        return ((Number) nativeMethod(name).invoke(instance, level, pos, channel)).doubleValue();
    }

    private static double number(Object instance, String name) throws ReflectiveOperationException {
        return ((Number) instance.getClass().getMethod(name).invoke(instance)).doubleValue();
    }

    private static Level context(Level fallback, BlockEntity entity) {
        return entity.getLevel() == null ? fallback : entity.getLevel();
    }

    private static List<String> stringList(Object value) {
        if (!(value instanceof List<?> raw)) return List.of();
        List<String> result = new ArrayList<>();
        for (Object item : raw) {
            if (item instanceof String channel && !channel.isBlank() && channel.length() <= 256) result.add(channel);
        }
        return List.copyOf(result);
    }

    private static Class<?> optionalClass(String name) {
        try {
            return Class.forName(name, false, FloatSources.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError absent) {
            return null;
        }
    }
}
