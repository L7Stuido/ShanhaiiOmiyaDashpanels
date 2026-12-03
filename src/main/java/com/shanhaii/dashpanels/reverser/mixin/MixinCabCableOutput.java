package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.content.CabOutputAuthority;
import edn.lakeopossmc.drivebysable.cable.CableNetworkManager;
import edn.lakeopossmc.drivebysable.cable.graph.CableNetworkNode.CableNetworkSink;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(value = CableNetworkManager.class, remap = false)
public abstract class MixinCabCableOutput {
    @ModifyVariable(method = "applySignalToSink", at = @At("HEAD"), argsOnly = true, require = 1)
    private int sorr$cabOutput(int value, Level level, long source, String channel, CableNetworkSink sink, int signal) {
        return CabOutputAuthority.filter(level, source, channel, sink, value);
    }
}
