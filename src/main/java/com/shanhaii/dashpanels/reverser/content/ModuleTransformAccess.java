package com.shanhaii.dashpanels.reverser.content;

import moth.boxxed.panels.api.module.config.ModuleConfigValue;

/** Access to the optional per-module transform settings added by this addon. */
public interface ModuleTransformAccess {
    ModuleConfigValue.Vec3Value offsetConfig();

    ModuleConfigValue.Vec3Value rotationConfig();

    /** Native Shanhaii modules already own these settings and must not get duplicates. */
    default boolean hasNativeTransformConfig() {
        return false;
    }
}
