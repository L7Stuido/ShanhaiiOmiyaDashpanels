package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import moth.boxxed.panels.api.module.Module;
import net.minecraft.world.phys.Vec3;

/** Client-side rendering helper for the transform settings. */
public final class ModuleTransformUtil {
    private ModuleTransformUtil() {
    }

    public static void apply(Module module, PoseStack poseStack) {
        if (!(module instanceof ModuleTransformAccess transform)) {
            return;
        }

        float centerX = (float) (module.getSize().x / 32.0D);
        float centerZ = (float) (module.getSize().y / 32.0D);
        Vec3 position = transform.offsetConfig().get();
        Vec3 angles = transform.rotationConfig().get();

        poseStack.translate(position.x(), position.y(), position.z());
        poseStack.rotateAround(Axis.XP.rotationDegrees((float) angles.x()), centerX, 0.0F, centerZ);
        poseStack.rotateAround(Axis.YP.rotationDegrees((float) angles.y()), centerX, 0.0F, centerZ);
        poseStack.rotateAround(Axis.ZP.rotationDegrees((float) angles.z()), centerX, 0.0F, centerZ);
    }
}
