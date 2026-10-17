package com.shanhaii.omiyadashpanels.controls;

import java.util.List;
import java.util.Map;

import moth.boxxed.panels.api.module.Module;
import net.minecraft.server.level.ServerPlayer;

/** Maps named control actions to one dashpanels module. */
public interface ControlAdapter {
    List<String> actions(Module module);

    void apply(Module module, ServerPlayer player, Map<String, Float> current,
               Map<String, Float> previous, boolean repeat);
}
