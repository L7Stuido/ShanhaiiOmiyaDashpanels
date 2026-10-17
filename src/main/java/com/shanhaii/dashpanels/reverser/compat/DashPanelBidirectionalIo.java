package com.shanhaii.dashpanels.reverser.compat;

import com.shanhaii.omiyadashpanels.telemetry.api.IFloatInput;
import com.shanhaii.omiyadashpanels.telemetry.api.IMultiFloatInput;
import edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.io.IInput;
import moth.boxxed.panels.api.module.io.IMultiInput;
import moth.boxxed.panels.api.module.io.IMultiOutput;
import moth.boxxed.panels.api.module.io.IOutput;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Dashpanels 2.1 {@code ModuleIOType.decide} keeps a single direction.
 * Drive then lists that module as source-only or sink-only. Bidirectional
 * cab modules (EOT) need both named edges.
 */
public final class DashPanelBidirectionalIo {
    private DashPanelBidirectionalIo() {}

    public static List<String> collect(Level level, BlockPos pos, String moduleFilter, boolean wantSources) {
        AbstractPanelBlockEntity panel = DashPanelCableBridge.getPanel(level, pos);
        if (panel == null) return List.of();
        Set<String> channels = new LinkedHashSet<>();
        for (Map.Entry<String, Module> entry : panel.getModules()) {
            String name = entry.getKey();
            if (moduleFilter != null && !moduleFilter.equals(name)) continue;
            Module module = entry.getValue();
            if (wantSources) addSources(channels, name, module);
            else addSinks(channels, name, module);
        }
        return List.copyOf(channels);
    }

    private static void addSources(Set<String> channels, String name, Module module) {
        if (module instanceof IInput && !(module instanceof IMultiInput)) {
            channels.add(name);
        }
        if (module instanceof IMultiInput multi) {
            multi.getValues((extension, result) -> channels.add(DashPanelCableBridge.channelName(name, extension)));
        }
        if (module instanceof IFloatInput && !(module instanceof IMultiFloatInput) && !(module instanceof IInput)) {
            channels.add(name);
        }
        if (module instanceof IMultiFloatInput multi) {
            multi.getFloatValues((extension, result) -> channels.add(DashPanelCableBridge.channelName(name, extension)));
        }
    }

    private static void addSinks(Set<String> channels, String name, Module module) {
        if (module instanceof IOutput && !(module instanceof IMultiOutput)) {
            channels.add(name);
        }
        if (module instanceof IMultiOutput multi) {
            multi.setValues((extension, runnable) -> channels.add(DashPanelCableBridge.channelName(name, extension)));
        }
    }
}
