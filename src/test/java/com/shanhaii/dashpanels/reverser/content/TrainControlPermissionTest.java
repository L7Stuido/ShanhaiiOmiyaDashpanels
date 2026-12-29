package com.shanhaii.dashpanels.reverser.content;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrainControlPermissionTest {
    @Test void legacyPublicPermissionFieldRemainsBinaryCompatible() throws NoSuchFieldException {
        var legacyField = TrainControlModule.class.getField("allowUnattended");
        assertNotNull(legacyField);
        assertEquals(boolean.class, legacyField.getType());
    }

    @Test void legacyDefaultAndUnconfiguredPermissionAreAllowedButConfiguredDenialFailsClosed() {
        var legacy = new CompoundTag();
        assertTrue(TrainControlModule.loadUnattendedPermission(legacy));

        legacy.putBoolean("allow_unattended", false);
        assertTrue(TrainControlModule.loadUnattendedPermission(legacy));

        legacy.putBoolean("allow_unattended_configured", false);
        assertTrue(TrainControlModule.loadUnattendedPermission(legacy));

        legacy.putBoolean("allow_unattended_configured", true);
        assertFalse(TrainControlModule.loadUnattendedPermission(legacy));

        legacy.putBoolean("allow_unattended", true);
        assertTrue(TrainControlModule.loadUnattendedPermission(legacy));

        legacy.putString("allow_unattended", "true");
        assertFalse(TrainControlModule.loadUnattendedPermission(legacy));

        legacy.putString("allow_unattended_configured", "true");
        assertFalse(TrainControlModule.loadUnattendedPermission(legacy));
    }
}
