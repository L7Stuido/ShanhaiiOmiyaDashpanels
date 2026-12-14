package com.shanhaii.omiyadashpanels.crew;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

/** Optional Workshop 0.3.37 integration. Seat and door data remain owned by the model. */
final class ModelSeats {
    private static final String PACKAGE = "jp.omiyalab.trainlighting.vehicle.";
    private static final Class<?> MODEL = modelClass();

    private static Class<?> modelClass() {
        try {
            return Class.forName(PACKAGE+"PlacedDoors",false,ModelSeats.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError absent) {
            return null;
        }
    }

    private final BlockPos anchor;
    private final Object state;
    private final Method progress;
    private final Map<Integer,String> doors;
    final List<Vec3> seats;
    final Direction forward;

    private ModelSeats(BlockPos pos, Object vehicle, Map<Integer,String> doors, Direction forward, List<Vec3> seats) throws ReflectiveOperationException {
        anchor = pos.immutable();
        state = MODEL.getField("state").get(vehicle);
        progress = state.getClass().getMethod("progress", String.class, double.class);
        this.doors = doors;
        this.seats = seats;
        this.forward = forward;
    }

    BlockPos anchor() { return anchor; }

    BlockPos cabSeat() {
        return anchor.above(3).relative(forward,10).relative(forward.getCounterClockWise());
    }

    boolean open(int side, boolean front, long now) {
        String id = doors.get(side*(front ? 2 : 1));
        if (id == null) return false;
        try {
            return (double)progress.invoke(state, id, (double)now) >= .995;
        } catch (ReflectiveOperationException failure) {
            return false;
        }
    }

    static ModelSeats find(ServerLevel level, ServerSubLevel body, Direction forward) {
        if (MODEL == null || body.getPlot() == null) return null;
        try {
            var positions = Class.forName(PACKAGE+"VehicleSeats").getMethod("positions",ServerLevel.class,BlockPos.class);
            var at = MODEL.getMethod("at",net.minecraft.world.level.BlockGetter.class,BlockPos.class);
            for (var holder : body.getPlot().getLoadedChunks()) {
                for (var be : holder.getChunk().getBlockEntities().values()) {
                    if (!be.getClass().getName().endsWith(".SkinnableBlockEntity")) continue;
                    var pos = be.getBlockPos();
                    var vehicle = at.invoke(null,level,pos);
                    if (vehicle == null || MODEL.getField("owner").get(vehicle) != be) continue;
                    var seats = (List<?>)positions.invoke(null,level,pos);
                    if (seats.size()!=52 || !(seats.get(1) instanceof Vec3 seat)) continue;
                    var relative = seat.subtract(Vec3.atLowerCornerOf(pos));
                    var expected = new Vec3(.5,2.046875,.5).relative(forward,-4.296875).relative(forward.getCounterClockWise(),.7578125);
                    // 189 ASAMA TN. Avoid assigning this layout to another car with the same seat count.
                    if (relative.distanceToSqr(expected) > .001) continue;
                    var model = MODEL.getField("model").get(vehicle);
                    var groups = (Map<?,?>)model.getClass().getField("groupNames").get(model);
                    var doors = new java.util.HashMap<Integer,String>();
                    for (var group : groups.entrySet()) {
                        String key = group.getKey().toString();
                        if (!key.startsWith("door-")) continue;
                        int index = switch (String.valueOf(group.getValue())) {
                            case "左后乘客门" -> 1;
                            case "右后乘客门" -> -1;
                            case "左前乘客门" -> 2;
                            case "右前乘客门" -> -2;
                            default -> 0;
                        };
                        if (index!=0) doors.put(index,key.substring(5));
                    }
                    if (!doors.isEmpty() && seats.stream().allMatch(Vec3.class::isInstance)) {
                        var points = seats.stream().map(v -> ((Vec3)v).subtract(Vec3.atLowerCornerOf(pos))).toList();
                        return new ModelSeats(pos,vehicle,doors,forward,points);
                    }
                }
            }
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            return null;
        }
        return null;
    }
}
