package com.shanhaii.dashpanels.reverser.content;

import dev.ryanhcode.sable.Sable;
import edn.lakeopossmc.drivebysable.cable.graph.CableNetworkNode.CableNetworkSink;
import moth.boxxed.panels.api.module.Module;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;

import java.lang.reflect.Method;
import java.util.*;

/** Reads the Workshop animation on the receiving side, independently of switch state. */
public final class DoorFeedback {
    private static final String INPUT = "omiya.door.open/";
    private static final Bridge WORKSHOP = bridge();

    private record Bridge(Method at, java.lang.reflect.Field model, java.lang.reflect.Field state,
                          java.lang.reflect.Field groups, Method id, Method doors, Method progress) {}

    private static Bridge bridge() {
        try {
            var placed = Class.forName("jp.omiyalab.trainlighting.vehicle.PlacedDoors",false,DoorFeedback.class.getClassLoader());
            var model = placed.getField("model");
            var state = placed.getField("state");
            var group = Class.forName(state.getType().getName() + "$Group",false,DoorFeedback.class.getClassLoader());
            return new Bridge(placed.getMethod("at",BlockGetter.class,BlockPos.class),model,state,
                    model.getType().getField("groups"),group.getMethod("id"), group.getMethod("doors"),
                    state.getType().getMethod("progress",String.class,double.class));
        } catch (ReflectiveOperationException | LinkageError absent) { return null; }
    }

    private static final class Bank {
        int count, closed, open;
        boolean missing;
        void add(double progress) {
            if (!Double.isFinite(progress)) { missing = true; return; }
            count++;
            if (progress <= .001) closed++;
            if (progress >= .999) open++;
        }
        String label() {
            if (missing || count == 0) return "未知";
            return closed == count ? "关" : open == count ? "开" : "未齐";
        }
    }

    private final Bank left = new Bank(), right = new Bank();
    private final Set<String> seen = new HashSet<>();
    public boolean closed() { return "关".equals(left.label()) && "关".equals(right.label()); }
    public String label(boolean isLeft) { return (isLeft ? left : right).label(); }
    void incomplete() { left.missing = right.missing = true; }

    void sample(ServerLevel level, List<Module> modules, int alignment,
                Map<Long,Map<String,Set<CableNetworkSink>>> cables) {
        if (alignment == 0 || WORKSHOP == null) { incomplete(); return; }
        int beforeLeft = left.count, beforeRight = right.count;
        for (var module : modules) {
            var handle = DoorControls.handle(module);
            if (handle == null) continue;
            boolean localLeft = handle == DoorControls.DoorHandle.LEFT_OPEN || handle == DoorControls.DoorHandle.LEFT_CLOSE;
            Bank bank = (alignment > 0) == localLeft ? left : right;
            var channels = cables.getOrDefault(module.getParentPos().asLong(),Map.of());
            for (var entry : channels.entrySet()) {
                String name = entry.getKey();
                if (!name.equals(module.getName()) && !name.startsWith(module.getName() + " - ")) continue;
                for (var sink : entry.getValue()) {
                    if (!sink.isModule() || !sink.sinkChannel().startsWith(INPUT)) continue;
                    var pos = BlockPos.of(sink.position());
                    if (!level.hasChunkAt(pos) || Sable.HELPER.getContaining(level,pos) != CouplingPanels.body(module)) {
                        bank.missing = true;
                        continue;
                    }
                    var key = sink.sinkChannel().substring(INPUT.length());
                    if (seen.add(pos.asLong() + "/" + key)) read(level,pos,key,bank);
                }
            }
        }
        if (beforeLeft == left.count) left.missing = true;
        if (beforeRight == right.count) right.missing = true;
    }

    private void read(ServerLevel level, BlockPos pos, String key, Bank bank) {
        try {
            var placed = WORKSHOP.at.invoke(null,level,pos);
            if (placed != null) {
                var model = WORKSHOP.model.get(placed);
                var state = WORKSHOP.state.get(placed);
                for (var group : (List<?>)WORKSHOP.groups.get(model)) {
                    if (!key.equals(WORKSHOP.id.invoke(group))) continue;
                    for (var leaf : (Collection<?>)WORKSHOP.doors.invoke(group))
                        bank.add((double)WORKSHOP.progress.invoke(state,leaf,(double)level.getGameTime()));
                    return;
                }
            }
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            // Missing feedback must never be interpreted as "closed".
        }
        bank.missing = true;
    }
}
