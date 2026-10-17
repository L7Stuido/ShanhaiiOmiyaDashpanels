package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.omiyadashpanels.telemetry.drive.FloatCableNetwork;
import edn.lakeopossmc.drivebysable.cable.CableNetworkManager;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Ticks the float sidecar after Drive's graph rebuild hook, without owning its graph. */
@Pseudo
@Mixin(CableNetworkManager.class)
public abstract class MixinFloatCableNetworkManager {
    @Inject(method = "flushPendingGraphRebuild", at = @At("HEAD"))
    private void shanhaii$floatTick(Level level, CallbackInfo ci) {
        FloatCableNetwork.tick(level, (CableNetworkManager) (Object) this);
    }
}
