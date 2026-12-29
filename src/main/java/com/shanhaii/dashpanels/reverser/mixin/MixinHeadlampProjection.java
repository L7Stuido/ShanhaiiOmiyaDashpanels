package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.content.client.HeadlampProjection;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="jp.omiyalab.trainlighting.LocalLights",remap=false)
public abstract class MixinHeadlampProjection {
    // Both hooks run after PanelLights has evaluated the signal, fade, preview and lamp geometry.
    // A lamp already handled by the workshop's native projection never reaches either hook.
    @Inject(method="addRectLamp",at=@At("HEAD"),cancellable=true,require=0)
    private static void omiya$rectangle(Object key,@Coerce Object transform,Vec3 local,float partial,
            int rgb,float intensity,float radius,Vec3 normal,Vec3 tangent,float length,float width,
            float cone,float scale,boolean preview,boolean revelation,boolean external,CallbackInfo ci) {
        if (revelation && HeadlampProjection.project(transform,local,partial,rgb,intensity,radius,normal))
            ci.cancel();
    }

    @Inject(method="addRoundLamp",at=@At("HEAD"),cancellable=true,require=0)
    private static void omiya$round(Object key,@Coerce Object transform,Vec3 local,float partial,
            int rgb,float intensity,float radius,Vec3 normal,Vec3 tangent,float lensRadius,
            float cone,float scale,boolean preview,boolean revelation,boolean external,CallbackInfo ci) {
        if (revelation && HeadlampProjection.project(transform,local,partial,rgb,intensity,radius,normal))
            ci.cancel();
    }
}
