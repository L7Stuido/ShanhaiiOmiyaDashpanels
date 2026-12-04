package com.shanhaii.dashpanels.reverser.content.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import moth.boxxed.panels.util.PreLoadedModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import java.io.IOException;
import java.util.*;

/** Composite the unlit lens after Iris lighting, where alpha cannot turn the underlying
 * panel into an emissive material. Retain scene depth and never write lamp depth. */
@EventBusSubscriber(modid=ReverserAddon.MOD_ID,value=Dist.CLIENT)
public final class LampOverlay {
    private record Draw(MeshData mesh,Matrix4f view,Matrix4f projection,ShaderInstance sceneShader){}
    private static final Map<ShaderInstance,Integer> JITTER_LOCATIONS=new WeakHashMap<>();
    private static final List<Draw> DRAWS=new ArrayList<>();
    private static final ByteBufferBuilder MEMORY=new ByteBufferBuilder(4096);
    private static ShaderInstance shader;
    private record TextDraw(Matrix4f view, Matrix4f projection, Runnable draw) {}
    private static final List<TextDraw> TEXT = new ArrayList<>();
    public static boolean collectText() {
        return collecting && shader != null && LampShaders.irisShader() != null;
    }
    public static void queueText(Runnable draw) {
        TEXT.add(new TextDraw(new Matrix4f(RenderSystem.getModelViewMatrix()),new Matrix4f(RenderSystem.getProjectionMatrix()),draw));
    }
    private static boolean collecting;
    private LampOverlay(){}
    @SubscribeEvent public static void frame(RenderFrameEvent.Pre event){
        // Also discard a frame interrupted by world unload or resource reload.
        for(var draw:DRAWS)draw.mesh.close();
        DRAWS.clear();TEXT.clear();collecting=false;
    }
    static boolean queue(PreLoadedModel model,PoseStack pose,float alpha,float red,float green,float blue){
        if(!collecting||shader==null||LampShaders.irisShader()==null)return false;
        var builder=new BufferBuilder(MEMORY,VertexFormat.Mode.QUADS,DefaultVertexFormat.NEW_ENTITY);
        var random=RandomSource.create(42);
        for(int i=0;i<7;i++){
            random.setSeed(42);
            for(var quad:model.get().getQuads(null,i==6?null:Direction.values()[i],random))
                builder.putBulkData(pose.last(),quad,red,green,blue,alpha,LightTexture.FULL_BRIGHT,OverlayTexture.NO_OVERLAY);
        }
        var mesh=builder.build();
        if(mesh!=null)DRAWS.add(new Draw(mesh,new Matrix4f(RenderSystem.getModelViewMatrix()),new Matrix4f(RenderSystem.getProjectionMatrix()),GameRenderer.getRendertypeEntityCutoutShader()));
        return true;
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent event){
        if(event.getStage()==RenderLevelStageEvent.Stage.AFTER_SKY){
            collecting=true;
        }
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_LEVEL)return;
        collecting=false;
        if(DRAWS.isEmpty() && TEXT.isEmpty())return;
        var projection=new Matrix4f(RenderSystem.getProjectionMatrix());
        var sorting=RenderSystem.getVertexSorting();
        var previousShader=RenderSystem.getShader();
        int texture=RenderSystem.getShaderTexture(0);
        boolean depth=GL14.glIsEnabled(GL14.GL_DEPTH_TEST),cull=GL14.glIsEnabled(GL14.GL_CULL_FACE),blend=GL14.glIsEnabled(GL14.GL_BLEND);
        boolean depthWrite=GL14.glGetBoolean(GL14.GL_DEPTH_WRITEMASK);
        int src=GL14.glGetInteger(GL14.GL_BLEND_SRC_RGB),dst=GL14.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int srcAlpha=GL14.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),dstAlpha=GL14.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        var view=RenderSystem.getModelViewStack();view.pushMatrix();
        Minecraft.getInstance().getMainRenderTarget().bindWrite(false);
        RenderSystem.enableDepthTest();RenderSystem.depthMask(false);RenderSystem.disableCull();
        RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(()->shader);RenderSystem.setShaderTexture(0,InventoryMenu.BLOCK_ATLAS);
        try {
            var jitters=new IdentityHashMap<ShaderInstance,float[]>();
            for(var draw:DRAWS){
                // Read after the scene's batches have uploaded this frame's uniforms.
                // No taaJitter uniform (including TAA disabled) means no adjustment.
                float[] jitter=jitters.computeIfAbsent(draw.sceneShader,scene->{
                    float[] value=new float[2];
                    if(scene!=null){
                        int location=JITTER_LOCATIONS.computeIfAbsent(scene,s->GL20.glGetUniformLocation(s.getId(),"taaJitter"));
                        if(location>=0)GL20.glGetUniformfv(scene.getId(),location,value);
                    }
                    return value;
                });
                shader.safeGetUniform("SceneJitter").set(jitter[0],jitter[1]);
                view.set(draw.view);RenderSystem.applyModelViewMatrix();
                RenderSystem.setProjectionMatrix(draw.projection,sorting);
                BufferUploader.drawWithShader(draw.mesh);
            }
            for (var text : TEXT) {
                view.set(text.view); RenderSystem.applyModelViewMatrix();
                RenderSystem.setProjectionMatrix(text.projection,sorting);
                text.draw.run();
            }
        }finally{
            for(var draw:DRAWS)draw.mesh.close();
            DRAWS.clear();TEXT.clear();view.popMatrix();RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection,sorting);
            RenderSystem.setShader(()->previousShader);RenderSystem.setShaderTexture(0,texture);
            RenderSystem.depthMask(depthWrite);
            if(depth)RenderSystem.enableDepthTest();else RenderSystem.disableDepthTest();
            if(cull)RenderSystem.enableCull();else RenderSystem.disableCull();
            RenderSystem.blendFuncSeparate(src,dst,srcAlpha,dstAlpha);
            if(blend)RenderSystem.enableBlend();else RenderSystem.disableBlend();
        }
    }
    @EventBusSubscriber(modid=ReverserAddon.MOD_ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent public static void shaders(RegisterShadersEvent event)throws IOException{
            event.registerShader(new ShaderInstance(event.getResourceProvider(),ResourceLocation.fromNamespaceAndPath("reverser_addon","lamp_overlay"),DefaultVertexFormat.NEW_ENTITY),value->shader=value);
        }
    }
}
