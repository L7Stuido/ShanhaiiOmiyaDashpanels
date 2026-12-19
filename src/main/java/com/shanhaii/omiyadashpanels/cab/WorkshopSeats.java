package com.shanhaii.omiyadashpanels.cab;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.lang.reflect.Method;

/** Optional Train Lighting API. A model can have many seats sharing one parent. */
public final class WorkshopSeats {
    private record Api(Method driverSeat, Method occupiedCab) {}
    private static final Api API = findApi();

    private WorkshopSeats() {}

    private static Api findApi() {
        try {
            Class<?> seats = Class.forName("jp.omiyalab.trainlighting.vehicle.VehicleSeats",
                    false, WorkshopSeats.class.getClassLoader());
            return new Api(seats.getMethod("driverSeat", ServerLevel.class, BlockPos.class),
                    seats.getMethod("occupiedCab", ServerPlayer.class));
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
    }

    static boolean isDriverSeat(ServerLevel level, BlockPos pos) {
        if (API == null) return false;
        try {
            return API.driverSeat.invoke(null, level, pos) instanceof Integer index && index > 0;
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return false;
        }
    }

    /** Return the exact local cushion top, never the driver or an estimated fallback. */
    public static net.minecraft.world.phys.Vec3 assistantSeat(ServerLevel level, BlockPos anchor, int index) {
        if (API==null || index<=0 || !level.hasChunkAt(anchor)) return null;
        try {
            if (!(API.driverSeat.invoke(null,level,anchor) instanceof Integer driver) || driver<=0 || index==driver) return null;
            var positions=API.driverSeat.getDeclaringClass().getMethod("positions",ServerLevel.class,BlockPos.class);
            if (!(positions.invoke(null,level,anchor) instanceof java.util.List<?> list) || index>list.size()) return null;
            if (!(list.get(index-1) instanceof net.minecraft.world.phys.Vec3 point)) return null;
            if (!Double.isFinite(point.lengthSqr()) || !level.isLoaded(BlockPos.containing(point))) return null;
            return point.subtract(net.minecraft.world.phys.Vec3.atLowerCornerOf(anchor));
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
    }

    static BlockPos occupiedCab(ServerPlayer player) {
        if (API == null) return null;
        try {
            return API.occupiedCab.invoke(null, player) instanceof BlockPos parent ? parent.immutable() : null;
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
    }
}
