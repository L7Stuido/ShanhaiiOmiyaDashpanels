package com.shanhaii.omiyadashpanels.crew.client;

import com.shanhaii.omiyadashpanels.crew.CabinPlan.Pose;
import com.shanhaii.omiyadashpanels.crew.Uniforms;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import static com.shanhaii.omiyadashpanels.crew.client.CrewDraft.*;

/** A block-scale calibration mannequin. Model units are sixteenths of a block, Y up and Z forward. */
final class CrewPreview {
    private static final int BOOT = 0xff1a222c, SKIN = 0xffedb693, HAIR = 0xff392c29;
    private static final int WHITE = 0xffeef7f5;
    private UniformMesh uniform;
    private CrewIdle idle = CrewIdle.STILL;
    private final Matrix4f base;
    private final VertexConsumer vertices;

    private CrewPreview(Matrix4f transform, VertexConsumer consumer) {
        base = transform;
        vertices = consumer;
    }

    static void walker(Matrix4f transform, VertexConsumer consumer, float swing, boolean slim) {
        var model = new CrewPreview(new Matrix4f(transform).scale(.05859375f).translate(0, 12, 0), consumer);
        model.person(new Pose(0,0,0,0,0,30,slim), Role.PASSENGER, 3, swing);
    }

    static void passenger(Matrix4f transform, VertexConsumer consumer, float swing, float sit) {
        var model = new CrewPreview(new Matrix4f(transform).scale(.05859375f).translate(0, 12-2*sit, 0), consumer);
        model.standing = 1-sit;
        model.stride = swing;
        model.person(new Pose(0,0,0,0,0,81,false), Role.PASSENGER, 4, 0);
    }

    static void seat(Matrix4f transform, VertexConsumer consumer) {
        new CrewPreview(new Matrix4f(transform).scale(.05859375f).translate(0,10.7f,0),consumer).chair();
    }

    static Vector3f tnSeat() { return new Vector3f(.8f,1.38f,10.30f); }

    static Matrix4f drivingSeat(Matrix4f car) {
        return new Matrix4f(car).translate(tnSeat()).scale(.88f);
    }

    static void driver(Matrix4f car, VertexConsumer consumer, Uniforms.Style style,
                       Vector3f origin, Vector3f throttle, Vector3f valve, float point, CrewIdle idle) {
        var pose = new Matrix4f(car).translate(origin).scale(.88f);
        float unit = .05859375f*.88f;
        var model = new CrewPreview(new Matrix4f(pose).scale(.05859375f).translate(0,10.7f,0),consumer);
        model.uniform = new UniformMesh(consumer,style.cap,ActorLight.sample(pose));
        model.idle = idle;
        if (throttle != null) model.throttle = throttle.sub(origin).div(unit).sub(0,10.7f,0);
        if (valve != null) model.valve = valve.sub(origin).div(unit).sub(0,10.7f,0);
        model.person(new Pose(0,0,0,0,7,81,false),Role.DRIVER,1,point);
    }

    private Vector3f throttle, valve;

    private void reach(Matrix4f torso, int side, Vector3f target, float point) {
        var shoulder = torso.transformPosition(new Vector3f(side*5.8f,10,0));
        var direction = new Vector3f(target).sub(shoulder);
        if (side < 0) direction.lerp(new Vector3f(0,3.7f,10),point);
        float length = direction.length();
        if (length < .01f) return;
        var arm = new Matrix4f(base).translate(shoulder)
                .rotateTowards(direction.normalize(),new Vector3f(0,1,0));
        arm.rotateX(rad(-90));
        uniform.sleeve(arm,side,3.8f,length+1.3f);
    }

    static void guard(Matrix4f pose, VertexConsumer consumer, Uniforms.Style style, float standing, float press, float lean, float stride, CrewIdle idle) {
        var model = new CrewPreview(new Matrix4f(pose).scale(.05859375f).translate(0,10.7f+1.3f*standing,0),consumer);
        model.uniform = new UniformMesh(consumer,style.cap,ActorLight.sample(pose));
        model.idle = idle;
        model.press = press;
        model.stride = stride;
        model.standing = standing;
        model.person(new Pose(0,0,0,0,0,81,true),Role.CONDUCTOR,4,lean);
    }

