package com.shanhaii.omiyadashpanels.controls.client;

import java.util.Set;
import static org.lwjgl.glfw.GLFW.*;

/** F3+A belongs to vanilla for the complete physical A press, including the tail after F3-up. */
final class CabReloadKeys {
    private boolean reload;

    boolean vanilla(int key, int action, boolean f3Down) {
        if (key == GLFW_KEY_F3) return true;
        if (key != GLFW_KEY_A) return false;
        boolean pass = f3Down || reload;
        reload = pass && action != GLFW_RELEASE;
        return pass;
    }

    void filter(Set<Integer> down) {
        boolean f3 = down.remove(GLFW_KEY_F3);
        reload = down.contains(GLFW_KEY_A) && (f3 || reload);
        if (reload) down.remove(GLFW_KEY_A);
    }

    void clear() { reload = false; }
}
