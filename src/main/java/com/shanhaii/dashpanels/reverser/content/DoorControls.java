package com.shanhaii.dashpanels.reverser.content;

import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.content.modules.PushButtonModule;
import moth.boxxed.panels.content.modules.SwitchModule;
import moth.boxxed.panels.content.modules.key_switch.KeySwitchModule;
import moth.boxxed.panels.content.modules.momentary_switch.MomentarySwitchModule;
import org.joml.Vector3d;

import java.util.regex.Pattern;

final class DoorControls {
    private static final Pattern SIDE = Pattern.compile("[左右](?=[侧側]?[开開关關]?[车車]?[门門])");
    private record NamedSide(String name, int index) {}

    private DoorControls() {}

    static String key(Module module) {
        NamedSide side = namedSide(module);
        if (side == null) return null;
        return (side.name().charAt(side.index()) == '左' ? "door:L" : "door:R")
                + side.name().substring(0, side.index()) + "|" + side.name().substring(side.index() + 1);
    }

    static boolean sameFunction(Module first, Module second) {
        NamedSide firstSide = namedSide(first);
        NamedSide secondSide = namedSide(second);
        return firstSide != null && secondSide != null
                && withoutSide(firstSide).equals(withoutSide(secondSide));
    }

    private static String withoutSide(NamedSide side) {
        return side.name().substring(0, side.index()) + side.name().substring(side.index() + 1);
    }

    private static NamedSide namedSide(Module module) {
        if (!(module instanceof SwitchModule || module instanceof MomentarySwitchModule
                || module instanceof KeySwitchModule || module instanceof PushButtonModule
                || module instanceof ATSButtonModule || module instanceof BlackSwitchModule)) return null;
        String name = module.getName();
        if (name == null) return null;
        var match = SIDE.matcher(name);
        if (!match.find()) return null;
        int index = match.start();
        if (match.find()) return null;
        // “左右车门” is a combined door command and remains name-addressed.
        if (index > 0 && "左右".indexOf(name.charAt(index - 1)) >= 0) return null;
        return new NamedSide(name, index);
    }

    /** Zero is an unresolved heading. An empty key cannot match an indexed control. */
    static String sourceKey(String key, int alignment) {
        if (!key.startsWith("door:") || alignment > 0) return key;
        if (alignment == 0) return "";
        return (key.startsWith("door:L") ? "door:R" : "door:L") + key.substring(6);
    }

    static int alignment(Vector3d travel, Vector3d cab) {
        if (travel == null || cab == null) return 0;
        double dot = travel.dot(cab);
        return Math.abs(dot) < 1e-4 ? 0 : dot > 0 ? 1 : -1;
    }

    static void release(Module module) {
        if (module instanceof PushButtonModule) CouplingControls.command(module, -1);
        else CouplingControls.command(module, false);
    }

    /** Evaluate a physical door output with the opposite handle's command, without moving either handle. */
    static int output(Module target, String extension, int raw, Module command) {
        if (command == null) return 0;
        if (target instanceof PushButtonModule)
            return CabOutputAuthority.rawSignal(command,
                    edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge.channelName(command.getName(), extension));
        boolean pressed = Boolean.TRUE.equals(CouplingControls.read(command));
        if (target instanceof KeySwitchModule && "in slot".equals(extension)) return raw;
        if (pressed == Boolean.TRUE.equals(CouplingControls.read(target))) return raw;
        if (target instanceof SwitchModule || target instanceof MomentarySwitchModule) {
            int strength = 15;
            boolean inverted = false;
            for (var option : target.getConfig().getValues()) {
                if ("output".equals(option.getId()) && option.get() instanceof Number n) strength = n.intValue();
                if ("inverted".equals(option.getId())) inverted = Boolean.TRUE.equals(option.get());
            }
            return pressed != inverted ? strength : 0;
        }
        return pressed ? 15 : 0;
    }
}
