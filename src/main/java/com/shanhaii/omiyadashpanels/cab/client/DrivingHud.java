package com.shanhaii.omiyadashpanels.cab.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.shanhaii.omiyadashpanels.cab.CabTelemetry.Reading;
import com.shanhaii.omiyadashpanels.cab.CabTelemetry.Row;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.lwjgl.glfw.GLFW;

import java.util.*;

/** Default workshop cab. Keep panel IDs for wiring and use the actual seat bindings for hints. */
final class DrivingHud {
    private static final int WIDTH = 252;
    private static final int TEXT = 0xfff2f7f4, MUTED = 0xffadc6bd, GREEN = 0xff8ff0bd;
    private static final List<String> CONTROLS = List.of("instrument_power", "instrument_reverser",
            "instrument_key", "instrument_train_valve", "instrument_brake", "instrument_engine_valve",
            "m_throttle_controller", "reverser_controller", "keyed_reverser", "multivalve", "singlevalve");
    private static final List<String> ACTIONS = List.of("increase", "decrease", "up", "down", "press", "close", "open_gui", "horn", "bell");

    private DrivingHud() {}

    static boolean fireman(List<Row> rows) {
        return !rows.isEmpty() && rows.getFirst().key().equals("system/fireman");
    }

    static boolean applies(List<Row> rows) {
        return fireman(rows) || rows.stream().anyMatch(row -> type(row).startsWith("instrument_"));
    }

    private static String type(Row row) { return row.appearance().type().getPath(); }

    static String hints(Row row) {
        var result = new StringJoiner("  ");
        for (String action : ACTIONS) {
            Integer binding = row.keyHints().get(action);
            if (binding == null) continue;
            String label = switch (action) {
                case "increase" -> "+";
                case "decrease" -> "−";
                case "horn" -> "鸣笛 ";
                case "bell" -> "车钟 ";
                case "close" -> "关 ";
                case "up" -> "前 ";
                case "down" -> "后 ";
                default -> "";
            };
            result.add(label + key(binding));
        }
        return result.toString();
    }

    private static String key(int key) {
        if (key >= GLFW.GLFW_KEY_KP_0 && key <= GLFW.GLFW_KEY_KP_9) return "KP" + (key - GLFW.GLFW_KEY_KP_0);
        if (key >= GLFW.GLFW_KEY_A && key <= GLFW.GLFW_KEY_Z) return Character.toString(key);
        return switch (key) {
            case GLFW.GLFW_KEY_LEFT_BRACKET -> "[";
            case GLFW.GLFW_KEY_RIGHT_BRACKET -> "]";
            case GLFW.GLFW_KEY_SEMICOLON -> ";";
            case GLFW.GLFW_KEY_APOSTROPHE -> "'";
            case GLFW.GLFW_KEY_KP_ENTER -> "KP Enter";
            case GLFW.GLFW_KEY_KP_DECIMAL -> "KP.";
            case GLFW.GLFW_KEY_KP_DIVIDE -> "KP/";
            case GLFW.GLFW_KEY_KP_MULTIPLY -> "KP*";
            case GLFW.GLFW_KEY_KP_SUBTRACT -> "KP-";
            case GLFW.GLFW_KEY_KP_ADD -> "KP+";
            default -> InputConstants.Type.KEYSYM.getOrCreate(key).getDisplayName().getString();
        };
    }

    private static String reading(Reading value) {
        if (value == null || !value.available()) return "—";
        return Long.toString(Math.round(value.value()));
    }

    static List<String> shortcuts(List<Row> rows) {
        var lines = new ArrayList<String>();
        lines.add(fireman(rows) ? "司炉键位    未绑定项用右键操作" : "驾驶键位    KP 为数字小键盘");
        for (var row : rows) {
            if (row.keyHints().isEmpty()) continue;
            var keys = hints(row);
            if (!keys.isEmpty()) lines.add(row.name() + "    " + keys);
        }
        return lines;
    }

