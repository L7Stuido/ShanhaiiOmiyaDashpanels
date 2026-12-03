package com.shanhaii.dashpanels.reverser.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.shanhaii.dashpanels.reverser.content.client.InstrumentEditorMovement;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MouseHandler.class)
public abstract class MixinInstrumentEditorMouse {
    @ModifyExpressionValue(method = "handleAccumulatedMovement", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/MouseHandler;isMouseGrabbed()Z"))
    private boolean sorr$turnWhileObserving(boolean grabbed) {
        return grabbed || InstrumentEditorMovement.looking();
    }
}
