package com.shanhaii.dashpanels.reverser.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.shanhaii.dashpanels.reverser.content.PanelTransformAccess;
import moth.boxxed.panels.api.module.PlacementManager;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(PlacementManager.class)
public class MixinPanelPlacement {
    @Redirect(method={"render","renderMovingModule"},at=@At(value="INVOKE",target="Lmoth/boxxed/panels/api/panel/AbstractPanelBlockEntity;renderTransform(Lcom/mojang/blaze3d/vertex/PoseStack;)V"))
    private static void sorr$placementTransform(AbstractPanelBlockEntity panel,PoseStack stack) {
        stack.mulPose(((PanelTransformAccess)panel).panelTransform().matrix());panel.renderTransform(stack);
    }
}
