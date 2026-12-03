package com.shanhaii.omiyadashpanels.telemetry.drive;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import cn.wanggong.railbrakes.api.RailDataSource;
import cn.wanggong.railbrakes.blockentity.PressureOutputBlockEntity;
import cn.wanggong.railbrakes.compat.ExternalRailDataSources;
import java.util.List;

/** Typed bundled RailBrakes contracts; CEE and Simulated remain optional adapters. */
public final class FloatSources {
    public record Sample(double value, String unit, double maximum) {
        public boolean valid() {
            return Double.isFinite(value) && Double.isFinite(maximum) && maximum > 0
                    && unit != null && unit.length() <= 64;
        }
    }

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
        return entity instanceof RailDataSource;
    }

    public static List<String> channels(Level level, BlockPos pos) {
        return channels(level, blockEntity(level, pos));
    }

    private static List<String> channels(Level level, BlockEntity entity) {
        if (entity == null) return List.of();
        try {
            if (entity instanceof RailDataSource source)
                return source.railData$sourceChannels(context(level, entity), entity.getBlockPos());
            if (entity instanceof PressureOutputBlockEntity output) return List.of(output.getChannelName());
            return ExternalRailDataSources.channels(entity);
        } catch (RuntimeException | LinkageError unavailable) {
            // Missing optional adapters are not fatal on either side.
        }
        return List.of();
    }

    /** Reads native RailDataSource first; adapter fallback is only for non-native blocks. */
    public static Sample read(Level level, BlockPos pos, String channel) {
        return read(level, blockEntity(level, pos), channel);
    }

    public static Sample read(Level level, BlockEntity entity, String channel) {
        if (level == null || level.isClientSide() || channel == null) return null;
        if (entity == null || entity.isRemoved() || !channels(level, entity).contains(channel)) return null;
        try {
            Sample sample;
            if (entity instanceof RailDataSource source) {
                var context = context(level, entity);var pos = entity.getBlockPos();
                sample = new Sample(source.railData$getValue(context, pos, channel),
                        source.railData$getUnit(context, pos, channel), source.railData$getMaximum(context, pos, channel));
            } else if (entity instanceof PressureOutputBlockEntity output) {
                double maximum = switch (channel) {
                    case "MR" -> 900;
                    case "BP", "AUX" -> 500;
                    case "BC", "IBC" -> 400;
                    default -> Double.NaN;
                };
                sample = new Sample(output.getPressure(), "kPa", maximum);
            } else {
                var reading = ExternalRailDataSources.read(entity, channel).orElse(null);
                if (reading == null) return null;
                sample = new Sample(reading.value(), reading.unit(), reading.maximum());
            }
            return sample.valid() ? sample : null;
        } catch (RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    private static Level context(Level fallback, BlockEntity entity) {
        return entity.getLevel() == null ? fallback : entity.getLevel();
    }

}
