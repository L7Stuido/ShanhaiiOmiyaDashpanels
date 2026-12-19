package com.shanhaii.omiyadashpanels.controls.client;

import org.junit.jupiter.api.Test;
import java.util.HashSet;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.*;

class CabReloadKeysTest {
    @Test void bothReleaseOrdersAndNormalA() {
        for (boolean f3First : new boolean[]{true,false}) {
            var keys = new CabReloadKeys();
            assertTrue(keys.vanilla(GLFW_KEY_F3,GLFW_PRESS,true));
            assertTrue(keys.vanilla(GLFW_KEY_A,GLFW_PRESS,true));
            var held = new HashSet<>(Set.of(GLFW_KEY_A,GLFW_KEY_D,GLFW_KEY_F3));
            keys.filter(held);
            assertEquals(Set.of(GLFW_KEY_D),held);
            if (f3First) {
                assertTrue(keys.vanilla(GLFW_KEY_F3,GLFW_RELEASE,false));
                assertTrue(keys.vanilla(GLFW_KEY_A,GLFW_REPEAT,false));
                held.add(GLFW_KEY_A);
                keys.filter(held);
                assertFalse(held.contains(GLFW_KEY_A));
            }
            assertTrue(keys.vanilla(GLFW_KEY_A,GLFW_RELEASE,!f3First));
            if (!f3First) assertTrue(keys.vanilla(GLFW_KEY_F3,GLFW_RELEASE,false));
            assertFalse(keys.vanilla(GLFW_KEY_A,GLFW_PRESS,false));
            held.add(GLFW_KEY_A);
            keys.filter(held);
            assertTrue(held.contains(GLFW_KEY_A));
        }
    }

    @Test void pollingAloneAndMissedRelease() {
        var keys = new CabReloadKeys();
        var held = new HashSet<>(Set.of(GLFW_KEY_A,GLFW_KEY_F3));
        keys.filter(held);
        assertTrue(held.isEmpty());
        held.add(GLFW_KEY_A);
        keys.filter(held);
        assertTrue(held.isEmpty());
        keys.filter(held);
        assertFalse(keys.vanilla(GLFW_KEY_A,GLFW_PRESS,false));
    }
}
