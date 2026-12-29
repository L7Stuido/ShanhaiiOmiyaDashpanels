package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.content.client.HeadlampLight;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.level.lighting.BlockLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockLightEngine.class)
public abstract class MixinHeadlampBlockLight {
    @ModifyReturnValue(method="getEmission",at=@At("RETURN"))
    private int omiya$headlight(int original,long position) {
        return HeadlampLight.emission(this,position,original);
    }
}
