package com.shanhaii.omiyadashpanels.controls;

import com.shanhaii.dashpanels.reverser.content.*;
import moth.boxxed.panels.api.module.IExternalUpdatable;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.ModuleHitResult;
import moth.boxxed.panels.api.module.ModuleType;
import moth.boxxed.panels.api.module.io.IInput;
import moth.boxxed.panels.content.modules.PushButtonModule;
import moth.boxxed.panels.content.modules.control_lever.ControlLeverModule;
import moth.boxxed.panels.content.modules.joystick.JoystickModule;
import moth.boxxed.panels.content.modules.key_switch.KeySwitchModule;
import moth.boxxed.panels.content.modules.knob.KnobModule;
import moth.boxxed.panels.content.modules.momentary_switch.MomentarySwitchModule;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

/** Module adapters are shared by keyboard and hardware input. */
public final class ControlAdapters {
    private static final Map<ResourceLocation, ControlAdapter> CUSTOM = new ConcurrentHashMap<>();
    private static final List<String> STEP = List.of("increase", "decrease");
    private static final List<String> BUTTONS = IntStream.range(0, 8).mapToObj(i -> "button_" + i).toList();
    private ControlAdapters() {}

    public static void register(ResourceLocation moduleType, ControlAdapter adapter) {
        CUSTOM.put(Objects.requireNonNull(moduleType), Objects.requireNonNull(adapter));
    }
    private static ControlAdapter custom(Module module) {
        ResourceLocation type = ModuleType.getKey(module.type);
        return type == null ? null : CUSTOM.get(type);
    }
    public static List<String> actions(Module module) {
        ControlAdapter adapter = custom(module);
        if (adapter != null) return List.copyOf(adapter.actions(module));
        if (module instanceof TrainControlModule) return List.of("open_gui", "horn", "bell");
        if (module instanceof BlackSwitchModule) return List.of("press", "close");
        if (module instanceof ReverserControllerModule) return List.of("up", "down", "press");
        if (module instanceof JoystickModule) return List.of("left", "right", "up", "down", "press");
        // Schema must exist before saved button-count config is loaded.
        if (module instanceof PushButtonModule) return BUTTONS;
        if (module instanceof com.shanhaii.omiyadashpanels.instrument.Instruments.Control custom && custom.lever()) return STEP;
        if (module instanceof KnobModule || module instanceof ControlLeverModule
                || module instanceof ThrottleModule || module instanceof ElectricControllerModule
                || module instanceof MNotchControllerModule
                || module instanceof SingleValveModule || module instanceof MultiValveModule
                || module instanceof KeyedReverserModule) return STEP;
        if (module instanceof IInput || module instanceof KeySwitchModule
                || module instanceof EOTControllerModule || module instanceof BlackSwitchModule) {
            return List.of("press");
        }
        return List.of();
    }

