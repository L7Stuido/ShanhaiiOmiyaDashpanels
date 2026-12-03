package com.shanhaii.dashpanels.reverser.content;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Loaded-panel index, populated by panel ticks on each logical side. Never loads chunks. */
public final class CouplingPanels {
    /** A local sub-level coordinate is not globally unique: every vehicle can
     * contain a panel at (0,0,0). Include the physical body identity in the key. */
    private record PanelKey(UUID body, BlockPos pos) { }
    private record Seen(AbstractPanelBlockEntity panel, long tick) { }
    private static final Map<Level, Map<PanelKey, Seen>> PANELS = new WeakHashMap<>();
    private CouplingPanels() { }

    public static Level root(Module module) {
        return root(module.parentBlockEntity);
    }

    public static Level root(AbstractPanelBlockEntity panel) {
        Level level = panel.getLevel();
        if (level == null) return null;
        SubLevel sub = Sable.HELPER.getContaining(level, panel.getBlockPos());
        return sub == null ? level : sub.getLevel();
    }

    public static void observe(AbstractPanelBlockEntity panel) {
        Level level = root(panel);
        if (level == null) return;
        SubLevel body = Sable.HELPER.getContaining(panel.getLevel(), panel.getBlockPos());
        PanelKey key = new PanelKey(body == null ? null : body.getUniqueId(), panel.getBlockPos().immutable());
        synchronized (PANELS) {
            PANELS.computeIfAbsent(level, ignored -> new HashMap<>())
                    .put(key, new Seen(panel, level.getGameTime()));
        }
    }

    public static List<AbstractPanelBlockEntity> loaded(Level level) {
        synchronized (PANELS) {
            Map<PanelKey, Seen> entries = PANELS.get(level);
            if (entries == null) return List.of();
            entries.values().removeIf(seen -> seen.panel().isRemoved()
                    || level.getGameTime() - seen.tick() > 3 || seen.tick() > level.getGameTime());
            return entries.values().stream().map(Seen::panel).toList();
        }
    }

    public static SubLevel body(Module module) {
        return Sable.HELPER.getContaining(module.parentBlockEntity.getLevel(), module.getParentPos());
    }

    /** Stationary panels form individual benches, never one dimension-wide train. */
    public static String vehicle(Module module) {
        SubLevel sub = body(module);
        return sub == null ? "panel:" + module.getParentPos().asLong() : "body:" + sub.getUniqueId();
    }

    public static Vec3 worldPoint(Module module) {
        Vec3 local = module instanceof CouplingSocketModule socket
                ? CouplingGeometry.localPort(socket) : module.getParentPos().getCenter();
        SubLevel sub = body(module);
        return sub == null ? local : sub.logicalPose().transformPosition(local);
    }

    public static void sync(Module module) {
        if (module.parentBlockEntity == null || !(root(module) instanceof ServerLevel level)) return;
        AbstractPanelBlockEntity panel = module.parentBlockEntity;
        panel.setChanged();
        panel.blockChanged();
        var network = panel.getOrCreate();
        if (network != null) panel.networkUpdate(network);
        var packet = panel.getUpdatePacket();
        if (packet == null) return;
        Vec3 point = worldPoint(module);
        for (ServerPlayer player : level.players()) {
            if (player.position().distanceToSqr(point) < 128 * 128) player.connection.send(packet);
        }
    }

    public static void forgetLevel(Level level) {
        synchronized (PANELS) { PANELS.remove(level); }
        if (level instanceof ServerLevel server) TrainControlNetwork.forget(server);
    }
    public static void clearServer() {
        synchronized (PANELS) { PANELS.keySet().removeIf(level -> !level.isClientSide()); }
        CouplingCableItem.clear();
        TrainControlNetwork.clear();
    }
}
