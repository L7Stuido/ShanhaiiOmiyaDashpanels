package com.shanhaii.omiyadashpanels.crew;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Server-thread cache owned by one level. Mechanical links and travel direction
 * are resolved by CrewConsist separately from the local geometry of each body. */
final class CabinCache {
    private static final int CHECK_INTERVAL = 40;
    private static final int EXPIRE_AFTER = 200;
    private final Map<ServerSubLevel, Entry> entries = new IdentityHashMap<>();
    private int nextSlot;

    // Include separate Workshop fittings in the same plot. The placed instance
    // owns the live door state, so replacing it must also replace the leaf handles.
    private record Part(BlockEntity owner, BlockState block, Object placed, Object rotation, String layout) {}

    private static List<Part> parts(ServerLevel level, ServerSubLevel body) {
        var parts = new ArrayList<Part>();
        for (var holder : body.getPlot().getLoadedChunks()) {
            for (var owner : holder.getChunk().getBlockEntities().values()) {
                if (!CabinPlan.isWorkshop(owner) || owner.isRemoved()) continue;
                try {
                    if (owner.getClass().getMethod("getParent").invoke(owner) != owner) continue;
                    var block = owner.getBlockState();
                    var rotation = owner.getClass().getMethod("getRotations", BlockState.class).invoke(owner, block);
                    parts.add(new Part(owner, block, WalkingSurface.model(level, owner.getBlockPos()),
                            rotation, CabinPlan.capture(owner)));
                } catch (ReflectiveOperationException | LinkageError ignored) {
                    // Unsupported Workshop version or an incomplete model during placement.
                }
            }
        }
        return parts;
    }

    private static final class Entry {
        final List<Part> parts;
        final List<ModelSeats> models = new ArrayList<>();
        boolean incomplete;
        long lastUse;
        long nextCheck;

        Entry(ServerLevel level, ServerSubLevel body, long firstCheck) {
            nextCheck = firstCheck;
            parts = parts(level, body);
            for (var part : parts) {
                if (part.placed == null && part.layout.isEmpty()) continue;
                try {
                    var car = ModelSeats.configured(level, part.owner, CabinPlan.read(part.owner));
                    if (car.cab != null || !car.doors.isEmpty()) models.add(car);
                } catch (ReflectiveOperationException | LinkageError | IllegalArgumentException
                         | com.google.gson.JsonParseException ignored) {
                    // A temporarily obstructed standing place fails construction before
                    // CabinWalk can be retained. Retry the saved layout on the next check.
                    if (!part.layout.isEmpty()) incomplete = true;
                }
            }
        }

        boolean valid(ServerLevel level, ServerSubLevel body, long now) {
            if (now < nextCheck) return true;
            nextCheck = now + CHECK_INTERVAL;
            if (incomplete || !parts.equals(parts(level, body))) return false;
            for (var car : models) {
                if (car.walk != null && !car.walk.unchanged()) return false;
            }
            return true;
        }
    }

    List<ModelSeats> find(ServerLevel level, ServerSubLevel body) {
        if (body.isRemoved() || body.getPlot() == null) {
            entries.remove(body);
            return List.of();
        }
        long now = level.getGameTime();
        var entry = entries.get(body);
        if (entry == null || !entry.valid(level, body, now)) {
            // Spread checks of cars discovered together over the next two seconds.
            nextSlot = (nextSlot + 7) % CHECK_INTERVAL;
            entry = new Entry(level, body, now + nextSlot + 1);
            entries.put(body, entry);
        }
        entry.lastUse = now;
        return entry.models;
    }

    boolean tick(ServerLevel level) {
        long now = level.getGameTime();
        boolean changed = false;
        for (var it = entries.entrySet().iterator(); it.hasNext();) {
            var pair = it.next();
            var body = pair.getKey();
            var entry = pair.getValue();
            if (now - entry.lastUse > EXPIRE_AFTER) {
                it.remove();
            } else if (body.isRemoved() || body.getPlot() == null || !entry.valid(level, body, now)) {
                it.remove();
                changed = true;
            }
        }
        return changed;
    }

    void invalidate(BlockPos anchor) {
        entries.values().removeIf(entry -> entry.parts.stream()
                .anyMatch(part -> part.owner.getBlockPos().equals(anchor)));
    }
}
