package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.content.PanelGeometry;
import com.shanhaii.dashpanels.reverser.content.client.ModuleTransformGizmo;
import com.shanhaii.dashpanels.reverser.content.client.PanelTransformScreen;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Client-only draft transform shared by model rendering, bounds and picking. */
@Mixin(value = PanelGeometry.class, remap = false)
public abstract class MixinPanelGeometryPreview {
    @Inject(method = "root", at = @At("HEAD"), cancellable = true)
    private static void sorr$useEditedPanelTransform(AbstractPanelBlockEntity panel, CallbackInfoReturnable<Matrix4f> ci) {
        var preview = PanelTransformScreen.preview(panel);
        if (preview != null) ci.setReturnValue(PanelGeometry.facing(panel).mul(preview.matrix()));
    }

    @ModifyVariable(method = "adjustment", at = @At("HEAD"), argsOnly = true)
    private static Module sorr$useEditedTransform(Module module) {
        return ModuleTransformGizmo.previewTransform(module);
    }
}
