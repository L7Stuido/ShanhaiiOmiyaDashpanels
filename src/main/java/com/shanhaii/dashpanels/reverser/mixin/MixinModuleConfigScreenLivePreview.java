package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.content.ModuleTransformAccess;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import moth.boxxed.panels.api.module.config.gui.ConfigFrameBuilder;
import moth.boxxed.panels.api.module.config.gui.ModuleConfigScreen;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Makes DashPanels' standard Vec3 editor preview Shanhaii instrument transforms locally. */
@Mixin(ModuleConfigScreen.class)
public abstract class MixinModuleConfigScreenLivePreview {
    @Shadow @Final private Module moduleToConfigure;
    @Shadow private ConfigFrameBuilder frameBuilder;

    @Inject(method = "setSelectedValue", at = @At("TAIL"))
    private void shanhaii$enableTransformPreview(ModuleConfigValue<?, ?> selected, CallbackInfo ci) {
        if (!(moduleToConfigure instanceof ModuleTransformAccess module)) {
            return;
        }
        if (selected == module.offsetConfig()) {
            installPreview(module.offsetConfig());
        } else if (selected == module.rotationConfig()) {
            installPreview(module.rotationConfig());
        }
    }

    private void installPreview(ModuleConfigValue.Vec3Value config) {
        for (int axis = 0; axis < 3; axis++) {
            Object widget = frameBuilder.getWidgets().get(axis, 1);
            if (widget instanceof EditBox box) {
                int selectedAxis = axis;
                box.setResponder(text -> updateAxis(config, selectedAxis, text));
            }
        }
    }

    private static void updateAxis(ModuleConfigValue.Vec3Value config, int axis, String text) {
        final double value;
        try {
            value = Double.parseDouble(text);
        } catch (NumberFormatException ignored) {
            return;
        }
        if (!Double.isFinite(value)) {
            return;
        }

        Vec3 current = config.get();
        if (Double.compare(component(current, axis), value) == 0) {
            return;
        }
        config.set(axis == 0 ? new Vec3(value, current.y(), current.z())
                : axis == 1 ? new Vec3(current.x(), value, current.z())
                : new Vec3(current.x(), current.y(), value));
    }

    private static double component(Vec3 value, int axis) {
        return axis == 0 ? value.x() : axis == 1 ? value.y() : value.z();
    }
}
