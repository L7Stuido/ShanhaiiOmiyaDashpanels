package com.shanhaii.dashpanels.reverser.compat;

import com.shanhaii.omiyadashpanels.cab.CabConfig;
import com.simibubi.create.content.kinetics.RotationPropagator;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.server.level.ServerLevel;
import java.util.*;

/** Short-lived server-thread retry state. Never stores coordinates without the owning BE identity. */
public final class KineticTolerance {
    private record Pending(long firstTick, long failureSequence) {}
    private static final Map<ServerLevel, Map<KineticBlockEntity, Pending>> PENDING = new IdentityHashMap<>();
    private static long sequence;
    private KineticTolerance() {}

    public static boolean enabled() { return CabConfig.RELAXED_KINETICS.get(); }
    private static ServerLevel root(KineticBlockEntity be) {
        var body = dev.ryanhcode.sable.Sable.HELPER.getContaining(be);
        var level = body == null ? be.getLevel() : body.getLevel();
        return level instanceof ServerLevel server ? server : null;
    }
    public static void propagate(KineticBlockEntity be, Runnable original) {
        long before = sequence;
        var level = root(be);
        try { original.run(); }
        finally {
            var pending = PENDING.get(level);
            var value = pending == null ? null : pending.get(be);
            // Successful re-evaluation cancels the timer, including a nested
            // propagation. A failure in a nested call keeps its newer sequence.
            if (value != null && value.failureSequence <= before) pending.remove(be);
            if (pending != null && pending.isEmpty()) PENDING.remove(level, pending);
        }
    }
    public static boolean deferDirectionFailure(KineticBlockEntity be) {
        var level = root(be);
        if (!enabled() || level == null || CabConfig.DIRECTION_GRACE_TICKS.get() == 0) return false;
        var pending = PENDING.computeIfAbsent(level, ignored -> new IdentityHashMap<>());
        long now = level.getGameTime();
        var previous = pending.get(be);
        long first = previous == null ? now : previous.firstTick;
        if (now - first >= CabConfig.DIRECTION_GRACE_TICKS.get()) {
            pending.remove(be); return false;
        }
        pending.put(be, new Pending(first, ++sequence));
        return true;
    }
    public static void tick(ServerLevel level) {
        var pending = PENDING.get(level);
        if (pending == null) return;
        for (var be : List.copyOf(pending.keySet())) {
            if (be.isRemoved() || !com.shanhaii.omiyadashpanels.telemetry.drive.FloatSources.isLoaded(level, be.getBlockPos())
                    || SableDashpanelsAccess.findBlockEntity(level, be.getBlockPos()) != be) {
                pending.remove(be); continue;
            }
            // Recheck even if no block changed: otherwise one conflict could
            // remain forever after its first propagation returned early.
            RotationPropagator.handleAdded(be.getLevel(), be.getBlockPos(), be);
        }
        if (pending.isEmpty()) PENDING.remove(level, pending);
    }
    public static void forget(ServerLevel level) { PENDING.remove(level); }
    public static void clear() { PENDING.clear(); }
}
