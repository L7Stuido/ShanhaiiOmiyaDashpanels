package com.shanhaii.dashpanels.reverser.content.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.shanhaii.dashpanels.reverser.content.IncandescentEnvelope;
import com.shanhaii.dashpanels.reverser.content.ModuleIdentity;
import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels.LampMaterial;
import moth.boxxed.panels.util.PreLoadedModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import java.util.*;

/** Heat survives panel packets, but copied module UUIDs at other locations never share an envelope. */
public final class IncandescentLamps {
    // Model-space separation, transformed with the lamp rather than biased toward
    // the camera. Keep the emissive surface in front of its opaque off-state lens.
    private static final float LENS_INSET=.00075f;
    private record Key(Object owner,int channel){}
    private static final class State {final IncandescentEnvelope envelope=new IncandescentEnvelope();double seen;}
    private static final Map<Key,State> STATES=new HashMap<>();
    private static Object world;
    private static double lastCleanup;
    private IncandescentLamps(){}
    public static float sample(Object owner,int channel,boolean powered){
        var current=Minecraft.getInstance().level;
        if(world!=current){clear();world=current;}
        double now=net.minecraft.Util.getNanos()/1e9;
        if(now-lastCleanup>10){STATES.values().removeIf(s->now-s.seen>30);lastCleanup=now;}
        Object id=owner instanceof moth.boxxed.panels.api.module.Module module
                ? com.shanhaii.dashpanels.reverser.content.ModuleInstanceKey.of(module):owner;
        var state=STATES.computeIfAbsent(new Key(id,channel),ignored->new State());state.seen=now;
        return state.envelope.sample(powered,now);
    }
    public static void clear(){STATES.clear();}
    public static void render(PreLoadedModel off,PreLoadedModel on,PoseStack pose,MultiBufferSource buffers,int light,float brightness){
        // Keep the unpowered lens stable. Only the emissive overlay loses opacity;
        // darkening its RGB first would fade to black and then jump to the off lens.
        draw(off,pose,buffers,light,1,.35f,false,-LENS_INSET,0xFFFFFF);
        if(brightness>.001f)draw(on,pose,buffers,LightTexture.FULL_BRIGHT,brightness,1,true);
    }
    public static void render(LampMaterial off, LampMaterial on, PoseStack pose, MultiBufferSource buffers, int light, float brightness) {
        draw(off.model(), pose, buffers, light, 1, .35f, false, -LENS_INSET, off.rgb());
        if (brightness > .001f) draw(on, pose, buffers, LightTexture.FULL_BRIGHT, brightness, 1, true);
    }
    public static void draw(LampMaterial material, PoseStack pose, MultiBufferSource buffers, int light, float alpha, float tint, boolean translucent) {
        draw(material.model(), pose, buffers, light, alpha, tint, translucent, 0, material.rgb());
    }
    public static void draw(PreLoadedModel model,PoseStack pose,MultiBufferSource buffers,int light,float alpha,float tint,boolean translucent){
        draw(model,pose,buffers,light,alpha,tint,translucent,0,0xFFFFFF);
    }
    private static void draw(PreLoadedModel model,PoseStack pose,MultiBufferSource buffers,int light,float alpha,float tint,boolean translucent,float surfaceOffset,int rgb){
        if(model==null||model.get()==null||alpha<=0)return;
        float red = ((rgb >> 16) & 255) * tint / 255f;
        float green = ((rgb >> 8) & 255) * tint / 255f;
        float blue = (rgb & 255) * tint / 255f;
        // Iris may discard alpha or encode emission separately from colour. Composite
        // the glow after its lighting pass; keep the stable unlit lens in the scene.
        if(translucent && LampOverlay.queue(model,pose,alpha,red,green,blue))return;
        if(translucent){
            if(alpha<.001f)return;
            // Texture alpha also works with packs which discard vertex alpha. Keep
            // the filament colour unchanged throughout warming and cooling.
            var frame = com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels.lampFrame(model,alpha);
            if (frame != model) { model = frame; alpha = 1; }
        }
        // Custom entity layers are not fixed buffers. Submit the lens/base first,
        // otherwise the deferred cutout batch overwrites the emissive overlay.
        if(translucent) {
            // PreLoadedModel.render uses Minecraft's global buffer even when the
            // caller supplies a different one (HUD and Sable render passes).
            var global=Minecraft.getInstance().renderBuffers().bufferSource();
            flushOpaque(global);
            if(buffers instanceof MultiBufferSource.BufferSource source && source!=global)flushOpaque(source);
        }
        // The eyes shader is unlit. EntityTranslucentEmissive still applies directional
        // diffuse lighting, which made a powered lamp dark when its panel turned away.
        var vertices=buffers.getBuffer(translucent?LampRenderTypes.BULB:Sheets.cutoutBlockSheet());
        var random=RandomSource.create(42);
        for(int i=0;i<7;i++){
            random.setSeed(42);
            for(var quad:model.get().getQuads(null,i==6?null:Direction.values()[i],random)){
                pose.pushPose();
                var normal=quad.getDirection();
                pose.translate(normal.getStepX()*surfaceOffset,normal.getStepY()*surfaceOffset,normal.getStepZ()*surfaceOffset);
                vertices.putBulkData(pose.last(),quad,red,green,blue,alpha,light,OverlayTexture.NO_OVERLAY);
                pose.popPose();
            }
        }
        if(translucent && buffers instanceof MultiBufferSource.BufferSource source)source.endBatch(LampRenderTypes.BULB);
    }
    private static void flushOpaque(MultiBufferSource.BufferSource source){
        source.endBatch(Sheets.solidBlockSheet());
        source.endBatch(Sheets.cutoutBlockSheet());
    }
}
