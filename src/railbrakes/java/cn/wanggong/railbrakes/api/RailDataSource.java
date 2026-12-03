package cn.wanggong.railbrakes.api;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Server-side continuous-value source for dashboard/cable integrations.
 * Values are deliberately doubles; redstone's 0..15 representation is only a
 * legacy output and is not part of this contract.
 */
public interface RailDataSource {
    List<String> railData$sourceChannels(Level level, BlockPos pos);

    double railData$getValue(Level level, BlockPos pos, String channel);

    default double railData$getMaximum(final Level level, final BlockPos pos, final String channel) {
        return 1.0;
    }

    default String railData$getUnit(final Level level, final BlockPos pos, final String channel) {
        return "";
    }

    default String railData$nextSourceChannel(final Level level, final BlockPos pos,
                                               final String current, final boolean forward) {
        final List<String> channels = railData$sourceChannels(level, pos);
        if (channels.isEmpty()) return null;
        final int index = channels.indexOf(current);
        if (index < 0) return channels.getFirst();
        return channels.get(Math.floorMod(index + (forward ? 1 : -1), channels.size()));
    }
}