    private float standing, stride, press;

    private CrewPreview(GuiGraphics graphics, int cx, int cy, float scale, float yaw, float pitch) {
        graphics.flush();
        RenderSystem.enableDepthTest();
        vertices = graphics.bufferSource().getBuffer(RenderType.gui());
        base = new Matrix4f(graphics.pose().last().pose()).translate(cx, cy, 180)
                .scale(scale, -scale, 3).rotateX(rad(pitch)).rotateY(rad(yaw)).translate(0, -5, -3);
    }

    private static float rad(float angle) { return (float) Math.toRadians(angle); }

    static void render(GuiGraphics graphics, int cx, int cy, float scale, float yaw, float pitch,
                       Pose pose, Role role, int action, float blend, Uniforms outfit) {
        var view = new CrewPreview(graphics, cx, cy, scale, yaw, pitch);
        view.chair();
        var source = graphics.bufferSource();
        var layer = RenderType.gui();
        if (role!=Role.PASSENGER) {
            source.endBatch(layer);
            // Match the upward normal used by the shaded uniform faces in the world.
            Lighting.setupLevel();
            boolean driver = role==Role.DRIVER;
            var style = driver ? outfit.driver() : outfit.conductor();
            layer = UniformMesh.layer(style,driver);
            view.uniform = new UniformMesh(source.getBuffer(layer),style.cap,net.minecraft.client.renderer.LightTexture.FULL_BRIGHT);
        }
        view.person(pose, role, action, blend);
        source.endBatch(layer);
        if (role!=Role.PASSENGER) Lighting.setupFor3DItems();
    }

    private void chair() {
        box(base, 0, -11, 2, 21, .7f, 24, 0xff283c38);
        box(base, 0, -10.4f, 1, 10, 1, 10, 0xff586664);
        box(base, 0, -7, 1, 5, 6, 5, 0xff354345);
        box(base, 0, -4, 1, 13, 1, 11, 0xff859794);
        box(base, 0, -2.7f, 1, 13, 2, 11, 0xff318163);
        box(base, 0, 4, -4, 13, 16, 2, 0xff354a4c);
        box(base, 0, 4, -2.8f, 12, 14, 1, 0xff36896e);
        box(base, 0, 13.2f, -4, 10, 3.5f, 2, 0xff598c7a);
        for (int side : new int[]{-1, 1}) {
            box(base, side * 7, -1, 1, 1, 5, 2, 0xff657878);
            box(base, side * 7, 1.5f, 2, 1.7f, 1, 7, 0xff455958);
        }
    }

