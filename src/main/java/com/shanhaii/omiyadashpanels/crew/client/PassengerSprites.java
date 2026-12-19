package com.shanhaii.omiyadashpanels.crew.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

/** One 64x32 tile per skin with four views. The full pool fits a 2048x1024 atlas. */
final class PassengerSprites implements AutoCloseable {
    static final int GRID = 32;
    static final int MAX_SKINS = GRID*GRID;
    private static final float PIXEL = .9375f/16;
    private final NativeImage atlas = new NativeImage(64*GRID,32*GRID,true);
    private DynamicTexture dynamic;
    private int tileX;
    private final ByteBufferBuilder storage = new ByteBufferBuilder(65536);
    private final MultiBufferSource.BufferSource batch = MultiBufferSource.immediate(storage);
    private ResourceLocation texture;
    private RenderType layer;
    private VertexConsumer vertices;
    private int packedLight;

    void add(int row,NativeImage skin) {
        tileX = row%GRID*64;
        int y = row/GRID*32;
        // Composite the outer layer over the underlying skin once, at load time.
        copy(skin,8,8,40,8,4,y,8,8);
        copy(skin,20,20,20,36,4,y+8,8,12);
        copy(skin,44,20,44,36,0,y+8,4,12);
        copy(skin,36,52,52,52,12,y+8,4,12);
        copy(skin,4,20,4,36,4,y+20,4,12);
        copy(skin,20,52,4,52,8,y+20,4,12);

        copy(skin,24,8,56,8,20,y,8,8);
        copy(skin,32,20,32,36,20,y+8,8,12);
        copy(skin,44,52,60,52,16,y+8,4,12);
        copy(skin,52,20,52,36,28,y+8,4,12);
        copy(skin,28,52,12,52,20,y+20,4,12);
        copy(skin,12,20,12,36,24,y+20,4,12);

        copy(skin,0,8,32,8,36,y,8,8);
        copy(skin,40,20,40,36,38,y+8,4,12);
        copy(skin,0,20,0,36,38,y+20,4,12);
        copy(skin,16,8,48,8,52,y,8,8);
        copy(skin,40,52,56,52,54,y+8,4,12);
        copy(skin,24,52,8,52,54,y+20,4,12);
        if (dynamic!=null) {
            dynamic.bind();
            atlas.upload(0,tileX,y,tileX,y,64,32,false,false);
        }
    }

    private void copy(NativeImage skin,int u,int v,int hatU,int hatV,int x,int y,int width,int height) {
        for (int j=0;j<height;j++) {
            for (int i=0;i<width;i++) {
                int outer = skin.getPixelRGBA(hatU+i,hatV+j);
                int color = (outer>>>24)>=128 ? outer : skin.getPixelRGBA(u+i,v+j);
                atlas.setPixelRGBA(tileX+x+i,y+j,color);
            }
        }
    }

    void upload(boolean fallback) {
        if (fallback) {
            for (int x=0;x<64;x+=16) {
                atlas.fillRect(x+4,0,8,8,0xff89bbe7);
                atlas.fillRect(x+4,0,8,x==16 ? 8 : 2,0xff29313c);
                atlas.fillRect(x+1,8,14,12,0xff4881c7);
                atlas.fillRect(x+4,20,8,12,0xff473626);
            }
        }
        dynamic = new DynamicTexture(atlas);
        texture = Minecraft.getInstance().getTextureManager().register("omiya_crowd",dynamic);
        layer = RenderType.entityCutoutNoCull(texture);
    }

    void draw(Matrix4f pose,int row,float sit) {
        if (vertices==null) vertices = batch.getBuffer(layer);
        packedLight=ActorLight.sample(pose);
        // Project the direction to the camera onto the car's floor, preserving its roll and pitch.
        float x = -(pose.m00()*pose.m30()+pose.m01()*pose.m31()+pose.m02()*pose.m32());
        float z = -(pose.m20()*pose.m30()+pose.m21()*pose.m31()+pose.m22()*pose.m32());
        int view = Math.abs(x)>Math.abs(z) ? (x>0 ? 2 : 3) : (z>0 ? 0 : 1);
        float length = (float)Math.sqrt(x*x+z*z);
        float sin = length>.001f ? x/length : 0;
        float cos = length>.001f ? z/length : 1;
        float u = (row%GRID+view*.25f)/GRID;
        float v = (float)(row/GRID)/GRID;
        float top = 32*PIXEL-.12f*sit;
        float bottom = 10*PIXEL*sit;
        float end = v+(top-bottom)/(32*PIXEL*GRID);
        float dx = 8*PIXEL*cos;
        float dz = -8*PIXEL*sin;
        vertex(pose,-dx,bottom,-dz,u,end);
        vertex(pose,dx,bottom,dz,u+.25f/GRID,end);
        vertex(pose,dx,top,dz,u+.25f/GRID,v);
        vertex(pose,-dx,top,-dz,u,v);
    }

    private void vertex(Matrix4f pose,float x,float y,float z,float u,float v) {
        // Approximate the shaded faces of the full player model on a single flat quad.
        vertices.addVertex(pose,x,y,z).setColor(0xffb2b2b2).setUv(u,v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(packedLight).setNormal(0,1,0);
    }

    void flush() {
        if (vertices==null) return;
        batch.endBatch(layer);
        vertices = null;
    }

    @Override public void close() {
        storage.close();
        Minecraft.getInstance().getTextureManager().release(texture);
    }
}
