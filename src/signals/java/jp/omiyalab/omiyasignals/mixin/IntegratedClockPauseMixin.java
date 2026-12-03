package jp.omiyalab.omiyasignals.mixin;

import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(IntegratedServer.class)
abstract class IntegratedClockPauseMixin {
    @Inject(method = "tickPaused", at = @At("HEAD"))
    private void omiyasignals$pauseDayClock(CallbackInfo ci) {
        RailwayOperations.get((IntegratedServer)(Object)this).resetWallAnchor();
    }
}