    public static void apply(Module module, ServerPlayer player, Map<String, Float> now,
                             Map<String, Float> old, boolean repeat) {
        ControlAdapter adapter = custom(module);
        if (adapter != null) {
            adapter.apply(module, player, now, old, repeat);
            return;
        }
        if (module instanceof TrainControlModule controller) {
            // The binding is an edge-triggered action.  Keeping it in the normal
            // seat session means it inherits the same body/cab authorization as
            // every other hardware control.
            controller.audio.input(player, controller, down(now, "horn"), edge(now, old, "bell"));
            if (edge(now, old, "open_gui"))
                com.shanhaii.dashpanels.reverser.content.TrainControlMonitor.open(player, controller);
            return;
        }
        if (module instanceof com.shanhaii.omiyadashpanels.instrument.Instruments.Control custom) {
            var combined = custom.combined();
            if (combined != null) {
                int next = now.containsKey("axis") ? combined.axis(value(now, "axis"))
                        : position(now, old, repeat, custom.position(), -combined.brake.length, combined.power.length, 1);
                if (next != custom.position()) custom.change(0, next);
                return;
            }
            int increment=direction(now);
            if (!repeat && direction(old)==increment) increment=0;
            boolean momentary=custom.instrument().definition.template == com.shanhaii.omiyadashpanels.instrument.Instrument.Template.BUTTON;
            boolean held=momentary ? down(now,"press") : edge(now,old,"press");
            if(com.shanhaii.dashpanels.reverser.traction.SteamDrive.input(custom,player,increment,held,false))return;
            if (custom.lever()) {
                int next = position(now, old, repeat, custom.position(), 0, custom.instrument().steps.length - 1, 1);
                if (next != custom.position()) custom.change(0, next);
            } else if (edge(now, old, "press")) {
                custom.change(0, custom.getAnalog() == 0 || custom.instrument().definition.template
                        == com.shanhaii.omiyadashpanels.instrument.Instrument.Template.BUTTON ? 1 : 0);
            }
        } else if (module instanceof JoystickModule stick) {
            float x = now.getOrDefault("axis_x", value(now, "right") - value(now, "left"));
            float y = now.getOrDefault("axis_y", value(now, "up") - value(now, "down"));
            boolean trigger = down(now, "press");
            if (stick.stickX == x && stick.stickY == y && stick.triggered == trigger) return;
            CompoundTag tag = new CompoundTag();
            tag.putFloat("stick_x", Math.clamp(x, -1F, 1F));
            tag.putFloat("stick_y", Math.clamp(y, -1F, 1F));
            tag.putBoolean("triggered", trigger);
            update(stick, player, tag);
        } else if (module instanceof MomentarySwitchModule momentary) {
            boolean pressed = down(now, "press");
            if (pressed == down(old, "press")) return;
            CompoundTag tag = new CompoundTag();
            tag.putBoolean("pressed", pressed);
            update(momentary, player, tag);
        } else if (module instanceof KeySwitchModule key) {
            if (key.isEmpty()) return;
            boolean toggle = key.togglable.get();
            if (toggle ? !edge(now, old, "press") : down(now, "press") == down(old, "press")) return;
            boolean[] currentTurn = {false};
            key.getValues((channel, reading) -> {
                if (channel.equals("turned")) currentTurn[0] = reading.getAnalog() > 0;
            });
            boolean turned = toggle ? !currentTurn[0] : down(now, "press");
            CompoundTag tag = new CompoundTag();
            tag.putBoolean("turned", turned);
            tag.putFloat("turn", turned ? 1F : 0F);
            update(key, player, tag);
        } else if (module instanceof KnobModule knob) {
            int next = position(now, old, repeat, knob.getAngle(), knob.angleRange.get().getMinimum(),
                    knob.angleRange.get().getMaximum(), 4);
            if (next != knob.getAngle()) updateInt(knob, player, "angle", next);
        } else if (module instanceof ControlLeverModule lever) {
            int next = position(now, old, repeat, lever.getSignal(), lever.outputRange.get().getMinimum(),
                    lever.outputRange.get().getMaximum(), 1);
            if (next != lever.getSignal()) updateInt(lever, player, "signal", next);
        } else if (module instanceof ThrottleModule throttle) {
            int next = position(now, old, repeat, throttle.getPosition(), 0, 15, 1);
            boolean active = now.containsKey("axis") || direction(now) != 0;
            boolean wasActive = old.containsKey("axis") || direction(old) != 0;
            if (next == throttle.getPosition() && active == wasActive) return;
            CompoundTag tag = new CompoundTag();
            tag.putInt("position", next);
            tag.putBoolean("locker_released", active);
            update(throttle, player, tag);
        } else if (module instanceof ElectricControllerModule controller) {
            int next = position(now, old, repeat, controller.getPosition(), 0, ElectricControllerModule.MAX_POSITION, 1);
            if (next != controller.getPosition()) updateInt(controller, player, "position", next);
        } else if (module instanceof MNotchControllerModule notch) {
            int next = position(now, old, repeat, notch.getPosition(), 0, notch.getMaxPosition(), 1);
            if (next != notch.getPosition()) updateInt(notch, player, "position", next);
        } else if (module instanceof ReverserControllerModule reverser) {
            boolean up = down(now, "up");
            boolean down = down(now, "down");
            if (up && down) return;
            if (up || down) {
                if (!edge(now, old, up ? "up" : "down") || up == (reverser.getAnalog() > 0)) return;
            } else if (!edge(now, old, "press")) return;
            reverser.onUse(player.level(), player);
        } else if (module instanceof KeyedReverserModule reverser) {
            if (reverser.isEmpty()) return;
            int next = position(now, old, repeat, reverser.getPosition(), -1, 1, 1);
            if (next != reverser.getPosition()) updateInt(reverser, player, "position", next);
        } else if (module instanceof SingleValveModule valve) {
            if (!valve.isEngaged() || valve.isControllerSlidOut() || valve.isEmpty()) return;
            int next = position(now, old, repeat, valve.getPosition(), 0, SingleValveModule.POSITION_ANGLES.length - 1, 1);
            if (next != valve.getPosition()) updateValve(valve, player, next);
        } else if (module instanceof MultiValveModule valve) {
            if (!valve.isEngaged() || valve.isControllerSlidOut() || valve.isEmpty()) return;
            int next = position(now, old, repeat, valve.getPosition(), 0, MultiValveModule.POSITION_ANGLES.length - 1, 1);
            if (next != valve.getPosition()) updateValve(valve, player, next);
        } else if (module instanceof PushButtonModule) {
            int count = intConfig(module, "buttons", 1);
            int width = count * 2 + intConfig(module, "gap", 0) * (count - 1);
            for (int i = 0; i < count; i++) {
                if (edge(now, old, "button_" + i)) {
                    module.onUse(new ModuleHitResult(new Vec3((i + 0.5) * width / count / 16, 0, 1.0 / 16)),
                            player.level(), player);
                }
            }
        } else if (module instanceof EOTControllerModule && edge(now, old, "press")) {
            module.onUse(new ModuleHitResult(new Vec3(2.5 / 16, 0, 1.0 / 16)), player.level(), player);
        } else if (module instanceof BlackSwitchModule toggle && down(now, "close")) {
            // One key can close both sides, including a side that was already closed.
            if (edge(now, old, "close") && toggle.getAnalog() != 0) toggle.onUse(player.level(), player);
        } else if (module instanceof BlackSwitchModule && edge(now, old, "press")) {
            module.onUse(player.level(), player);
        } else if (module instanceof IInput && edge(now, old, "press")) {
            module.onUse(new ModuleHitResult(new Vec3(1.0 / 16, 0, 1.0 / 16)), player.level(), player);
        }
    }
    private static int intConfig(Module module, String id, int fallback) {
        for (var config : module.getConfig().getValues()) {
            if (id.equals(config.getId()) && config.get() instanceof Integer value) return value;
        }
        return fallback;
    }
    private static int position(Map<String, Float> now, Map<String, Float> old, boolean repeat,
                                int current, int minimum, int maximum, int step) {
        if (now.containsKey("axis")) {
            return Math.clamp(Math.round(minimum + (value(now, "axis") + 1F) * 0.5F * (maximum - minimum)), minimum, maximum);
        }
        int direction = direction(now);
        if (direction == 0 || (!repeat && direction == direction(old))) return current;
        return Math.clamp(current + direction * step, minimum, maximum);
    }
    private static void updateValve(IExternalUpdatable module, ServerPlayer player, int position) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("position", position);
        tag.putBoolean("engaged", true);
        tag.putBoolean("controller_slid_out", false);
        update(module, player, tag);
    }
    private static void updateInt(IExternalUpdatable module, ServerPlayer player, String key, int value) {
        CompoundTag tag = new CompoundTag();
        tag.putInt(key, value);
        update(module, player, tag);
    }
    private static void update(IExternalUpdatable module, ServerPlayer player, CompoundTag tag) {
        module.update(player, tag, player.level().registryAccess());
        if (module instanceof com.shanhaii.omiyadashpanels.instrument.Fitted && module instanceof Module fitted) {
            var panel = fitted.parentBlockEntity;
            if (panel != null) {
                var network = panel.getOrCreate();
                if (network != null) panel.networkUpdate(network);
            }
        }
    }
    private static int direction(Map<String, Float> values) {
        return Integer.compare(down(values, "increase") ? 1 : 0, down(values, "decrease") ? 1 : 0);
    }
    private static boolean edge(Map<String, Float> now, Map<String, Float> old, String action) {
        return down(now, action) && !down(old, action);
    }
    private static boolean down(Map<String, Float> values, String action) { return value(values, action) > 0.5F; }
    private static float value(Map<String, Float> values, String action) { return values.getOrDefault(action, 0F); }
}

