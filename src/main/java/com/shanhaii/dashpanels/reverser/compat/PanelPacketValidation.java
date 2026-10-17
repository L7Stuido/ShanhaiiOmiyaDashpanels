package com.shanhaii.dashpanels.reverser.compat;

import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.util.FlatAABB;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

import java.util.Map;

/** Small, side-independent guards shared by the server packet Mixins. */
public final class PanelPacketValidation {
    public static final int MAX_MODULE_NAME_LENGTH = 128;
    public static final int MAX_CONFIG_VALUES = 64;
    public static final int MAX_TAG_ENTRIES = 128;

    private PanelPacketValidation() {
    }

    public static boolean isSafeModuleName(String name) {
        if (name == null || name.isEmpty() || name.length() > MAX_MODULE_NAME_LENGTH) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            if (Character.isISOControl(name.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    public static boolean isFinite(Vec3 value) {
        return value != null
                && Double.isFinite(value.x)
                && Double.isFinite(value.y)
                && Double.isFinite(value.z);
    }

    public static boolean fitsContentArea(AbstractPanelBlockEntity panel, Module module) {
        try {
            if (panel == null || module == null || module.getPos() == null) {
                return false;
            }
            var area = panel.getContentArea();
            if (area == null || area.x() < 0 || area.y() < 0 || area.x() > 256 || area.y() > 256) {
                return false;
            }
            FlatAABB bounds = module.getShape()
                    .move(module.getPos().x, module.getPos().y)
                    .getBounds();
            return bounds != null
                    && Double.isFinite(bounds.minX)
                    && Double.isFinite(bounds.minY)
                    && Double.isFinite(bounds.maxX)
                    && Double.isFinite(bounds.maxY)
                    && bounds.minX >= 0.0D
                    && bounds.minY >= 0.0D
                    && bounds.maxX <= area.x()
                    && bounds.maxY <= area.y();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static boolean isSafeConfigMap(Map<String, CompoundTag> values) {
        if (values == null || values.size() > MAX_CONFIG_VALUES) {
            return false;
        }
        for (Map.Entry<String, CompoundTag> entry : values.entrySet()) {
            if (entry.getKey() == null || entry.getKey().length() > MAX_MODULE_NAME_LENGTH
                    || entry.getValue() == null || entry.getValue().size() > MAX_TAG_ENTRIES) {
                return false;
            }
        }
        return true;
    }

    public static boolean isSafeTag(CompoundTag tag) {
        return tag != null && tag.size() <= MAX_TAG_ENTRIES;
    }
}
