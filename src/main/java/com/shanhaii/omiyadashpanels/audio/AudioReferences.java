package com.shanhaii.omiyadashpanels.audio;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.shanhaii.omiyadashpanels.trainpack.VehiclePack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Only the layers of physical bogey profiles can authorize objects. */
public final class AudioReferences {
    private AudioReferences() {}

    public static Set<String> scan(byte[] blueprint) throws IOException {
        Set<String> refs = new LinkedHashSet<>();
        var root = VehiclePack.readBlueprint(blueprint);
        for (var sub : root.getList("sub_levels", Tag.TAG_COMPOUND)) {
            var level = (CompoundTag) sub;
            var entities = level.getList("block_entities", Tag.TAG_COMPOUND);
            var palette = level.getList("block_palette", Tag.TAG_COMPOUND);
            for (var item : level.getList("blocks", Tag.TAG_COMPOUND)) {
                var block = (CompoundTag) item;
                if (!block.contains("block_entity_data_id", Tag.TAG_ANY_NUMERIC)) continue;
                int index = block.getInt("block_entity_data_id");
                int type = block.getInt("palette_id");
                if (index < 0 || index >= entities.size() || type < 0 || type >= palette.size()) continue;
                var be = entities.getCompound(index);
                if (!"simurail:physics_bogey".equals(be.getString("id"))) continue;
                var extra = be.getCompound("options").getCompound("type").getCompound("extra");
                String json = extra.getString("omiya_audio_profile");
                if (json.isEmpty()) continue;
                refs.addAll(profile(json));
                if (refs.size() > AudioFiles.MAX_REFS) throw new IOException("走行音引用过多");
            }
        }
        return Set.copyOf(refs);
    }

    static Set<String> profile(String json) throws IOException {
        if (json.length() > 16384 || json.getBytes(StandardCharsets.UTF_8).length > 16384)
            throw new IOException("走行音配置超过 16 KiB");
        try (var reader = new JsonReader(new StringReader(json))) {
            JsonObject profile = read(reader, 0).getAsJsonObject();
            if (reader.peek() != JsonToken.END_DOCUMENT || !profile.has("version")
                    || !profile.get("version").toString().equals("1")
                    || !Set.of("version","mode","motor","stages","layers").containsAll(profile.keySet())) throw invalid();
            String mode = profile.get("mode").getAsString();
            if ("synth".equals(mode)) return Set.of();
            if (!"sample".equals(mode) && !"hybrid".equals(mode)) throw invalid();
            JsonArray layers = profile.getAsJsonArray("layers");
            if (layers == null || layers.isEmpty() || layers.size() > 12) throw invalid();
            var refs = new LinkedHashSet<String>();
            for (var value : layers) {
                JsonObject layer = value.getAsJsonObject();
                if (!layer.keySet().equals(Set.of("file","kind","state","curve"))) throw invalid();
                var file = layer.getAsJsonPrimitive("file");
                if (!file.isString() || !AudioFiles.valid(file.getAsString())) throw invalid();
                refs.add(file.getAsString());
            }
            return refs;
        } catch (RuntimeException e) {
            throw invalid();
        }
    }

    private static JsonElement read(JsonReader reader, int depth) throws IOException {
        if (depth > 8) throw invalid();
        return switch (reader.peek()) {
            case BEGIN_OBJECT -> {
                var obj = new JsonObject();
                reader.beginObject();
                while (reader.hasNext()) {
                    String name = reader.nextName();
                    if (obj.has(name)) throw invalid();
                    obj.add(name, read(reader, depth + 1));
                }
                reader.endObject();
                yield obj;
            }
            case BEGIN_ARRAY -> {
                var array = new JsonArray();
                reader.beginArray();
                while (reader.hasNext()) array.add(read(reader, depth + 1));
                reader.endArray();
                yield array;
            }
            case NUMBER -> {
                String number = reader.nextString();
                if (!Double.isFinite(Double.parseDouble(number))) throw invalid();
                yield new JsonPrimitive(new java.math.BigDecimal(number));
            }
            case STRING -> new JsonPrimitive(reader.nextString());
            default -> throw invalid();
        };
    }

    private static IOException invalid() { return new IOException("无效的走行音资源清单"); }
}
