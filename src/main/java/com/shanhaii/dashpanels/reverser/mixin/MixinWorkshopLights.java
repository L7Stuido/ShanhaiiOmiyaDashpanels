package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.omiyadashpanels.instrument.client.WorkshopLights;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "jp.omiyalab.trainlighting.PanelLights", remap = false)
public abstract class MixinWorkshopLights {
    @Inject(method = "collect", at = @At("TAIL"), require = 0)
    private static void workshop$lights(BlockEntity panel, @Coerce Object transform, float partial, CallbackInfo ci) {
        WorkshopLights.collect(panel, transform, partial);
    }
}
