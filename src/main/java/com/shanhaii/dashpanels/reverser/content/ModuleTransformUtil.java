package com.shanhaii.dashpanels.reverser.content;

import com.mojang.blaze3d.vertex.PoseStack;
import moth.boxxed.panels.api.module.Module;

/** Client-side rendering helper for the transform settings. */
public final class ModuleTransformUtil {
    private ModuleTransformUtil() {
    }

    public static void apply(Module module, PoseStack poseStack) {
        // Same adjustment as UnifiedPanelRenderer, including the active editor's local preview.
        poseStack.mulPose(PanelGeometry.adjustment(module));
    }
}
