package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.content.CouplingSocketModule;
import com.shanhaii.dashpanels.reverser.content.client.CouplingSocketHit;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import oshi.util.tuples.Pair;

@Mixin(Module.class)
public abstract class MixinCouplingSocketHit {
    @Inject(method = "clipModule", at = @At("HEAD"), cancellable = true)
    private static void coupling$clip(AbstractPanelBlockEntity panel, Module module, Vec3 location,
                                      Vec3 eye, Vec3 view, float partial,
                                      CallbackInfoReturnable<Pair<Double, Vec3>> cir) {
        cir.setReturnValue(com.shanhaii.dashpanels.reverser.content.client.PanelPicking.module(module, eye, view, partial));
    }
}
