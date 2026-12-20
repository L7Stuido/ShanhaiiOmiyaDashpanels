package cn.wanggong.railbrakes.compat;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/** Runtime-only placement barrier shared by pneumatic and panel adapters; never saved into a blueprint. */
public final class BlueprintReadiness {
    public enum Phase {
        PNEUMATIC("蓝图气动连接恢复中"), PANELS("蓝图电缆与驾驶位恢复中"),
        DRIVE("蓝图 DriveBySable 电缆核验中"), DRIVE_FAILED("蓝图 DriveBySable 连接未恢复，请检查日志并重连"),
        PLACEMENT("整列出库初始化中");
        private final String description;
        Phase(String description) { this.description = description; }
    }
    // Values must not retain their session. Aborted placement sessions can be collected.
    private static final Map<Object, Map<Phase, Set<UUID>>> PENDING = new WeakHashMap<>();
    private BlueprintReadiness() { }
    public static synchronized void begin(Object session, UUID body, Phase phase) {
        PENDING.computeIfAbsent(session, ignored -> new EnumMap<>(Phase.class))
                .computeIfAbsent(phase, ignored -> new HashSet<>()).add(body);
    }
    public static synchronized void complete(Object session, Phase phase) {
        var phases = PENDING.get(session);
        if (phases == null) return;
        phases.remove(phase);
        if (phases.isEmpty()) PENDING.remove(session);
    }
    public static synchronized String pending(UUID body) {
        return pending(body, false);
    }
    public static synchronized String placementDependencies(UUID body) {
        return pending(body, true);
    }
    private static String pending(UUID body, boolean excludePlacement) {
        for (Phase phase : Phase.values()) for (var phases : PENDING.values()) {
            if (excludePlacement && phase == Phase.PLACEMENT) continue;
            var bodies = phases.get(phase);
            if (bodies != null && bodies.contains(body)) return phase.description;
        }
        return "";
    }
}
