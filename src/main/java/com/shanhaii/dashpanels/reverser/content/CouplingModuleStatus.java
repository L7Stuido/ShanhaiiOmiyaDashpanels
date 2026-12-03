package com.shanhaii.dashpanels.reverser.content;

import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.io.IInput;
import moth.boxxed.panels.compat.computercraft.IModuleLuaObject;
import net.minecraft.network.chat.Component;
import java.util.*;

/** Small, read-only telemetry summaries. Never serialize inventories or arbitrary module NBT. */
public final class CouplingModuleStatus {
    private CouplingModuleStatus() { }
    public static Component text(String key, Object... args) {
        return Component.translatable("screen.reverser_addon.train." + key, args);
    }
    public static Component describe(Module module) {
        try { return describeKnown(module); }
        catch (RuntimeException ignored) { return text("unavailable_reading"); }
    }
    private static Component describeKnown(Module module) {
        if (module instanceof ElectronicDisplayModule display) return text("image", display.currentImageNumber());
        if (module instanceof moth.boxxed.panels.content.modules.IndicatorBulbModule bulb)
            return text(bulb.lit ? "lit" : "unlit");
        if (module instanceof moth.boxxed.panels.content.modules.SevenSegmentModule display)
            return Component.literal(display.display == null ? "—" : display.display.substring(0, Math.min(128, display.display.length())));
        if (module instanceof TrainControlModule controller)
            return Component.translatable("tooltip.reverser_addon.train_status." + controller.status());
        if (module instanceof CouplingSocketModule socket) {
            if (socket.portCount() == 2) return Component.translatable("tooltip.reverser_addon.socket.dual_state",
                    socket.ports().stream().filter(p -> p.linkedEndpoint() != null).count(),
                    socket.ports().stream().filter(p -> p.holder() != null).count());
            return text(socket.linkedEndpoint() != null ? "connected" : socket.isCoverOpen() ? "open" : "closed");
        }
        Object control = CouplingControls.read(module);
        if (control instanceof Boolean state) return text(state ? "on" : "off");
        if (control instanceof CouplingControls.Stick stick)
            return text("stick", number(stick.x()), number(stick.y()), text(stick.trigger() ? "on" : "off"));
        if (module instanceof moth.boxxed.panels.content.modules.PushButtonModule && control instanceof Number n)
            return n.intValue() < 0 ? text("no_selection") : text("button", n.intValue() + 1);
        if (module instanceof moth.boxxed.panels.content.modules.knob.KnobModule && control instanceof Number n)
            return text("angle", number(n));
        if (module instanceof moth.boxxed.panels.content.modules.control_lever.ControlLeverModule && control instanceof Number n)
            return text("signal", number(n));
        if (control instanceof Number number) return text("position", number(number));
        if (control != null) return Component.literal(control.toString());
        if (module instanceof IModuleLuaObject lua) {
            Map<String, Object> values = new HashMap<>();
            // Only explicitly known zero-argument readers, never play/set methods.
            Set<String> readers = Set.of("getSpeed", "getFirstSignal", "getSecondSignal", "getVSignal", "getASignal",
                    "getLeadBp", "getEotBp", "getSignal", "getValue", "isActive", "getButtonMask", "getCurrentImage");
            lua.getMethods((name, callback) -> {
                if (!readers.contains(name)) return;
                try {
                    Object value = CouplingControls.invoke(module, name);
                    if (value instanceof Number || value instanceof Boolean) values.put(name, value);
                } catch (RuntimeException ignored) { /* A third-party reader may not be available on the server. */ }
            });
            if (values.containsKey("getFirstSignal")) return pair(values, "getFirstSignal", "getSecondSignal");
            if (values.containsKey("getVSignal")) return pair(values, "getVSignal", "getASignal");
            if (values.containsKey("getLeadBp")) return pair(values, "getLeadBp", "getEotBp");
            if (values.containsKey("getButtonMask")) return text("buttons", number(values.get("getButtonMask")));
            if (values.containsKey("getCurrentImage")) return text("image", number(values.get("getCurrentImage")));
            for (String name : List.of("getSpeed", "getSignal", "getValue")) {
                if (values.containsKey(name)) {
                    Component value = text("reading", number(values.get(name)));
                    if (values.get("isActive") instanceof Boolean active)
                        return value.copy().append(" · ").append(text(active ? "lit" : "unlit"));
                    return value;
                }
            }
            if (values.get("isActive") instanceof Boolean active) return text(active ? "lit" : "unlit");
        }
        if (module instanceof IInput input) return text("signal", input.getAnalog());
        return text("unavailable_reading");
    }
    private static Component pair(Map<String, Object> values, String a, String b) {
        return text("pair", number(values.get(a)), number(values.get(b)));
    }
    private static String number(Object value) {
        if (!(value instanceof Number n) || !Double.isFinite(n.doubleValue())) return "—";
        return java.math.BigDecimal.valueOf(n.doubleValue()).setScale(2, java.math.RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString();
    }
}
