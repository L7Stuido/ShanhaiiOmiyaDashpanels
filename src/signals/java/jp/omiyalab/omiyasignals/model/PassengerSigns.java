package jp.omiyalab.omiyasignals.model;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import java.util.*;
import net.minecraft.nbt.*;

public final class PassengerSigns {
    private static final Gson JSON = new Gson();
    private PassengerSigns() {}

    public record Names(String local, String zh, String kana, String latin) {}
    public record Line(String zh, String ja, String en, String code) {}
    public record Direction(String local, String zh, String ja, String en) {}
    public record Face(UUID id, UUID lineId, UUID trackId, String label, String directionId, Direction direction,
                       UUID terminusId, UUID neighborA, UUID neighborB, String endA, String endB, String towardEnd) {
        public Face {
            if (towardEnd != null && !towardEnd.equals("A") && !towardEnd.equals("B")) throw new IllegalArgumentException("无效的运行方向端");
        }
    }
    public record Station(Names names, Map<UUID,String> numbers, List<Face> faces) {
        public Station {
            numbers = numbers == null ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(numbers));
            faces = faces == null ? List.of() : List.copyOf(faces);
            var ids = new HashSet<UUID>();
            for (var face : faces) {
                if (face.id == null || !ids.add(face.id)) throw new IllegalArgumentException("站台面 UUID 缺失或重复");
                if (face.endA != null && !face.endA.isBlank() && face.endA.equals(face.endB))
                    throw new IllegalArgumentException("两端不能选择同一个轨道端点");
            }
        }
    }

    public static <T> T parse(JsonElement json, Class<T> type) {
        return JSON.fromJson(json, type);
    }
    public static void save(CompoundTag tag, Object signs) {
        if (signs != null) tag.put("PassengerSigns", JsonOps.INSTANCE.convertTo(NbtOps.INSTANCE, JSON.toJsonTree(signs)));
    }
    public static <T> T load(CompoundTag tag, Class<T> type) {
        var signs = tag.get("PassengerSigns");
        return signs == null ? null : parse(NbtOps.INSTANCE.convertTo(JsonOps.INSTANCE, signs), type);
    }
}
