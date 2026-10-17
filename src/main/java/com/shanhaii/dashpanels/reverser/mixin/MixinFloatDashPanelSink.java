package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.omiyadashpanels.telemetry.drive.FloatCableNetwork;
import edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keeps Drive's integer redstone path from overwriting a live float mapping. */
@Pseudo
@Mixin(DashPanelCableBridge.class)
public abstract class MixinFloatDashPanelSink {
    @Inject(method = "applySinkSignal", at = @At("HEAD"), cancellable = true)
    private static void shanhaii$skipIntegerWhenFloat(Level level, BlockPos pos, String channel, int signal,
                                                       CallbackInfoReturnable<Boolean> cir) {
        if (FloatCableNetwork.controlsSink(level, pos, channel)) cir.setReturnValue(true);
    }
}
