package com.shanhaii.omiyadashpanels.pantograph.mixin;

import com.shanhaii.omiyadashpanels.pantograph.client.PantographBaseRenderer;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.contraptions.render.ContraptionMatrices;
import com.simibubi.create.foundation.virtualWorld.VirtualRenderWorld;
import net.minecraft.client.renderer.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Preserve native assembled-Create rendering after moving the baked base into the BER. */
@Mixin(targets="com.george_vi.electroenergetics.content.railway_electrification.pantograph.PantographMovementBehaviour",remap=false)
public abstract class PantographContraptionBaseMixin {
    @Inject(method="renderInContraption",at=@At("HEAD"))
    private void sorr$base(MovementContext context,VirtualRenderWorld world,ContraptionMatrices matrices,MultiBufferSource buffers,CallbackInfo ci){
        var pose=matrices.getViewProjection();pose.pushPose();pose.mulPose(matrices.getModel().last().pose());
        PantographBaseRenderer.render(context.state,pose,buffers,LevelRenderer.getLightColor(world,context.localPos),net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,net.neoforged.neoforge.client.model.data.ModelData.EMPTY);
        pose.popPose();
    }
}
