package cn.wanggong.railbrakes.mixin.compat.drivebysable;

import cn.wanggong.railbrakes.data.DataSources;
import edn.lakeopossmc.drivebysable.cable.MultiChannelCableSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

import java.util.List;

/** Exposes MR/BP/BC/AUX/IBC as named Drive-By-Sable source channels. */
@Pseudo
@Mixin(targets = "cn.wanggong.railbrakes.block.AirBrakeBlock")
public abstract class MixinAirBrakeBlock implements MultiChannelCableSource {
    @Override
    public List<String> cable$getChannels(final Level level, final BlockPos pos) {
        return DataSources.channels(level, pos);
    }

    @Override
    public String cable$nextChannel(final Level level, final BlockPos pos,
                                    final String current, final boolean forward) {
        return step(DataSources.channels(level, pos), current, forward);
    }

    private static String step(final List<String> channels, final String current, final boolean forward) {
        if (channels.isEmpty()) return null;
        final int index = channels.indexOf(current);
        if (index < 0) return channels.getFirst();
        return channels.get(Math.floorMod(index + (forward ? 1 : -1), channels.size()));
    }
}
