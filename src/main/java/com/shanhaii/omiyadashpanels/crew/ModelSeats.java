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
    private final String right, left;
    final Direction forward;

    private ModelSeats(BlockPos pos, Object doors, String right, String left, Direction forward) throws ReflectiveOperationException {
        anchor = pos.immutable();
        state = MODEL.getField("state").get(doors);
        progress = state.getClass().getMethod("progress", String.class, double.class);
        this.left = left.substring("door-".length());
        this.right = right.substring("door-".length());
        this.forward = forward;
    }

    BlockPos anchor() { return anchor; }

    BlockPos cabSeat() {
        return anchor.above(3).relative(forward,10).relative(forward.getCounterClockWise());
    }

    boolean open(int side, long now) {
        try {
            return (double)progress.invoke(state, side > 0 ? left : right, (double)now) >= .995;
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
                    String left = null, right = null;
                    for (var group : groups.entrySet()) {
                        if ("左后乘客门".equals(group.getValue())) left = group.getKey().toString();
                        if ("右后乘客门".equals(group.getValue())) right = group.getKey().toString();
                    }
                    if (left != null && left.startsWith("door-") && right != null && right.startsWith("door-"))
                        return new ModelSeats(pos,vehicle,right,left,forward);
                }
            }
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            return null;
        }
        return null;
    }
}
