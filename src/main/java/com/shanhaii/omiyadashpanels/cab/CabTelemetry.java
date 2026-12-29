package com.shanhaii.omiyadashpanels.cab;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.traction.SteamDrive;
import com.shanhaii.omiyadashpanels.telemetry.*;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.ModuleType;
import moth.boxxed.panels.api.module.io.IInput;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import java.util.*;

/** Server-owned readings and model state; never infer instrument identity from translated or user names. */
public final class CabTelemetry {
    public record Reading(String channel,double value,String unit,double min,double max,boolean available,long ageTicks) {public Reading(String c,double v,String u,double min,double max){this(c,v,u,min,max,true,0);}}
    public record Appearance(ResourceLocation type, boolean black, float angle, float first, float second,
                             boolean present, boolean ready, boolean active, int detail, float diameter,
                             float rectangleLength, float rectangleWidth, float flashHz) {
        public Appearance(ResourceLocation type, boolean black, float angle, float first, float second,
                          boolean present, boolean ready, boolean active, int detail) {
            this(type, black, angle, first, second, present, ready, active, detail, 1.0F, 0, 0, 0);
        }
        public static final Appearance UNKNOWN = new Appearance(ResourceLocation.parse("reverser_addon:unknown"),
                false, 0, 0, 0, true, true, false, 0);
    }
    public record Row(String key,String name,Component state,List<Reading> readings,Appearance appearance,String imageUrl,Map<String,Integer> keyHints, DeskDisplay display) {
        public Row(String key, String name, Component state, List<Reading> readings, Appearance appearance, String imageUrl, Map<String,Integer> hints) {
            this(key, name, state, readings, appearance, imageUrl, hints, null);
        }
        public Row(String key,String name,Component state,List<Reading> readings,Appearance appearance){this(key,name,state,readings,appearance,"",Map.of());}
        public Row(String key, String name, Component state, List<Reading> readings) {
            this(key, name, state, readings, Appearance.UNKNOWN);
        }
    }
    // The wire format allows eight channels per row. Keep driver data read-only.
    public static void firemanReadings(SteamDrive steam, List<Row> rows) {
        rows.add(new Row("system/fireman", "司炉席", Component.literal(steam.mode()), List.of(
                steamValue(steam, "SPEED", "km/h"), steamValue(steam, "MR", "kPa"),
                steamValue(steam, "BC", "kPa"), steamValue(steam, "BP", "kPa"),
                steamValue(steam, "IBC", "kPa"), steamValue(steam, "THROTTLE", "%"),
                steamValue(steam, "TRAVEL", "%"), steamValue(steam, "CYLINDER", "kPa"))));
        rows.add(new Row("system/boiler", "锅炉", Component.empty(), List.of(
                steamValue(steam, "BOILER", "kPa"), steamValue(steam, "WATER", "%"),
                new Reading("FIRE_KG", Math.round(steam.fireKg()), "kg", 0, 1000),
                steamValue(steam, "COAL_KG", "kg"), steamValue(steam, "WATER_KG", "kg"),
                steamValue(steam, "AUTO_REQUEST", ""))));
    }

    private static Reading steamValue(SteamDrive steam, String field, String unit) {
        int max = switch (unit) {
            case "%" -> 100;
            case "kg" -> 100000;
            case "km/h" -> 300;
            case "kPa" -> 2500;
            default -> 1;
        };
        double value = steam.reading("STEAM_" + field);
        return new Reading(field, Math.round(unit.equals("%") ? value * 100 : value), unit,
                field.equals("TRAVEL") ? -100 : 0, max);
    }

