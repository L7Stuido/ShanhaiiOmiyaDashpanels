package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.omiyadashpanels.telemetry.drive.FloatSources;
import edn.lakeopossmc.drivebysable.cable.MultiChannelCableSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

import java.util.List;

/** Optional CEE source adapter; reflection in FloatSources keeps CEE optional. */
@Pseudo
@Mixin(targets = "com.george_vi.electroenergetics.content.gauge.ElectricGaugeBlock")
public abstract class MixinFloatElectricGaugeSource implements MultiChannelCableSource {
    @Override public List<String> cable$getChannels(Level level, BlockPos pos) { return FloatSources.channels(level, pos); }
    @Override public String cable$nextChannel(Level level, BlockPos pos, String current, boolean forward) {
        List<String> values = cable$getChannels(level, pos);
        if (values.isEmpty()) return null;
        int index = values.indexOf(current);
        return values.get(Math.floorMod(index < 0 ? 0 : index + (forward ? 1 : -1), values.size()));
    }
}