    static void draw(GuiGraphics g, List<Row> rows, String detailsKey) {
        var font = Minecraft.getInstance().font;
        var instruments = new HashMap<String, Reading>();
        var controls = new ArrayList<Row>();
        var doors = new StringJoiner("   ");
        String clock = "";
        String steam = "";
        boolean fireman = fireman(rows);
        for (Row row : rows) {
            for (var value : row.readings()) {
                String channel = value.channel().toUpperCase(Locale.ROOT);
                if (value.unit().equals("km/h") && channel.isEmpty()) channel = "SPEED";
                if (channel.startsWith("CAB_") && row.display() != null) {
                    steam = row.state().getString();
                    channel = channel.substring(4);
                }
                Reading old = instruments.get(channel);
                if (old == null || !old.available()) instruments.put(channel, value);
            }
            if (fireman) {
                if (row.key().equals("system/fireman")) clock = "司炉席  ·  " + row.state().getString();
                else if (!row.key().equals("system/boiler")) controls.add(row);
                continue;
            }
            if (row.key().equals("system/clock")) clock = row.state().getString();
            if (CONTROLS.contains(type(row)) || type(row).equals("instrument_lever")
                    && (row.keyHints().containsKey("increase") || row.appearance().detail() > 0)) controls.add(row);
            else if (row.keyHints().containsKey("close") && !row.name().equals("自动驾驶")) {
                String side = row.name().startsWith("左") ? "左门" : "右门";
                var press = row.keyHints().get("press");
                if (press != null) {
                    String feedback = row.state().getString();
                    doors.add(side + (Set.of("关","开","未齐","未知").contains(feedback) ? feedback : "未知") + " " + key(press));
                }
            }
        }
        controls.sort(Comparator.comparingInt(row -> CONTROLS.indexOf(type(row))));
        int primary = Math.min(controls.size(), fireman ? 7 : 5);
        int height = 33 + 13 * primary + (steam.isEmpty() ? 0 : 14) + (fireman ? 48 : 0);
        float scale = Math.min(1f, Math.min((g.guiWidth() - 12f) / WIDTH, (g.guiHeight() - 76f) / height));
        if (g.guiWidth() < 740) scale = Math.min(scale, Math.max(.75f, (g.guiWidth() * .5f - 104) / WIDTH));
        int bottom = g.guiHeight() - (g.guiWidth() / 2 < WIDTH * scale + 100 ? 57 : 7);
        g.pose().pushPose();
        g.pose().translate(6, bottom - Math.ceil(height * scale), 0);
        g.pose().scale(scale, scale, 1);
        g.fill(0, 0, WIDTH, height, 0xdd0b1917);
        g.fill(0, 0, WIDTH, 2, 0xff60d69f);
        g.fill(0, 2, WIDTH, 30, 0xcc12332c);
        g.pose().pushPose();
        g.pose().translate(7, 9, 0);
        g.pose().scale(1.65f, 1.65f, 1);
        g.drawString(font, reading(instruments.get("SPEED")), 0, 0, GREEN, false);
        g.pose().popPose();
        g.drawString(font, "km/h", 49, 13, MUTED, false);
        var pressure = new StringJoiner("   ");
        for (String name : List.of("MR", "BC", "BP")) {
            var value = instruments.get(name);
            if (value != null && value.unit().equals("kPa")) pressure.add(name + " " + reading(value));
        }
        if (pressure.length() > 0) pressure.add("kPa");
        g.drawString(font, font.plainSubstrByWidth(pressure.toString(), 164), 82, 7, TEXT, false);
        String second = doors.length() == 0 ? clock : doors.toString();
        g.drawString(font, font.plainSubstrByWidth(second, 116), 82, 18, MUTED, false);
        String help = detailsKey + " 键位";
        g.drawString(font, help, WIDTH - font.width(help) - 6, 18, GREEN, false);
        if (!steam.isEmpty()) {
            String boiler = reading(instruments.get("BOILER")) + " kPa   水 " + reading(instruments.get("WATER"))
                    + "%   火 " + reading(instruments.get("FIRE")) + "%   " + steam;
            g.drawString(font, font.plainSubstrByWidth(boiler, WIDTH-14), 7, height-12, GREEN, false);
        }
        if (fireman) {
            String direction = reading(instruments.get("TRAVEL"));
            if (instruments.get("TRAVEL").value() > 0) direction = "+" + direction;
            String drive = "汽门 " + reading(instruments.get("THROTTLE")) + "%    换向 " + direction
                    + "%    单机制动 " + reading(instruments.get("IBC")) + " kPa";
            g.drawString(font, drive, 7, 34, TEXT, false);
            g.drawString(font, "只读", WIDTH - 27, 34, MUTED, false);
            g.drawString(font, "锅炉 " + reading(instruments.get("BOILER")) + " kPa    水位 "
                    + reading(instruments.get("WATER")) + "%    炉煤 " + reading(instruments.get("FIRE_KG")) + " kg",
                    7, 48, GREEN, false);
            g.drawString(font, "储煤 " + reading(instruments.get("COAL_KG")) + " kg    储水 "
                    + reading(instruments.get("WATER_KG")) + " kg", 7, 62, GREEN, false);
            g.fill(7, 76, WIDTH - 7, 77, 0x70488973);
        }
        for (int index = 0; index < primary; index++) {
            Row row = controls.get(index);
            int y = (fireman ? 82 : 34) + index * 13;
            g.drawString(font, font.plainSubstrByWidth(row.name(), 72), 7, y, MUTED, false);
            g.drawString(font, font.plainSubstrByWidth(row.state().getString(), 82), 82, y,
                    row.appearance().ready() ? TEXT : 0xffffbd75, false);
            String keys = font.plainSubstrByWidth(hints(row), 78);
            if (fireman && keys.isEmpty()) keys = "右键";
            if (fireman && row.key().startsWith("standby/")) keys = "需投入本务";
            if (fireman && row.key().startsWith("locked/")) keys = "远端控制";
            if (fireman && instruments.get("AUTO_REQUEST").value() > 0) keys = "自动接管";
            g.drawString(font, keys, WIDTH - 7 - font.width(keys), y, GREEN, false);
        }
        g.pose().popPose();
    }
}
