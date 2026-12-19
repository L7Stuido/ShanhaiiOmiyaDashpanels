package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.omiyadashpanels.operations.RailwayOperations.DoorSide;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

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

    record Door(WorkshopCar.Leaf leaf, Vec3 point) {
        int side(Direction forward) {
            var left = forward.getCounterClockWise();
            double offset = (point.x-.5)*left.getStepX() + (point.z-.5)*left.getStepZ();
            return Math.abs(offset)<.1 ? 0 : (offset>0 ? 1 : -1);
        }
        boolean serves(Direction forward, DoorSide requested) {
            int side = side(forward);
            return side!=0 && (requested==DoorSide.BOTH || requested==(side>0 ? DoorSide.LEFT : DoorSide.RIGHT));
        }
    }
    record Place(int seat, Vec3 point, Vec3 entrance, float yaw) {
        boolean standing() { return seat<0; }
    }

    static float seatYaw(Integer degrees, Vec3 cushion, Vec3 entrance, boolean alongZ) {
        // The player mesh faces +Z. JOML rotates +Z towards +X, opposite to Minecraft yaw.
        if (degrees!=null) return (float)Math.toRadians(-degrees);
        double x=entrance.x-cushion.x, z=entrance.z-cushion.z;
        if (x*x+z*z < 1.0/256) {
            x=alongZ ? Math.copySign(1,.5-cushion.x) : 0;
            z=alongZ ? 0 : Math.copySign(1,.5-cushion.z);
        }
        return (float)Math.atan2(x,z);
    }

    private final BlockPos anchor;
    final CabinWalk walk;
    private record Journey(Door door,int place) {}
    private final Map<Journey,List<Vec3>> paths=new HashMap<>();

    List<Vec3> path(Door door,int place,List<Vec3> waypoints) {
        return paths.computeIfAbsent(new Journey(door,place),key->walk.route(waypoints));
    }
    final List<Door> doors = new ArrayList<>();
    private List<DoorLanes> openings;
    private Direction.Axis laneAxis;

    List<DoorLanes> openings(Direction travel) {
        if (laneAxis!=travel.getAxis()) {
            laneAxis=travel.getAxis();
            openings=DoorLanes.layout(doors,travel);
        }
        return openings;
    }
    final List<Place> places = new ArrayList<>();
    final List<Vec3> seats;
    final List<Vec3> aisle;
    final Direction forward;
    final CabinPlan plan;
    final Uniforms uniforms;
    final CabinDuty cab;

    private ModelSeats(ServerLevel level, BlockEntity owner, CabinPlan plan) throws ReflectiveOperationException {
        anchor = owner.getBlockPos().immutable();
        uniforms = plan==null ? null : plan.uniforms();
        cab = plan==null ? null : plan.cab();
        if (plan!=null && plan.defaultRoute()) plan = null;
        this.plan = plan;
        var geometry=new WorkshopCar(level,owner);
        seats=geometry.seats;
        forward=cab==null ? tnDirection() : cab.facing();
        if (plan==null) {
            walk=null;
            aisle=List.of();
            if (forward!=null && cab==null) defaults(geometry);
        } else {
            walk=geometry.marked ? new CabinWalk(level,anchor,plan.floor()) : null;
            aisle=plan.aisle().stream().map(plan::at).toList();
            matchDoors(geometry);
            matchPlaces(geometry.alongZ);
            if (cab!=null) places.removeIf(place -> !place.standing() && isCabSeat(seats.get(place.seat)));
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

    private void defaults(WorkshopCar geometry) {
        var center = new Vec3(.5,1.54,.5);
        for (var leaf : geometry.leaves) {
            String name=leaf.name();
            if (!name.matches("[左右][前后]乘客门")) continue;
            Vec3 door = center.relative(forward,name.contains("前") ? 8.453125 : -7.546875)
                    .relative(forward.getCounterClockWise(),name.startsWith("左") ? 2 : -2);
            doors.add(new Door(leaf,door));
        }
        for (int i=0; i<seats.size(); i++) {
            var at = seats.get(i).add(0,-.506875,0);
            places.add(new Place(i,at,at,seatYaw(null,at,at,geometry.alongZ)));
        }
        for (double z : new double[]{-6.75,7.65}) {
            for (int side : new int[]{-1,1}) {
                var point = center.relative(forward,z).relative(forward.getCounterClockWise(),side*.85);
                places.add(new Place(-1,point,point,0));
            }
        }
    }

    private void matchDoors(WorkshopCar geometry) {
        var closed=new ArrayList<>(geometry.leaves);
        for (var mark : plan.doors()) {
            var at = plan.at(mark);
            WorkshopCar.Leaf best = null;
            double nearest = 1.25*1.25;
            for (var entry : closed) {
                var box = entry.bounds();
                if (at.y<box.minY-.8 || at.y>box.maxY) continue;
                var center = box.getCenter();
                double d = center.subtract(at).horizontalDistanceSqr();
                if (d<nearest) {
                    best = entry;
                    nearest = d;
                }
            }
            if (best==null) throw new IllegalArgumentException("客门未匹配门扇，请核对位置、方向与高度");
            doors.add(new Door(best,at));
            closed.remove(best);
        }
    }

    private void matchPlaces(boolean alongZ) {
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
            Vec3 cushion=seats.get(index);
            places.add(new Place(index,cushion.add(0,-.506875,0),entry,seatYaw(mark.yaw(),cushion,entry,alongZ)));
        }
        for (var mark : plan.stands()) {
            var at = plan.at(mark);
            if (places.stream().anyMatch(p -> p.point.distanceToSqr(at)<.36)
                    || doors.stream().anyMatch(d -> d.point.distanceToSqr(at)<.64))
                throw new IllegalArgumentException("站立点与门口或其他乘位过近");
            if (walk!=null && !walk.clear(at))
                throw new IllegalArgumentException("站立点缺少实体地面或净空，请检查高度");
            places.add(new Place(-1,at,at,0));
        }
    }

    BlockPos anchor() { return anchor; }
    private boolean isCabSeat(Vec3 cushion) {
        return cab.seat().local().distanceToSqr(cushion)<.16;
    }

    boolean occupied(BlockPos boundSeat, net.minecraft.world.entity.Entity mount) {
        if (cab==null)
            return anchor.above(3).relative(forward,10).relative(forward.getCounterClockWise()).equals(boundSeat);
        if (anchor.equals(boundSeat)) return true;
        Vec3 origin = Vec3.atLowerCornerOf(anchor);
        if (boundSeat!=null) {
            var cushion = origin.add(cab.seat().local());
            if (BlockPos.containing(cushion).equals(boundSeat) ||
                    BlockPos.containing(cushion.add(0,-.01,0)).equals(boundSeat)) return true;
        }
        return mount.getPersistentData().getInt("OmiyaSeatIndex")>0 && isCabSeat(mount.position().subtract(origin));
    }


    boolean rearDoorOpen(int side,long now) {
        Vec3 rear = new Vec3(.5,1.54,.5).relative(forward,-7.546875).relative(forward.getCounterClockWise(),side*2);
        return doors.stream().anyMatch(d -> d.point.distanceToSqr(rear)<.25 && open(d,now));
    }

    boolean open(Door door, long now) {
        return door.leaf.open(now);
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
                    if (owner.getClass().getMethod("getParent").invoke(owner)!=owner) continue;
                    var car = new ModelSeats(level,owner,CabinPlan.read(owner));
                    if (car.cab!=null || !car.doors.isEmpty()) cars.add(car);
                } catch (ReflectiveOperationException | LinkageError | IllegalArgumentException | com.google.gson.JsonParseException ignored) {
                    // Unrelated Workshop props and incompatible layouts do not supply passenger routes.
                }
            }
        }
        return cars;
    }
}