    public static Row sample(String key, Module module) {
        return sample(key,module,null);
    }
    public static Row sample(String key, Module module, Double physicalSpeedKmh) {
        var type = ModuleType.getKey(module.type);
        String id = type.getPath();
        List<Reading> readings = new ArrayList<>();
        float first = 0, second = 0;
        Object control = CouplingControls.read(module);
        float angle = number(CouplingControls.invoke(module, "getAngle"));
        boolean present = !(module instanceof Container c) || !c.isEmpty();
        boolean ready = CouplingControls.ready(module);
        boolean active = Boolean.TRUE.equals(control) || Boolean.TRUE.equals(CouplingControls.invoke(module, "isActive"));
        int detail = 0;
        String name = displayName(module);
        Component state = module instanceof com.shanhaii.omiyadashpanels.instrument.Fitted
                ? Component.empty() : CouplingModuleStatus.describe(module);
        if (module instanceof com.shanhaii.omiyadashpanels.instrument.Fitted fitted) {
            var data = fitted.instrument();
            int position = control instanceof Number n ? n.intValue() : 0;
            state = switch (data.definition.template) {
                case POWER -> Component.literal("P" + position);
                case BRAKE -> controlLabel("m_brake_controller", position, present, ready, state);
                case REVERSER -> label(active ? "forward" : "reverse");
                case KEY -> controlLabel("keyed_reverser", position, present, ready, state);
                case TRAIN_VALVE -> controlLabel("multivalve", position, present, ready, state);
                case ENGINE_VALVE -> controlLabel("singlevalve", position, present, ready, state);
                case LEVER -> {
                    if (data.definition.combined != null) {
                        detail = data.definition.combined.intervals();
                        yield Component.literal(data.definition.combined.label(position));
                    }
                    var channel = data.definition.channels.isEmpty() ? "" : data.definition.channels.getFirst().name;
                    double lever = data.value(module,0);
                    yield switch (channel) {
                        case "STEAM_REGULATOR" -> Component.literal(Math.round(100*lever) + "%");
                        case "STEAM_REVERSER" -> Component.literal(Math.round(200*lever-100) + "%");
                        default -> Component.literal(position + " 档");
                    };
                }
                case BUTTON -> Component.literal(active ? "按下" : "松开");
                case SWITCH -> Component.literal(active ? "开" : "关");
                default -> Component.empty();
            };
            int wiperMode=com.shanhaii.omiyadashpanels.instrument.WiperMotion.selected(data);
            if (wiperMode>=0) state=Component.literal(com.shanhaii.omiyadashpanels.instrument.WiperMotion.label(wiperMode));
            first = (float) data.value(module, 0);
            second = (float) data.value(module, 1);
            int index = 0;
            for (var channel : data.definition.channels) {
                if (!data.definition.template.receiver() || index == 8) break;
                double value = channel.min + data.values[index++] * (channel.max - channel.min);
                if (module instanceof FloatReadingStore store && store.readings$values().containsKey(channel.name))
                    reading(readings, module, channel.name, channel.name, value, channel.type.unit(), channel.max);
                else readings.add(new Reading(channel.name, value, channel.type.unit(), channel.min, channel.max));
            }
        } else if (module instanceof SpeedometerModule) {
            double speed = physicalSpeedKmh!=null&&Double.isFinite(physicalSpeedKmh)
                    ?Math.abs(physicalSpeedKmh):number(CouplingControls.invoke(module, "getSpeed"));
            first = (float) (speed / 300);
            if(physicalSpeedKmh!=null&&Double.isFinite(physicalSpeedKmh))
                readings.add(new Reading("",speed,"km/h",0,300));
            else reading(readings, module, "", "", speed, "km/h", 300);
        } else if (module instanceof DualPressureMeterModule) {
            boolean mr = id.equals("mr_aui_pressure_meter");
            first = number(CouplingControls.invoke(module, "getFirstSignal")) / 15;
            second = number(CouplingControls.invoke(module, "getSecondSignal")) / 15;
            reading(readings, module, mr ? "MR" : "BC", mr ? "MR" : "BC", first * 15, "RS", 15);
            reading(readings, module, mr ? "AUI" : "BP", mr ? "AUI" : "BP", second * 15, "RS", 15);
        } else if (module instanceof DualSpeedometerModule) {
            first = number(CouplingControls.invoke(module, "getLeadBp")) / 15;
            second = number(CouplingControls.invoke(module, "getEotBp")) / 15;
            reading(readings, module, alias(module, "lead_bp", "red_needle"), "LEAD", first * 15, "RS", 15);
            reading(readings, module, alias(module, "eot_bp", "black_needle"), "EOT", second * 15, "RS", 15);
        } else if (module instanceof DualIndicatorModule) {
            first = number(CouplingControls.invoke(module, "getVSignal")) / 15;
            second = number(CouplingControls.invoke(module, "getASignal")) / 15;
            reading(readings, module, "Vping", id.equals("aa_indicator") ? "A1" : id.equals("vv_indicator") ? "V1" : "V", first * 15, "RS", 15);
            reading(readings, module, "Aping", id.equals("vv_indicator") ? "V2" : id.equals("aa_indicator") ? "A2" : "A", second * 15, "RS", 15);
        } else {
            if (control instanceof Number n) first = n.floatValue();
            else if (control instanceof Boolean b) first = b ? 1 : 0;
            else first = number(CouplingControls.invoke(module, "getSignal"));
            if (module instanceof IInput input && control == null) first = input.getAnalog();
            if (control instanceof Number n) state = controlLabel(id, n.intValue(), present, ready, state);
            if (module instanceof KeyedReverserModule) angle = first * 45;
            if (module instanceof BlackSwitchModule) angle = first * 90;
            if (module instanceof ReverserControllerModule) angle = first > 0 ? 55 : -55;
            if (module instanceof TrainControlModule controller) {
                detail = controller.status();
                if (controller.traction().steam() && controller.traction().full()) {
                    var steam = controller.steam;
                    state = Component.literal(steam.mode());
                    for (String field : List.of("SPEED", "MR", "BP", "BC", "IBC", "BOILER", "WATER", "FIRE")) {
                        double value = steam.reading("STEAM_" + field);
                        boolean ratio = field.equals("WATER") || field.equals("FIRE");
                        String unit = ratio ? "%" : field.equals("SPEED") ? "km/h" : "kPa";
                        readings.add(new Reading("CAB_" + field, Math.round(ratio ? value*100 : value),
                                unit, 0, ratio ? 100 : 2500));
                    }
                }
            }
            // Zero also occurs in older snapshots and editor samples. Reserve it for the authored color.
            if (module instanceof RoundLightModule lamp) detail = 1 + lamp.lightColor().getId();
            if (module instanceof RedRotorLightModule lamp) detail = 1 + lamp.lightColor().getId();
            if (module instanceof CouplingSocketModule socket) {
                first = socket.isCoverOpen() ? 1 : 0; second = socket.portCount(); detail = socket.color();
                for (int i = 0; i < socket.portCount(); i++)
                    if (socket.linkedEndpoint(i) != null || socket.holder(i) != null) detail |= 1 << (4 + i);
            }
            if (module instanceof SoundboxModule) detail = (int) number(CouplingControls.invoke(module, "getButtonMask"));
            if (module instanceof ThrottleModule) second = Boolean.TRUE.equals(CouplingControls.invoke(module, "lockerReleased")) ? -22.5f : 0;
            if (module instanceof FloatReadingStore store) store.readings$values().keySet().stream().sorted().limit(8)
                    .forEach(channel -> reading(readings, module, channel, channel, 0, "", 15));
        }
        RoundLightModule lamp = module instanceof RoundLightModule light ? light : null;
        boolean rectangle = lamp != null && lamp.rectangular();
        return new Row(key, name, state, List.copyOf(readings), new Appearance(type,
                module instanceof ShellColoredModule shell && shell.blackShell(), angle, first, second,
                present,ready,active,detail,lamp == null ? 1 : (float)lamp.diameter(),
                rectangle ? (float)lamp.lengthMeters() : 0, rectangle ? (float)lamp.widthMeters() : 0,
                lamp == null ? 0 : (float)lamp.flashHz()),module instanceof ElectronicDisplayModule display ? display.hudImageUrl()
                        : module instanceof com.shanhaii.omiyadashpanels.instrument.Fitted fitted ? fitted.instrument().hash : "",
                keyHints(module), module instanceof TrainControlModule desk ? desk.display : null);
    }

