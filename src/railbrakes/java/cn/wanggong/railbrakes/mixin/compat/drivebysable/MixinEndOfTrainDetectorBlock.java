package cn.wanggong.railbrakes.mixin.compat.drivebysable;

import cn.wanggong.railbrakes.blockentity.EndOfTrainDetectorBlockEntity;
import cn.wanggong.railbrakes.data.DataSources;
import edn.lakeopossmc.drivebysable.cable.ModuleSinkTarget;
import edn.lakeopossmc.drivebysable.cable.MultiChannelCableSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

import java.util.List;

/** Exposes EOT_BP/EOT_OK as sources and EOT_VENT as a named dump-valve sink. */
@Pseudo
@Mixin(targets = "cn.wanggong.railbrakes.block.EndOfTrainDetectorBlock")
public abstract class MixinEndOfTrainDetectorBlock implements MultiChannelCableSource, ModuleSinkTarget {
    @Override
    public List<String> cable$getChannels(final Level level, final BlockPos pos) {
        return DataSources.eotSourceChannels();
    }

    @Override
    public String cable$nextChannel(final Level level, final BlockPos pos,
                                    final String current, final boolean forward) {
        return DataSources.next(DataSources.eotSourceChannels(), current, forward);
    }

    @Override
    public List<String> cable$getSinkChannels(final Level level, final BlockPos pos) {
        return DataSources.eotSinkChannels();
    }

    @Override
    public boolean cable$applySinkSignal(final Level level, final BlockPos pos, final String channel, final int signal) {
        if (!DataSources.EOT_VENT.equals(channel)) return false;
        if (!(level.getBlockEntity(pos) instanceof EndOfTrainDetectorBlockEntity detector)) return false;
        return detector.applyVentSignal(signal);
    }
}
