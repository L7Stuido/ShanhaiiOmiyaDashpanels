package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo;
import moth.boxxed.panels.content.modules.IndicatorBulbModule;
import net.minecraft.world.item.DyeColor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = IndicatorBulbModule.class, remap = false)
public abstract class MixinIndicatorBulbColorPreview {
    @Redirect(method = "render", at = @At(value = "FIELD",
            target = "Lmoth/boxxed/panels/content/modules/IndicatorBulbModule;color:Lnet/minecraft/world/item/DyeColor;"))
    private DyeColor sorr$previewColor(IndicatorBulbModule bulb) {
        return ((IndicatorBulbModule) ModuleTransformGizmo.previewTransform(bulb)).color;
    }
}
