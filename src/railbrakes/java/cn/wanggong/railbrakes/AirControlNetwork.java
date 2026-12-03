package cn.wanggong.railbrakes;

import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import cn.wanggong.railbrakes.blockentity.AirControlBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;

/** Maps dedicated control modules to the air node on the same Sable physical body. */
public final class AirControlNetwork {
    private static final Object LOCK = new Object();
    private static final Set<AirControlBlockEntity> CONTROLLERS =
            Collections.newSetFromMap(new IdentityHashMap<>());

    private AirControlNetwork() { }

    public static void register(final AirControlBlockEntity controller) {
        synchronized (LOCK) {
            if (CONTROLLERS.contains(controller)) return;
            CONTROLLERS.removeIf(old -> old != controller && old.getLevel() == controller.getLevel() && old.getBlockPos().equals(controller.getBlockPos()));
            CONTROLLERS.add(controller);
        }
    }

    public static void unregister(final AirControlBlockEntity controller) {
        synchronized (LOCK) {
            CONTROLLERS.remove(controller);
        }
    }

    private static List<AirControlBlockEntity> snapshot() {
        synchronized (LOCK) {
            return List.copyOf(CONTROLLERS);
        }
    }

    public static OptionalInt signalFor(final AirBrakeBlockEntity node, final ControlChannel channel) {
        if (node.getLevel() == null) return OptionalInt.empty();
        int result = 0;
        boolean found = false;
        for (final AirControlBlockEntity controller : snapshot()) {
            if (controller.isRemoved() || controller.getLevel() == null || controller.channel() != channel) continue;
            if (!samePhysicalBody(node, controller)) continue;
            found = true;
            result = Math.max(result, controller.inputSignal());
        }
        return found ? OptionalInt.of(result) : OptionalInt.empty();
    }

    public static boolean isCutOut(final AirBrakeBlockEntity node, final ControlChannel channel) {
        if (node.getLevel() == null) return false;
        for (final AirControlBlockEntity controller : snapshot()) {
            if (controller.isRemoved() || controller.getLevel() == null || controller.channel() != channel) continue;
            if (samePhysicalBody(node, controller) && controller.isSingleValveCutOut()) return true;
        }
        return false;
    }

    private static boolean samePhysicalBody(final AirBrakeBlockEntity node, final AirControlBlockEntity controller) {
        if (node.getLevel().isClientSide() != controller.getLevel().isClientSide()) return false;
        final SubLevel nodeBody = Sable.HELPER.getContaining(node.getLevel(), node.getBlockPos());
        final SubLevel controllerBody = Sable.HELPER.getContaining(controller.getLevel(), controller.getBlockPos());
        if (nodeBody != null || controllerBody != null) {
            return nodeBody != null && controllerBody != null && nodeBody.getUniqueId().equals(controllerBody.getUniqueId());
        }
        return node.getLevel() == controller.getLevel();
    }

    public enum ControlChannel { AUTO, INDEPENDENT, ROLE, COMPRESSOR, CUT_IN, EMERGENCY }
}
