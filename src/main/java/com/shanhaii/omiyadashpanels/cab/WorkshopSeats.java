package com.shanhaii.omiyadashpanels.cab;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.lang.reflect.Method;

/** Optional Train Lighting API. A model can have many seats sharing one parent. */
final class WorkshopSeats {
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

    static BlockPos occupiedCab(ServerPlayer player) {
        if (API == null) return null;
        try {
            return API.occupiedCab.invoke(null, player) instanceof BlockPos parent ? parent.immutable() : null;
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
    }
}
