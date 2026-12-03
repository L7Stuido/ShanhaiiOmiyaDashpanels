package com.shanhaii.omiyadashpanels.pantograph.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;

public final class PantographBaseRenderer {
    private PantographBaseRenderer(){}
    public static void render(BlockState state,PoseStack pose,MultiBufferSource buffers,int light,int overlay,ModelData data){
        var renderer=Minecraft.getInstance().getBlockRenderer();var model=renderer.getBlockModel(state);
        for(var layer:model.getRenderTypes(state,net.minecraft.util.RandomSource.create(42),data))
            renderer.getModelRenderer().renderModel(pose.last(),buffers.getBuffer(layer),state,model,1,1,1,light,overlay,data,layer);
    }
}
