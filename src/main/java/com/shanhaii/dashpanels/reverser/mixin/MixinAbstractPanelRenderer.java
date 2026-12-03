package com.shanhaii.dashpanels.reverser.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.shanhaii.dashpanels.reverser.content.ElectronicDisplayModule;
import com.shanhaii.dashpanels.reverser.content.ModuleTransformAccess;
import com.shanhaii.dashpanels.reverser.content.ModuleTransformUtil;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.api.panel.AbstractPanelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Applies the shared visual transform after DashPanels positions each module. */
@Mixin(AbstractPanelRenderer.class)
public abstract class MixinAbstractPanelRenderer {
    @org.spongepowered.asm.mixin.injection.Inject(method="renderModules",at=@At("HEAD"))
    private void sorr$cables(AbstractPanelBlockEntity panel,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay,
                              org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci){
        com.shanhaii.dashpanels.reverser.content.client.CouplingCableRenderer.renderPanel(panel,partial,pose,buffers,light);
    }
    @Redirect(
            method = "renderModules",
            at = @At(value = "INVOKE", target = "Lmoth/boxxed/panels/api/module/Module;render(Lmoth/boxxed/panels/api/panel/AbstractPanelBlockEntity;Lcom/mojang/blaze3d/vertex/PoseStack;FLnet/minecraft/client/renderer/MultiBufferSource;II)V")
    )
    private void shanhaii$renderWithTransform(Module module, AbstractPanelBlockEntity panel, PoseStack poseStack,
                                               float partialTick, MultiBufferSource bufferSource,
                                               int packedLight, int packedOverlay) {
        if (module instanceof ModuleTransformAccess
                && !(module instanceof ElectronicDisplayModule)) {
            poseStack.pushPose();
            ModuleTransformUtil.apply(module, poseStack);
            module.render(panel, poseStack, partialTick, bufferSource, packedLight, packedOverlay);
            poseStack.popPose();
            return;
        }

        module.render(panel, poseStack, partialTick, bufferSource, packedLight, packedOverlay);
    }
}
