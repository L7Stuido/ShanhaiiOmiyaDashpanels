package jp.omiyalab.omiyasignals.data;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Persistent WebUI roles. Session tokens remain memory-only and are recreated on login. */
public final class WebAccessSavedData extends SavedData {
    public enum Role { DISPATCHER, VISITOR }
    public record Entry(UUID player, String name, Role role) {}

    private static final String DATA_NAME = "omiyasignals_web_access";
    private final Map<UUID, Entry> entries = new LinkedHashMap<>();

    public static WebAccessSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
            new Factory<>(WebAccessSavedData::new, WebAccessSavedData::load), DATA_NAME);
    }

    public Role role(ServerPlayer player) {
        Entry entry = entries.get(player.getUUID());
        return entry == null ? Role.VISITOR : entry.role();
    }

    /** Persist the UUID binding on first login and refresh only the display name later. */
    public Entry bind(ServerPlayer player) {
        Entry previous = entries.get(player.getUUID());
        return put(player.getUUID(), player.getGameProfile().getName(),
            previous == null ? Role.VISITOR : previous.role());
    }

    public Entry put(UUID player, String name, Role role) {
        if (player == null || role == null) throw new IllegalArgumentException("玩家或权限无效");
        Entry next = new Entry(player, name == null ? "" : name.trim(), role);
        Entry previous = entries.put(player, next);
        if (!next.equals(previous)) setDirty();
        return next;
    }

    public List<Entry> entries(MinecraftServer server) {
        Map<UUID, Entry> merged = new LinkedHashMap<>(entries);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Entry saved = merged.get(player.getUUID());
            merged.put(player.getUUID(), new Entry(player.getUUID(), player.getGameProfile().getName(),
                saved == null ? Role.VISITOR : saved.role()));
        }
        return List.copyOf(merged.values());
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Entry entry : entries.values()) {
            CompoundTag item = new CompoundTag();
            item.putUUID("Player", entry.player());
            item.putString("Name", entry.name());
            item.putString("Role", entry.role().name());
            list.add(item);
        }
        tag.put("Entries", list);
        tag.putInt("Schema", 1);
        return tag;
    }

    private static WebAccessSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        WebAccessSavedData data = new WebAccessSavedData();
        for (Tag raw : tag.getList("Entries", Tag.TAG_COMPOUND)) {
            CompoundTag item = (CompoundTag) raw;
            if (!item.hasUUID("Player")) continue;
            Role role;
            try { role = Role.valueOf(item.getString("Role")); }
            catch (IllegalArgumentException ignored) { role = Role.VISITOR; }
            data.entries.put(item.getUUID("Player"), new Entry(item.getUUID("Player"), item.getString("Name"), role));
        }
        return data;
    }
}
