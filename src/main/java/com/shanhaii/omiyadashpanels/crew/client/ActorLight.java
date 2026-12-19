package com.shanhaii.omiyadashpanels.crew.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Actor matrices already contain the interpolated Sable pose and the event's view transform. */
final class ActorLight {
    private static final Matrix4f inverseView = new Matrix4f();
    private static final Vector3f relative = new Vector3f();
    private static final BlockPos.MutableBlockPos block = new BlockPos.MutableBlockPos();
    private static Vec3 camera;

    static void begin(RenderLevelStageEvent event) {
        inverseView.set(event.getPoseStack().last().pose()).invert();
        camera=event.getCamera().getPosition();
    }

    static int sample(Matrix4f pose) {
        pose.transformPosition(0,1,0,relative);
        inverseView.transformPosition(relative);
        block.set(camera.x+relative.x,camera.y+relative.y,camera.z+relative.z);
        return LevelRenderer.getLightColor(Minecraft.getInstance().level,block);
    }
}
