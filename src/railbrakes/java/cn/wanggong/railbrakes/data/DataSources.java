package cn.wanggong.railbrakes.data;

import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import cn.wanggong.railbrakes.blockentity.EndOfTrainDetectorBlockEntity;
import cn.wanggong.railbrakes.blockentity.PressureOutputBlockEntity;
import cn.wanggong.railbrakes.compat.ExternalRailDataSources;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.List;

/**
 * Channel and value vocabulary exposed to optional Drive-By-Sable bridges.
 *
 * <p>The channel ids are deliberately stable, human-readable names.  A source
 * mixin only has to delegate its channel enumeration here; the eventual
 * floating-point publisher can use {@link #value(BlockEntity, String)} without
 * coupling Drive-By-Sable classes into the core brake simulation.</p>
 */
public final class DataSources {
    public static final String MR = "MR";
    public static final String BP = "BP";
    public static final String BC = "BC";
    public static final String AUX = "AUX";
    public static final String IBC = "IBC";
    public static final String PRESSURE = "pressure";
    public static final String EOT_BP = "EOT_BP";
    public static final String EOT_OK = "EOT_OK";
    public static final String EOT_VENT = "EOT_VENT";
    private static final List<String> EOT_SOURCES = List.of(EOT_BP, EOT_OK, EOT_VENT);
    private static final List<String> EOT_SINKS = List.of(EOT_VENT);

    private DataSources() {
    }

    /** Returns all named values available from a brake module. */
    public static List<String> channels(final Level level, final BlockPos pos) {
        if (level == null) {
            return List.of();
        }
        final BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof AirBrakeBlockEntity) {
            return ((AirBrakeBlockEntity) entity).railData$sourceChannels(level, pos);
        }
        if (entity instanceof PressureOutputBlockEntity) {
            return List.of(((PressureOutputBlockEntity) entity).getChannelName());
        }
        if (entity instanceof EndOfTrainDetectorBlockEntity) {
            return eotSourceChannels();
        }
        return ExternalRailDataSources.channels(level, pos);
    }

    public static List<String> eotSourceChannels() {
        return EOT_SOURCES;
    }

    public static List<String> eotSinkChannels() {
        return EOT_SINKS;
    }

    public static String next(final List<String> channels, final String current, final boolean forward) {
        if (channels.isEmpty()) return null;
        final int index = channels.indexOf(current);
        if (index < 0) return channels.getFirst();
        return channels.get(Math.floorMod(index + (forward ? 1 : -1), channels.size()));
    }

    /** Reads an unquantized value for a channel; unknown values return zero. */
    public static double value(final BlockEntity entity, final String channel) {
        if (entity instanceof AirBrakeBlockEntity air) {
            return switch (channel) {
                case MR -> air.getMrPressure();
                case BP -> air.getBpPressure();
                case BC -> air.getBcPressure();
                case AUX -> air.getAuxiliaryPressure();
                case IBC -> air.supportsIndependentPressureOutput() ? air.getIndependentPressure() : 0.0;
                default -> 0.0;
            };
        }
        if (entity instanceof PressureOutputBlockEntity output && PRESSURE.equals(channel)) {
            return output.getPressure();
        }
        if (entity instanceof PressureOutputBlockEntity output && output.getChannelName().equals(channel)) {
            return output.getPressure();
        }
        if (entity instanceof EndOfTrainDetectorBlockEntity eot) {
            return eot.railData$getValue(entity.getLevel(), entity.getBlockPos(), channel);
        }
        return ExternalRailDataSources.read(entity.getLevel(), entity.getBlockPos(), channel)
                .map(sample -> sample.value()).orElse(0.0);
    }
}
