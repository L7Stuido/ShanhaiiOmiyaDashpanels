package com.shanhaii.omiyadashpanels.crew.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.omiyadashpanels.crew.Uniforms;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Matrix4f;

/** Double-density player UVs, with separate cap and visor islands below the torso. */
final class UniformMesh {
    private final VertexConsumer vertices;
    private final boolean cap;
    private final int packedLight;

    static RenderType layer(Uniforms.Style style, boolean driver) {
        return RenderType.entityCutoutNoCull(ReverserAddon.path(driver ? style.driver : style.conductor));
    }

    UniformMesh(VertexConsumer vertices, boolean cap, int packedLight) {
        this.packedLight = packedLight;
        this.vertices = vertices;
        this.cap = cap;
    }

    void head(Matrix4f head) {
        cube(new Matrix4f(head).translate(0,4,0),0,0,16,16,16);
        if (cap) {
            cube(new Matrix4f(head).translate(0,8,0),0,64,18,6,18);
            cube(new Matrix4f(head).translate(0,6.6f,4.5f),72,64,18,1,7);
        }
    }

    void coat(Matrix4f body) {
        cube(new Matrix4f(body).translate(0,6,0),32,32,16,24,8);
    }

    void sleeve(Matrix4f arm, int side, float width, float length) {
        var center = new Matrix4f(arm).translate(0,-length/2,0).scale(width/4,length/12,1);
        cube(center,side<0 ? 80 : 64,side<0 ? 32 : 96,8,24,8);
    }

    void trouser(Matrix4f leg, int side) {
        cube(new Matrix4f(leg).translate(0,-6,0),side<0 ? 0 : 32,side<0 ? 32 : 96,8,24,8);
    }

    private void cube(Matrix4f matrix, int u, int v, int w, int h, int d) {
        matrix.scale(w/4f,h/4f,d/4f);
        face(matrix,u+d,v+d,w,h,255,6,7,5,4);
        face(matrix,u+d+w+d,v+d,w,h,210,3,2,0,1);
        face(matrix,u,v+d,d,h,212,2,6,4,0);
        face(matrix,u+d+w,v+d,d,h,235,7,3,1,5);
        face(matrix,u+d,v,w,d,255,2,3,7,6);
        face(matrix,u+d+w,v,w,d,170,4,5,1,0);
    }

    private void face(Matrix4f matrix, int u, int v, int width, int height, int light,
                      int topLeft, int topRight, int bottomRight, int bottomLeft) {
        vertex(matrix,topLeft,u,v,light);
        vertex(matrix,bottomLeft,u,v+height,light);
        vertex(matrix,bottomRight,u+width,v+height,light);
        vertex(matrix,topRight,u+width,v,light);
    }

    private void vertex(Matrix4f matrix, int corner, int u, int v, int light) {
        vertices.addVertex(matrix,(corner & 1)*2-1,(corner & 2)-1,(corner & 4)/2-1)
                .setColor(light,light,light,255).setUv(u/128f,v/128f)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0,1,0);
    }
}
