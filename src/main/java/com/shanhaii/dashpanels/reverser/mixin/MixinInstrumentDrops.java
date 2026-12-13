package com.shanhaii.dashpanels.reverser.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.shanhaii.omiyadashpanels.instrument.Fitted;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractPanelBlockEntity.class)
public abstract class MixinInstrumentDrops {
    @ModifyExpressionValue(method = "reconstructItems", at = @At(value = "NEW", target = "net/minecraft/world/item/ItemStack"))
    private ItemStack workshop$reconstructItems(ItemStack original, @Local(ordinal = 0) Module module) {
        return module instanceof Fitted fitted && !fitted.instrument().hash.isEmpty()
                ? fitted.instrument().item() : original;
    }

    @ModifyExpressionValue(method = "removeSelectedModule", at = @At(value = "NEW", target = "net/minecraft/world/item/ItemStack"))
    private ItemStack workshop$removeSelectedModule(ItemStack original, @Local(ordinal = 1) Module module) {
        return module instanceof Fitted fitted && !fitted.instrument().hash.isEmpty()
                ? fitted.instrument().item() : original;
    }
}