    private static Map<String, Integer> keyHints(Module module) {
        if (!(module instanceof com.shanhaii.omiyadashpanels.controls.ModuleBindings bindings)) return Map.of();
        Map<String, Integer> hints = null;
        for (var entry : bindings.controls$bindings().entrySet()) {
            int key = entry.getValue().effective(module, entry.getKey());
            if (key < 0) continue;
            if (hints == null) hints = new HashMap<>();
            hints.put(entry.getKey(), key);
            if (hints.size() == 16) break;
        }
        return hints == null ? Map.of() : hints;
    }
    /** The same wording for a confirmed change and the live mouse target. */
    public static Component operation(Module module) {
        Object value = CouplingControls.read(module);
        if (value == null) return null;
        if (module instanceof com.shanhaii.omiyadashpanels.instrument.Fitted
                || module instanceof KeyedReverserModule
                || module instanceof SingleValveModule
                || module instanceof MultiValveModule
                || module instanceof MNotchControllerModule) {
            return sample("", module).state();
        }
        if (module instanceof ReverserControllerModule)
            return label(Boolean.TRUE.equals(value) ? "forward" : "reverse");
        if (value instanceof Boolean on) return Component.literal(on ? "开" : "关");
        if (value instanceof Number n) {
            String id = ModuleType.getKey(module.type).getPath();
            return controlLabel(id, n.intValue(), true, true, Component.literal(String.valueOf(n)));
        }
        return null;
    }

