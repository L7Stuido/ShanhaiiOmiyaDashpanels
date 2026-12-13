package com.shanhaii.dashpanels.reverser.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.shanhaii.omiyadashpanels.instrument.Fitted;
import com.shanhaii.omiyadashpanels.instrument.InstrumentState;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.PlacementManager;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PlacementManager.class)
public abstract class MixinInstrumentPlacement {
    @ModifyExpressionValue(method = {"render", "tryPlaceModule"}, at = @At(value = "INVOKE",
            target = "Lmoth/boxxed/panels/api/module/ModuleType;create(II)Lmoth/boxxed/panels/api/module/Module;"))
    private static Module workshop$preview(Module module, @Local(ordinal = 0) ItemStack stack) {
        if (module instanceof Fitted fitted) fitted.instrument().load(InstrumentState.data(stack));
        return module;
    }
}
