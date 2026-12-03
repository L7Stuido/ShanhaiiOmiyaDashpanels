package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.content.LampColorValue;
import moth.boxxed.panels.api.module.config.ModuleConfig;
import moth.boxxed.panels.content.modules.IndicatorBulbModule;
import net.minecraft.world.item.DyeColor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = IndicatorBulbModule.class, remap = false)
public abstract class MixinIndicatorBulbColor {
    @Inject(method = "createConfig", at = @At("HEAD"))
    private void sorr$addLampColor(ModuleConfig.Builder builder, CallbackInfo ci) {
        builder.add(new LampColorValue(DyeColor.WHITE, (IndicatorBulbModule)(Object)this));
    }
}