    public static String displayName(Module module) {
        String name = module.getName();
        if (module instanceof com.shanhaii.omiyadashpanels.instrument.Fitted fitted
                && (name.isBlank() || name.startsWith("instrument_") || name.startsWith("reverser_addon:instrument_"))) {
            return fitted.instrument().definition.name;
        }
        if (module instanceof TrainControlModule && (name.isBlank() || name.startsWith("train_control"))) return "列车总控";
        return name;
    }
    private static String alias(Module module, String primary, String alternate) {
        return module instanceof FloatReadingStore store && !store.readings$values().containsKey(primary)
                && store.readings$values().containsKey(alternate) ? alternate : primary;
    }
    private static float number(Object value) {
        return value instanceof Number n && Double.isFinite(n.doubleValue()) ? n.floatValue() : 0;
    }
    private static void reading(List<Reading> list, Module module, String channel, String label, double fallback, String unit, double max) {
        if (module instanceof FloatReadingStore store) {
            var raw = store.readings$values().get(channel);
            var resolved = FloatInstrumentBridge.resolvedReading(module, channel, raw);
            if (resolved != null) {
                list.add(new Reading(label,resolved.value(),resolved.unit(),resolved.minimum(),resolved.maximum(),ReadingFreshness.fresh(module,channel),ReadingFreshness.age(module,channel)));
                return;
            }
        }
        list.add(new Reading(label, fallback, unit, 0, max));
    }
    /** Matches railbrakes RailBrakesClientEvents, including inverse M-brake position ordering. */
    public static Component controlLabel(String id, int position, boolean present, boolean ready, Component fallback) {
        if ((id.equals("multivalve") || id.equals("singlevalve") || id.equals("keyed_reverser")) && !present)
            return label("no_handle");
        if ((id.equals("multivalve") || id.equals("singlevalve")) && !ready) return label("disengaged");
        String[] notches = switch (id) {
            case "multivalve" -> new String[]{"emergency", "service", "handle_in", "lap", "running", "release"};
            case "singlevalve" -> new String[]{"independent_emergency", "brake", "lap", "running_insert", "release"};
            default -> null;
        };
        if (notches != null) return label(notches[Math.clamp(position, 0, notches.length - 1)]);
        if (id.equals("keyed_reverser")) return label(position < 0 ? "reverse" : position > 0 ? "forward" : "neutral");
        if (id.equals("m_brake_controller")) return position == 0 ? label("independent_emergency") : position == 8 ? label("running")
                : Component.translatable("hud.reverser_addon.notch.service_level", 8 - position);
        if (id.equals("m_throttle_controller") || id.equals("throttle") || id.equals("electric_controller"))
            return Component.translatable("hud.reverser_addon.notch.power_level", position);
        return fallback;
    }
    private static Component label(String name) { return Component.translatable("hud.reverser_addon.notch." + name); }
}
