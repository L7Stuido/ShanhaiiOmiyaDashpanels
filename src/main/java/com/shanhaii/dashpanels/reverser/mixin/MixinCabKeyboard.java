package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.omiyadashpanels.controls.client.ControlClient;
import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = KeyboardHandler.class, priority = 1200)
abstract class MixinCabKeyboard {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void omiya$cabInput(long window, int key, int scanCode, int action, int modifiers, CallbackInfo ci) {
        if (ControlClient.handleCabKey(window, key, action)) ci.cancel();
    }
}
