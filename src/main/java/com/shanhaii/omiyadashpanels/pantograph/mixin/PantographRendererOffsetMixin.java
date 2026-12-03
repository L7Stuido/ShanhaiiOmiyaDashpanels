package com.shanhaii.omiyadashpanels.pantograph.mixin;

import com.george_vi.electroenergetics.content.railway_electrification.pantograph.PantographBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.shanhaii.omiyadashpanels.pantograph.client.PantographPositionScreen;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets="com.george_vi.electroenergetics.content.railway_electrification.pantograph.PantographRenderer",remap=false)
public abstract class PantographRendererOffsetMixin {
    @Inject(method="renderSafe(Lcom/george_vi/electroenergetics/content/railway_electrification/pantograph/PantographBlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",at=@At("HEAD"))
    private void sorr$push(PantographBlockEntity be,float partial,PoseStack pose,MultiBufferSource buffer,int light,int overlay,CallbackInfo ci){
        var offset=PantographPositionScreen.preview(be);pose.pushPose();pose.translate(offset.x,offset.y,offset.z);
        com.shanhaii.omiyadashpanels.pantograph.client.PantographBaseRenderer.render(be.getBlockState(),pose,buffer,light,overlay,be.getModelData());
    }
    @Inject(method="renderSafe(Lcom/george_vi/electroenergetics/content/railway_electrification/pantograph/PantographBlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",at=@At("RETURN"))
    private void sorr$pop(PantographBlockEntity be,float partial,PoseStack pose,MultiBufferSource buffer,int light,int overlay,CallbackInfo ci){pose.popPose();}
}
