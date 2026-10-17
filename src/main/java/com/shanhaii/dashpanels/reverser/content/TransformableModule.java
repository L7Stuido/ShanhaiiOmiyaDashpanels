package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.ModuleType;
import moth.boxxed.panels.api.module.config.ModuleConfig;
import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import net.minecraft.world.phys.Vec3;

/** Shared DashPanels position and rotation settings for Shanhaii instruments. */
public abstract class TransformableModule extends Module implements ModuleTransformAccess {
    protected final ModuleConfigValue.Vec3Value offset = new ModuleConfigValue.Vec3Value("offset", Vec3.ZERO);
    protected final ModuleConfigValue.Vec3Value rotation = new ModuleConfigValue.Vec3Value("rotation", Vec3.ZERO);

    protected TransformableModule(ModuleType<?> type, int x, int y) {
        super(type, x, y);
    }

    protected TransformableModule(ModuleType<?> type, int x, int y, int width, int height) {
        super(type, x, y, width, height);
    }

    @Override
    public void createConfig(ModuleConfig.Builder builder) {
        super.createConfig(builder);
        builder.add(offset);
        builder.add(rotation);
    }

    public void applyRenderTransform(PoseStack poseStack) {
        float centerX = (float) (getSize().x / 32.0D);
        float centerZ = (float) (getSize().y / 32.0D);
        Vec3 position = offset.get();
        Vec3 angles = rotation.get();

        poseStack.translate(position.x(), position.y(), position.z());
        poseStack.rotateAround(Axis.XP.rotationDegrees((float) angles.x()), centerX, 0.0F, centerZ);
        poseStack.rotateAround(Axis.YP.rotationDegrees((float) angles.y()), centerX, 0.0F, centerZ);
        poseStack.rotateAround(Axis.ZP.rotationDegrees((float) angles.z()), centerX, 0.0F, centerZ);
    }

    public ModuleConfigValue.Vec3Value offsetConfig() {
        return offset;
    }

    public ModuleConfigValue.Vec3Value rotationConfig() {
        return rotation;
    }

    @Override
    public boolean hasNativeTransformConfig() {
        return true;
    }
}
