package com.shanhaii.omiyadashpanels.crew;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.*;

/** Workshop 0.3.37 owns door motion and the numbered cushion positions. */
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

    record Door(String id, Vec3 point) {}
    record Place(int seat, Vec3 point, Vec3 entrance) {
        boolean standing() { return seat<0; }
    }

    private final BlockPos anchor;
    private final Object state;
    private final Method progress;
    final List<Door> doors = new ArrayList<>();
    final List<Place> places = new ArrayList<>();
    final List<Vec3> seats;
    final List<Vec3> aisle;
    final Direction forward;
    final CabinPlan plan;

    private ModelSeats(ServerLevel level, BlockEntity owner, CabinPlan plan) throws ReflectiveOperationException {
        anchor = owner.getBlockPos().immutable();
        this.plan = plan;
        Object vehicle = MODEL.getMethod("at",BlockGetter.class,BlockPos.class).invoke(null,level,anchor);
        if (vehicle==null || MODEL.getField("owner").get(vehicle)!=owner)
            throw new IllegalArgumentException("请点选带客门的工坊车体");
        state = MODEL.getField("state").get(vehicle);
        progress = state.getClass().getMethod("progress", String.class, double.class);
        Object model = MODEL.getField("model").get(vehicle);
        var positions = Class.forName(PACKAGE+"VehicleSeats").getMethod("positions",ServerLevel.class,BlockPos.class);
        var points = (List<?>)positions.invoke(null,level,anchor);
        seats = points.stream().map(v -> ((Vec3)v).subtract(Vec3.atLowerCornerOf(anchor))).toList();
        forward = tnDirection();
        if (plan==null) {
            aisle = List.of();
            if (forward!=null) defaults(model);
        } else {
            aisle = plan.aisle().stream().map(plan::at).toList();
            matchDoors(owner,model);
            matchPlaces();
        }
    }

    private Direction tnDirection() {
        if (seats.size()!=52) return null;
        for (var dir : Direction.Plane.HORIZONTAL) {
            var expected = new Vec3(.5,2.046875,.5).relative(dir,-4.296875)
                    .relative(dir.getCounterClockWise(),.7578125);
            if (seats.get(1).distanceToSqr(expected)<.001) return dir;
        }
        return null;
    }

    private void defaults(Object model) throws ReflectiveOperationException {
        var groups = (Map<?,?>)model.getClass().getField("groupNames").get(model);
        var center = new Vec3(.5,1.54,.5);
        for (var entry : groups.entrySet()) {
            String key = entry.getKey().toString();
            String name = entry.getValue().toString();
            if (!key.startsWith("door-") || !name.matches("[左右][前后]乘客门")) continue;
            Vec3 door = center.relative(forward,name.contains("前") ? 8.453125 : -7.546875)
                    .relative(forward.getCounterClockWise(),name.startsWith("左") ? 2 : -2);
            doors.add(new Door(key.substring(5),door));
        }
        for (int i=0; i<seats.size(); i++) {
            var at = seats.get(i).add(0,-.506875,0);
            places.add(new Place(i,at,at));
        }
        for (double z : new double[]{-6.75,7.65}) {
            for (int side : new int[]{-1,1}) {
                var point = center.relative(forward,z).relative(forward.getCounterClockWise(),side*.85);
                places.add(new Place(-1,point,point));
            }
        }
    }

    private void matchDoors(BlockEntity owner,Object model) throws ReflectiveOperationException {
        var rotation = owner.getClass().getMethod("getRotations",BlockState.class).invoke(null,owner.getBlockState());
        var bounds = model.getClass().getMethod("leafBounds",String.class,double.class,boolean.class,rotation.getClass());
        var specs = (Map<?,?>)model.getClass().getField("doors").get(model);
        var closed = new LinkedHashMap<String,AABB>();
        for (Object id : specs.keySet()) {
            var boxes = (List<?>)bounds.invoke(model,id,0d,false,rotation);
            for (Object box : boxes) closed.merge(id.toString(),((AABB)box).move(.5,.5,.5),AABB::minmax);
        }
        for (var mark : plan.doors()) {
            var at = plan.at(mark);
            String best = null;
            double nearest = 1.25*1.25;
            for (var entry : closed.entrySet()) {
                var box = entry.getValue();
                if (at.y<box.minY-.8 || at.y>box.maxY) continue;
                var center = box.getCenter();
                double d = center.subtract(at).horizontalDistanceSqr();
                if (d<nearest) {
                    best = entry.getKey();
                    nearest = d;
                }
            }
            if (best==null) throw new IllegalArgumentException("客门未匹配门扇，请核对位置、方向与高度");
            doors.add(new Door(best,at));
            closed.remove(best);
        }
    }

    private void matchPlaces() {
        var used = new BitSet();
        for (var mark : plan.seats()) {
            Vec3 entry = plan.at(mark);
            int index = -1;
            double nearest = 2.25*2.25;
            for (int i=0;i<seats.size();i++) {
                Vec3 seat = seats.get(i);
                if (used.get(i) || Math.abs(seat.y-entry.y-.5)>.65) continue;
                double d = seat.subtract(entry).horizontalDistanceSqr();
                if (d<nearest) {
                    nearest = d;
                    index = i;
                }
            }
            if (index<0) throw new IllegalArgumentException("座位入口附近没有可匹配的工坊座位");
            used.set(index);
            places.add(new Place(index,seats.get(index).add(0,-.506875,0),entry));
        }
        for (var mark : plan.stands()) {
            var at = plan.at(mark);
            if (places.stream().anyMatch(p -> p.point.distanceToSqr(at)<.36)
                    || doors.stream().anyMatch(d -> d.point.distanceToSqr(at)<.64))
                throw new IllegalArgumentException("站立点与门口或其他乘位过近");
            places.add(new Place(-1,at,at));
        }
    }

    BlockPos anchor() { return anchor; }
    BlockPos cabSeat() { return anchor.above(3).relative(forward,10).relative(forward.getCounterClockWise()); }

    boolean rearDoorOpen(int side,long now) {
        Vec3 rear = new Vec3(.5,1.54,.5).relative(forward,-7.546875).relative(forward.getCounterClockWise(),side*2);
        return doors.stream().anyMatch(d -> d.point.distanceToSqr(rear)<.25 && open(d,now));
    }

    boolean open(Door door, long now) {
        try {
            return (double)progress.invoke(state,door.id,(double)now)>=.995;
        } catch (ReflectiveOperationException failure) {
            return false;
        }
    }

    static ModelSeats configured(ServerLevel level, BlockEntity owner, CabinPlan plan) throws ReflectiveOperationException {
        if (MODEL==null) throw new IllegalArgumentException("工坊车门系统未加载");
        return new ModelSeats(level,owner,plan);
    }

    static List<ModelSeats> find(ServerLevel level,ServerSubLevel body) {
        if (MODEL==null || body.getPlot()==null) return List.of();
        var cars = new ArrayList<ModelSeats>();
        for (var holder : body.getPlot().getLoadedChunks()) {
            for (var owner : holder.getChunk().getBlockEntities().values()) {
                if (!owner.getClass().getName().endsWith(".SkinnableBlockEntity")) continue;
                try {
                    var car = new ModelSeats(level,owner,CabinPlan.read(owner));
                    if (!car.doors.isEmpty()) cars.add(car);
                } catch (ReflectiveOperationException | LinkageError | IllegalArgumentException | com.google.gson.JsonParseException ignored) {
                    // Unrelated Workshop props and incompatible layouts do not supply passenger routes.
                }
            }
        }
        return cars;
    }
}
