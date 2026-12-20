package com.shanhaii.omiyadashpanels.signs;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Parsed once per DISPLAY, retaining the original JSON separately for blueprint round trips. */
public record SignLayout(Role role, Rect clip, int paper, List<Field> single, List<Field> bilingual,
                         List<String> fixed, int initial, int ticks, boolean upward) {
    public enum Role { RUN_CODE, DESTINATION }
    public record Rect(double x, double y, double width, double height) {
        static final Rect FULL = new Rect(0, 0, 1, 1);
        static Rect read(JsonElement raw, Rect fallback) {
            if (raw == null || !raw.isJsonArray() || raw.getAsJsonArray().size() != 4) return fallback;
            var a = raw.getAsJsonArray();
            double x = a.get(0).getAsDouble(), y = a.get(1).getAsDouble();
            double w = a.get(2).getAsDouble(), h = a.get(3).getAsDouble();
            if (!(x >= 0 && y >= 0 && w > 0 && h > 0 && x+w <= 1.00001 && y+h <= 1.00001))
                return fallback;
            return new Rect(x, y, Math.min(1-x,w), Math.min(1-y,h));
        }
    }
    public record Field(boolean latin, Rect rect, String font, int ink, String align, String verticalAlign) {}
    public static final List<String> DEFAULTS = List.of("回送", "试运营", "团体", "普通", "快速", "特急");

    public static SignLayout parse(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            var root = JsonParser.parseString(json).getAsJsonObject();
            String name = text(root, "signRole", "LEGACY");
            if ("LEGACY".equals(name)) return null;
            Role role = Role.valueOf(name);
            JsonObject window = root;
            if (root.has("windows")) {
                window = null;
                for (var entry : root.getAsJsonArray("windows")) {
                    if (name.equals(text(entry.getAsJsonObject(),"signRole",""))) {
                        window = entry.getAsJsonObject();
                        break;
                    }
                }
                if (window == null) return null;
            }
            var style = object(root,"style");
            var strip = object(root,"strip");
            var fixed = new ArrayList<>(DEFAULTS);
            if (strip.has("fixed")) for (var raw : strip.getAsJsonArray("fixed")) {
                var item = raw.getAsJsonObject();
                int i = item.get("slot").getAsInt()-1;
                if (i>=0 && i<fixed.size()) fixed.set(i,text(item,"local",fixed.get(i)));
            }
            var scroll = object(window,"scroll");
            int initial = strip.has("initialSlot") ? Math.clamp(strip.get("initialSlot").getAsInt(),1,6)-1 : 0;
            int ticks = scroll.has("ticksPerFrame") ? Math.clamp(scroll.get("ticksPerFrame").getAsInt(),1,80) : 8;
            var layouts = object(window,"layouts");
            var single = role == Role.RUN_CODE
                    ? List.of(field(object(window,"text"),style,false,Rect.FULL))
                    : fields(layouts,"withoutLatin",style,false);
            var bilingual = role == Role.RUN_CODE ? single : fields(layouts,"withLatin",style,true);
            return new SignLayout(role, Rect.read(window.get("clip01"),Rect.FULL),
                    color(style,"paper",0xfff4ce), single, bilingual, List.copyOf(fixed), initial, ticks,
                    !"down".equalsIgnoreCase(text(scroll,"increasing","up")));
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static List<Field> fields(JsonObject layouts, String key, JsonObject style, boolean dual) {
        var result = new ArrayList<Field>();
        if (layouts.has(key)) for (var raw : layouts.getAsJsonArray(key)) {
            var f = raw.getAsJsonObject();
            result.add(field(f, style, "latin".equals(text(f,"field","local")), Rect.FULL));
        }
        if (!result.isEmpty()) return List.copyOf(result);
        if (!dual) return List.of(field(new JsonObject(),style,false,Rect.FULL));
        return List.of(field(new JsonObject(),style,false,new Rect(0,0,1,.65)),
                field(new JsonObject(),style,true,new Rect(0,.65,1,.35)));
    }

    private static Field field(JsonObject field, JsonObject style, boolean latin, Rect rect) {
        return new Field(latin, Rect.read(field.get("rect"),rect),
                text(field,"font",text(style,"font","")),color(field,"ink",color(style,"ink",0x291f23)),
                text(field,"align",text(style,"align","center")).toLowerCase(Locale.ROOT),
                text(field,"verticalAlign",text(style,"verticalAlign","middle")).toLowerCase(Locale.ROOT));
    }

    private static JsonObject object(JsonObject parent, String key) {
        var value = parent.get(key);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
    }

    private static String text(JsonObject parent, String key, String fallback) {
        var value = parent.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : fallback;
    }

    private static int color(JsonObject parent, String key, int fallback) {
        String hex = text(parent,key,"");
        return hex.matches("#[a-fA-F0-9]{6}") ? Integer.parseInt(hex.substring(1),16) : fallback;
    }
}