    private void person(Pose pose, Role role, int action, float blend) {
        boolean passenger = role == Role.PASSENGER;
        boolean driver = role == Role.DRIVER;
        boolean rise = action == 2 && !driver;
        float standing = action==4 ? this.standing : rise ? blend : 0;
        float turn = !driver && action == 1 ? -40 * blend : 0;
        Matrix4f hip = new Matrix4f(base).translate(pose.lateral(), pose.height()+(rise ? standing*1.5f : 0),
                pose.forward()+(rise ? standing*8 : 0)).rotateY(rad(pose.yaw()));
        boolean walking = action == 3;
        for (int side : new int[]{-1, 1}) {
            Matrix4f leg = new Matrix4f(hip).translate(side * 2, 0, 0);
            if (action==4) leg.rotateX(rad(-81*(1-standing)+side*stride*26));
            else if (walking) leg.rotateX(rad(side*blend*25));
            else leg.rotateY(rad(side*10*(1-standing))).rotateX(rad(-pose.legs()*(1-standing)));
            if (passenger) {
                box(leg, 0, -5, 0, 3.95f, 10, 4, 0xff263647);
                box(leg, 0, -11, .25f, 4, 2, 4.5f, BOOT);
            } else uniform.trouser(leg,side);
        }
        float lean = pose.lean() + idle.lean() + (driver && action == 2 ? 10*blend : 0);
        Matrix4f body = new Matrix4f(hip).rotateX(rad(lean)).rotateY(rad(turn))
                .rotateZ(rad(action==4 ? -39*blend : role == Role.CONDUCTOR ? 22*standing : 0));
        if (passenger) {
            box(body, 0, 6, 0, 8, 12, 4, 0xff987253);
            box(body, 0, 1.3f, 0, 8.1f, .9f, 4.1f, BOOT);
        } else uniform.coat(body);
        Matrix4f head = new Matrix4f(body).translate(0, 12, 0).rotateX(rad(-lean*.8f+idle.nod()))
                .rotateY(rad(idle.turn() + (action == 1 ? -18*blend : action==4 ? 35*blend : 0)));
        if (passenger) passengerHead(head);
        else uniform.head(head);
        for (int side : new int[]{-1, 1}) {
            Vector3f target = side > 0 ? throttle : valve;
            if (driver && target != null && target.lengthSquared() < 24*24) {
                reach(new Matrix4f().rotateX(rad(lean)),side,target,blend);
                continue;
            }
            float angle = driver ? 58 : 28;
            if (walking) angle = side*blend*18;
            if (action == 1 && side == -1 && !passenger) angle += (driver ? 43 : 48) * blend;
            if (action == 2 && driver) angle += 18 * blend;
            angle += side<0 ? idle.left() : idle.right();
            angle *= 1-standing;
            if (action==4) angle += side*stride*21+(side<0?press*62:0);
            float size = pose.slim() ? 3 : 4;
            Matrix4f arm = new Matrix4f(body).translate(side * (4+size/2), 10, 0).rotateX(rad(-angle));
            if (passenger) {
                box(arm, 0, -2.75f, 0, size, 9.5f, 4, 0xff987253);
                box(arm, 0, -8.75f, 0, size, 2.5f, 4, SKIN);
            } else uniform.sleeve(arm.translate(0,2,0),side,size,12);
        }
    }

    private void passengerHead(Matrix4f head) {
        box(head, 0, 4, 0, 8, 8, 8, SKIN);
        box(head, 0, 5, -1.7f, 8.15f, 6.2f, 5, HAIR);
        box(head, 0, 7, 0, 8.2f, 2.3f, 8.2f, HAIR);
        for (int side : new int[]{-1, 1}) {
            box(head, side*2, 3.5f, 4.05f, 1.7f, 1, .13f, WHITE);
            box(head, side*1.7f, 3.5f, 4.15f, .95f, 1, .12f, BOOT);
            box(head, side*2, 4.8f, 4.05f, 1.7f, .42f, .13f, HAIR);
        }
        box(head, 0, 1.5f, 4.08f, 1.8f, .45f, .16f, 0xffaa6554);
    }

    private static int shade(int color, int percent) {
        int r = (color >> 16 & 255)*percent/100;
        int g = (color >> 8 & 255)*percent/100;
        int b = (color & 255)*percent/100;
        return 0xff000000 | r << 16 | g << 8 | b;
    }

    private void box(Matrix4f parent, float x, float y, float z, float w, float h, float d, int color) {
        Matrix4f m = new Matrix4f(parent).translate(x, y, z).scale(w/2, h/2, d/2);
        face(m, color, 4,5,7,6);
        face(m, shade(color, 77), 1,0,2,3);
        face(m, shade(color, 68), 0,4,6,2);
        face(m, shade(color, 81), 5,1,3,7);
        face(m, color, 6,7,3,2);
        face(m, shade(color, 55), 0,1,5,4);
    }

    private void face(Matrix4f matrix, int color, int a, int b, int c, int d) {
        vertex(matrix, color, a);
        vertex(matrix, color, b);
        vertex(matrix, color, c);
        vertex(matrix, color, d);
    }

    private void vertex(Matrix4f matrix, int color, int id) {
        vertices.addVertex(matrix, (id & 1)*2-1, (id & 2)-1, (id & 4)/2-1).setColor(color);
    }
}
