package cn.wanggong.railbrakes.mixin.compat.drivebysable;

import cn.wanggong.railbrakes.data.DataSources;
import edn.lakeopossmc.drivebysable.cable.MultiChannelCableSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

import java.util.List;

/** Exposes the unquantized pressure reader value as a Drive-By-Sable source. */
@Pseudo
@Mixin(targets = "cn.wanggong.railbrakes.block.PressureOutputBlock")
public abstract class MixinPressureOutputBlock implements MultiChannelCableSource {
    @Override
    public List<String> cable$getChannels(final Level level, final BlockPos pos) {
        return DataSources.channels(level, pos);
    }

    @Override
    public String cable$nextChannel(final Level level, final BlockPos pos,
                                    final String current, final boolean forward) {
        final List<String> channels = DataSources.channels(level, pos);
        if (channels.isEmpty()) return null;
        return channels.getFirst();
    }
}
