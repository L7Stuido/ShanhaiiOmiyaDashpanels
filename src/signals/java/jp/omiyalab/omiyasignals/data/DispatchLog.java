package jp.omiyalab.omiyasignals.data;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

public final class DispatchLog {
    public static final String ACTOR_WEBUI = "调度台";
    public static final String ACTOR_SYSTEM = "系统";
    public static final String ACTOR_INGAME = "现场";

    private DispatchLog() {}

    public static void record(DispatchSavedData data, MinecraftServer server, String actor, String action, String target, String detail) {
        if (data == null) {
            return;
        }
        long tick = server == null ? 0 : server.getTickCount();
        data.log(tick, actor == null || actor.isBlank() ? ACTOR_SYSTEM : actor, action, target, detail);
    }

    public static void record(DispatchSavedData data, ServerPlayer player, String action, String target, String detail) {
        MinecraftServer server = player == null ? null : player.getServer();
        String actor = player == null ? ACTOR_INGAME : player.getGameProfile().getName();
        record(data, server, actor, action, target, detail);
    }

    public static String clip(String value, int max) {
        if (value == null) {
            return "";
        }
        String trimmed = value.replaceAll("\\s+", " ").trim();
        if (trimmed.length() <= max) {
            return trimmed;
        }
        return trimmed.substring(0, max);
    }
}
