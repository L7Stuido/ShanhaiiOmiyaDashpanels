package cn.wanggong.railbrakes.api;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.List;

/** Optional target contract implemented by continuous-value instruments. */
public interface RailDataSink {
    List<String> railData$sinkChannels(Level level, BlockPos pos);

    boolean railData$applyValue(Level level, BlockPos pos, String channel, double value,
                                 String unit, double sourceMaximum);

    default String railData$nextSinkChannel(final Level level, final BlockPos pos,
                                             final String current, final boolean forward) {
        final List<String> channels = railData$sinkChannels(level, pos);
        if (channels.isEmpty()) return null;
        final int index = channels.indexOf(current);
        if (index < 0) return channels.getFirst();
        return channels.get(Math.floorMod(index + (forward ? 1 : -1), channels.size()));
    }
}
