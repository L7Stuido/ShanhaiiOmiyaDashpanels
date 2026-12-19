package com.shanhaii.omiyadashpanels.crew.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

/** Small opaque details in player-model pixels, lit by the same world sample as the rider. */
final class PassengerProps {
    private static final RenderType LAYER = RenderType.entityCutoutNoCull(
            ResourceLocation.withDefaultNamespace("textures/misc/white.png"));
    private final VertexConsumer vertices;
    private final int light;
    private final Matrix4f box = new Matrix4f();

    private PassengerProps(VertexConsumer vertices,int light) {
        this.vertices = vertices;
        this.light = light;
    }

    static void draw(PoseStack pose, PlayerModel<?> model, PassengerIdle idle, float weight, int light) {
        var source = CrewActors.ACTORS;
        var item = new PassengerProps(source.getBuffer(LAYER),light);
        pose.pushPose();
        boolean headphones = idle.activity==PassengerIdle.Activity.HEADPHONES;
        if (idle.activity==PassengerIdle.Activity.CAMERA || idle.activity==PassengerIdle.Activity.LANDSCAPE) {
            Matrix4f local = pose.last().pose().scale(1/16f).translate(0,-1.5f,-10.25f).scale(weight);
            if (idle.activity==PassengerIdle.Activity.CAMERA) item.camera(local);
            else item.phone(local.translate(0,.4f,-.75f).rotateZ((float)Math.PI/2).scale(1.18f),idle.tap);
        } else if (headphones) {
            model.head.translateAndRotate(pose);
            item.headphones(pose.last().pose().scale(1/16f).translate(0,-4,0).scale(weight));
        } else {
            model.rightArm.translateAndRotate(pose);
            Matrix4f local = pose.last().pose().scale(1/16f);
            // The right hand carries the phone. A book spans the mirrored grip of both hands.
            local.translate(-1,9.7f,0).rotateX(-model.rightArm.xRot).rotateY(-model.rightArm.yRot);
            if (idle.activity==PassengerIdle.Activity.PHONE) {
                item.phone(local.translate(1.25f,-1.8f,-1).rotateY(-.2f).rotateX(.33f+.09f*idle.tap).scale(weight),idle.tap);
            } else {
                item.book(local.translate(3.8f,-1,-1.35f).rotateX(.76f).scale(weight),idle.tap);
            }
        }
        pose.popPose();
        source.endBatch(LAYER);
    }

    private void camera(Matrix4f m) {
        cube(m,0,0,0,5.6f,3.55f,2.65f,0xff252b35);
        cube(m,0,-1.9f,0,2,1,1.8f,0xff333b47);
        cube(m,0,0,-2.5f,3.35f,3.35f,3.1f,0xff161b21);
        cube(m,0,0,-4,3.6f,3.6f,.7f,0xff585f68);
        cube(m,0,0,-4.45f,2.8f,2.8f,.44f,0xff182638);
        cube(m,0,0,-4.7f,1.8f,1.8f,.25f,0xff365671);
        cube(m,0,0,1.38f,3.5f,2.3f,.3f,0xff527384);
        cube(m,0,3,0,1.3f,3,1.3f,0xff2d323c);
        for (int i=0;i<3;i++) {
            var leg = new Matrix4f(m).translate(0,4,0).rotateY(i*2.0943952f).rotateX(.246f);
            cube(leg,0,11.06f,0,.62f,22.12f,.62f,0xff303a40);
        }
    }

    private void phone(Matrix4f m,float scroll) {
        cube(m,0,0,0,2.8f,4.7f,.42f,0xff172335);
        cube(m,0,0,.23f,2.4f,4.1f,.08f,0xff8fc2cc);
        cube(m,0,-1.36f-scroll*.3f,.29f,2,.63f,.06f,0xff2b657f);
        cube(m,.3f,.44f-scroll*.46f,.29f,1.38f,.55f,.06f,0xffe2ecdf);
        cube(m,.76f,-1.64f,-.26f,.8f,.85f,.14f,0xff465267);
        cube(m,.76f,-1.64f,-.35f,.42f,.42f,.08f,0xff0d111c);
    }

    private void book(Matrix4f m,float turn) {
        cube(m,0,0,0,.62f,5.9f,.68f,0xff673326);
        for (int side=-1;side<=1;side+=2) {
            var page = new Matrix4f(m).rotateY(-side*(.26f+(side>0?.14f*turn:0)));
            cube(page,side*2.1f,0,0,4.2f,5.8f,.35f,0xff904530);
            cube(page,side*2.1f,0,.31f,3.95f,5.47f,.38f,0xfff3dfb5);
            cube(page,side*2.1f,-1.5f,-.2f,2.5f,.44f,.08f,0xffd4ad62);
            for (int i=0;i<4;i++) cube(page,side*2.1f,-1.7f+i*.9f,.52f,2.83f,.2f,.07f,0xff73624e);
        }
    }

    private void headphones(Matrix4f m) {
        cube(m,0,-4.72f,0,9.7f,.62f,1.6f,0xff212938);
        for (int side=-1;side<=1;side+=2) {
            cube(m,side*4.55f,-2.3f,0,.68f,4.7f,1.55f,0xff293044);
            cube(m,side*4.78f,.36f,0,1.36f,3.72f,3.72f,0xff171e2a);
            cube(m,side*5.5f,.36f,0,.32f,2.63f,2.65f,0xff698c9b);
            cube(m,side*5.7f,.36f,0,.16f,1.95f,1.95f,0xff27384b);
        }
    }

    private void cube(Matrix4f m,float x,float y,float z,float w,float h,float d,int color) {
        box.set(m).translate(x,y,z).scale(w/2,h/2,d/2);
        face(color,0,2,3,1);
        face(color,4,5,7,6);
        face(color,0,4,6,2);
        face(color,1,3,7,5);
        face(color,0,1,5,4);
        face(color,2,6,7,3);
    }

    private void face(int color,int a,int b,int c,int d) {
        vertex(color,a);
        vertex(color,b);
        vertex(color,c);
        vertex(color,d);
    }

    private void vertex(int color,int id) {
        vertices.addVertex(box,(id&1)*2-1,(id&2)-1,(id&4)/2-1)
                .setColor(color).setUv(.5f,.5f).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light).setNormal(0,1,0);
    }
}
