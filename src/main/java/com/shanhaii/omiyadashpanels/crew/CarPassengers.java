package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import com.shanhaii.omiyadashpanels.operations.RailxPlatformDoors;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Seat and standing place claims live on the physical car, even when the driving end changes. */
final class CarPassengers {
    private record Gate(Platform platform, Platform.Cell landing, Vec3 sill, ModelSeats.Door door) {}
    private static final class Rider {
        final int id;
        int place;
        Vec3 at;
        float yaw, sit;
        Gate gate;
        boolean leaving;
        final UUID boarded;
        final Deque<Vec3> path = new ArrayDeque<>();

        Rider(int id, int place, UUID action) {
            this.id = id;
            this.place = place;
            this.boarded = action;
        }
    }

    private final Map<Integer,Rider> riders = new LinkedHashMap<>();
    private final BitSet taken = new BitSet();
    private UUID action;
    private long lastSeen;
    private BlockPos anchor;
    private List<ModelSeats.Place> layout = List.of();
    private Direction facing;

    boolean stale(long now) { return now-lastSeen>60; }

    void update(ServerLevel level, ServerSubLevel body, ModelSeats car, RailwayOperations.Run run,
                Collection<Platform> platforms, Direction forward, long now) {
        lastSeen = now;
        anchor = car.anchor();
        facing = car.forward==null ? forward : car.forward;
        if (!layout.equals(car.places)) {
            for (var r : riders.values()) {
                r.place = car.places.indexOf(layout.get(r.place));
                if (r.place>=0) finish(r,car);
            }
            riders.values().removeIf(r -> r.place<0);
            layout = car.places;
        }
        var step = run.route.steps().get(run.step);
        var current = run.actionId();
        if (!current.equals(action)) {
            action = current;
            for (var r : riders.values()) finish(r,car);
        }
        reserve(level,car);
        var gates = new ArrayList<Gate>();
        double seconds = 0;
        if (step.doorSide()!=RailwayOperations.DoorSide.NONE && run.doorsOpenedAt!=null && run.doorsClosingAt==null && !run.paused && !run.platformObstruction
                && Math.abs(run.lastSpeed)<.1 && RailxPlatformDoors.fullyOpen(level,run)) {
            var ops = RailwayOperations.get(level.getServer());
            seconds = (run.earliestDeparture()-ops.seconds())/Math.max(.001,ops.clockRate());
            for (var platform : platforms) {
                if (!platform.station.equals(step.stationId())) continue;
                gates(body,car,platform,forward,step.doorSide(),level,now,gates);
            }
        }
        advance(car,gates);
        if (seconds<=6.5 || gates.isEmpty()) return;
        boolean unloading = false;
        for (var r : riders.values()) {
            if (r.boarded.equals(action)) continue;
            if (r.leaving) { unloading = true; continue; }
            Gate g = closest(car,r,gates);
            if (Math.floorMod(r.id ^ action.hashCode(),100)>=g.platform.plan.alighting()
                    && step.action()!=RailwayOperations.Action.TERMINATE) continue;
            unloading = true;
            if (busy(g) || seconds<=6.5+length(car,r.place,g)/g.platform.plan.speedFor(r.id)) continue;
            if (!g.platform.makeRoom(level,g.landing)) continue;
            begin(car,r,g,true);
        }
        if (unloading || step.action()==RailwayOperations.Action.TERMINATE) return;
        for (var gate : gates) {
            if (busy(gate)) continue;
            int place = available(gate,car);
            if (place<0) continue;
            double time = seconds-6.5;
            var w = gate.platform.invite(gate.landing,time,length(car,place,gate));
            if (w==null) continue;
            w.release();
            gate.platform.people.remove(w);
            var r = new Rider(w.id,place,action);
            taken.set(place);
            riders.put(r.id,r);
            begin(car,r,gate,false);
        }
    }

    private void reserve(ServerLevel level,ModelSeats car) {
        taken.clear();
        for (var player : level.players()) {
            var mount = player.getVehicle();
            if (mount==null) continue;
            if (mount.getPersistentData().getInt("OmiyaSeatIndex")<=0) continue;
            var position=mount.position().subtract(Vec3.atLowerCornerOf(anchor));
            for (int i=0;i<layout.size();i++) {
                int seat=layout.get(i).seat();
                if (seat>=0 && position.distanceToSqr(car.seats.get(seat))<.04) taken.set(i);
            }
        }
        // Keep other passengers in their current seats when a player takes one.
        var occupied = (BitSet)taken.clone();
        for (var r : riders.values()) taken.set(r.place);
        for (var r : riders.values()) {
            if (occupied.get(r.place)) {
                int replacement = taken.nextClearBit(0);
                if (replacement>=layout.size()) { r.place = -1; continue; }
                r.place = replacement;
                finish(r,car);
            }
            taken.set(r.place);
        }
        riders.values().removeIf(r -> r.place<0);
    }

    private void gates(ServerSubLevel body, ModelSeats car, Platform platform, Direction forward,
                       RailwayOperations.DoorSide side, ServerLevel level, long now, List<Gate> result) {
        var origin = Vec3.atLowerCornerOf(anchor);
        var left = forward.getCounterClockWise();
        for (var door : car.doors) {
            if (!car.open(door,now)) continue;
            Vec3 point = door.point();
            double offset = point.subtract(.5,0,.5).dot(Vec3.atLowerCornerOf(left.getNormal()));
            if (Math.abs(offset)<.1 || offset<0 && side==RailwayOperations.DoorSide.LEFT
                    || offset>0 && side==RailwayOperations.DoorSide.RIGHT) continue;
            Vec3 outside = point.relative(left,Math.signum(offset));
            var world = body.logicalPose().transformPosition(origin.add(outside));
            var landing = platform.landing(level,world);
            if (landing==null) continue;
            var local = body.logicalPose().transformPositionInverse(landing.feet).subtract(origin);
            result.add(new Gate(platform,landing,local,door));
        }
    }

    private boolean busy(Gate g) {
        for (var r : riders.values()) {
            if (r.gate!=null && r.gate.door.equals(g.door)) return true;
        }
        return false;
    }

    private static Gate closest(ModelSeats car, Rider r, List<Gate> gates) {
        return Collections.min(gates,Comparator.comparingDouble(g -> length(car,r.place,g)));
    }

    private int available(Gate gate,ModelSeats car) {
        double best = Double.MAX_VALUE;
        int selected = -1;
        for (int i=taken.nextClearBit(0); i<layout.size(); i=taken.nextClearBit(i+1)) {
            if (layout.get(i).standing() && selected>=0 && !layout.get(selected).standing()) break;
            double distance = gate.sill.distanceToSqr(layout.get(i).point());
            if (distance<best && (car.walk==null || !route(car,i,gate).isEmpty())) {
                best=distance;
                selected=i;
            }
        }
        return selected;
    }

    private static double length(ModelSeats car,int place,Gate gate) {
        Vec3 previous = gate.sill;
        double length = 0;
        var route=route(car,place,gate);
        if (route.isEmpty()) return Double.POSITIVE_INFINITY;
        for (var point : route) {
            length += previous.distanceTo(point);
            previous = point;
        }
        return length;
    }

    private static int nearest(List<Vec3> aisle,Vec3 target) {
        int index = 0;
        for (int i=1; i<aisle.size(); i++) {
            if (target.distanceToSqr(aisle.get(i))<target.distanceToSqr(aisle.get(index))) index = i;
        }
        return index;
    }

    private static List<Vec3> route(ModelSeats car,int index,Gate gate) {
        var place = car.places.get(index);
        Vec3 end = place.point();
        Vec3 entry = gate.door.point();
        if (car.plan!=null) {
            var path = new ArrayList<Vec3>();
            path.add(gate.sill);
            path.add(entry);
            int from = nearest(car.aisle,entry);
            int to = nearest(car.aisle,place.entrance());
            for (int i=from; ; i+=Integer.signum(to-from)) {
                path.add(car.aisle.get(i));
                if (i==to) break;
            }
            path.add(place.entrance());
            if (car.walk!=null) {
                var inside=car.path(gate.door,index,path.subList(1,path.size()));
                if (inside.isEmpty()) return List.of();
                path.subList(1,path.size()).clear();
                path.addAll(inside);
            }
            if (!place.standing()) path.add(end);
            return path;
        }
        var center = new Vec3(.5,1.54,.5);
        var axis = Vec3.atLowerCornerOf(car.forward.getNormal());
        var aisle = center.relative(car.forward,end.subtract(center).dot(axis));
        var door = center.relative(car.forward,entry.subtract(center).dot(axis));
        return List.of(gate.sill,entry,door.lerp(gate.sill,.12),door.lerp(aisle,.13),
                aisle.lerp(door,.09),aisle.lerp(end,.29),end);
    }

    private void begin(ModelSeats car, Rider r, Gate g, boolean leaving) {
        r.leaving = leaving;
        r.gate = g;
        var path = route(car,r.place,g);
        r.path.addAll(leaving ? path.reversed() : path);
        r.at = r.path.removeFirst();
    }

    private void finish(Rider r,ModelSeats car) {
        r.path.clear();
        r.gate = null;
        var place = car.places.get(r.place);
        r.at = place.point();
        r.yaw = (float)Math.atan2(facing.getStepX(),facing.getStepZ());
        r.sit = place.standing() ? 0 : 1;
        r.leaving = false;
    }

    private void advance(ModelSeats car, List<Gate> gates) {
        for (var it=riders.values().iterator(); it.hasNext();) {
            var r = it.next();
            var g = r.gate;
            if (g==null) continue;
            if (gates.stream().noneMatch(door -> door.landing==g.landing && door.door.equals(g.door))) {
                if (!r.leaving && g.door.point().equals(r.path.peekFirst()) && g.landing.occupant==null) {
                    g.platform.people.add(new Platform.Walker(r.id,g.landing,false));
                    it.remove();
                } else finish(r,car);
                continue;
            }
            if (r.leaving && r.sit>0) { r.sit = Math.max(0,r.sit-.4f); continue; }
            if (r.path.isEmpty()) {
                if (r.leaving) {
                    if (g.landing.occupant==null) {
                        g.platform.exit(r.id,g.landing);
                        it.remove();
                    }
                } else if (layout.get(r.place).standing()) {
                    finish(r,car);
                } else {
                    r.yaw = (float)Math.atan2(facing.getStepX(),facing.getStepZ());
                    r.sit = Math.min(1,r.sit+.4f);
                    if (r.sit>=1) finish(r,car);
                }
                continue;
            }
            walk(r,g.platform.plan.speedFor(r.id)*Crowd.STEP/20);
        }
    }

    private void walk(Rider rider,double remaining) {
        while (!rider.path.isEmpty() && remaining>1e-6) {
            Vec3 target = rider.path.getFirst();
            Vec3 delta = target.subtract(rider.at);
            double distance = delta.length();
            Vec3 next = distance<=remaining ? target : rider.at.add(delta.scale(remaining/distance));
            for (var other : riders.values()) {
                if (other!=rider && other.gate!=null && other.at.distanceToSqr(next)<.36) return;
            }
            rider.yaw = (float)Math.atan2(delta.x,delta.z);
            rider.at = next;
            if (distance>remaining) return;
            rider.path.removeFirst();
            remaining -= distance;
        }
    }

    void append(List<CrowdFrame.Person> output) {
        for (var r : riders.values()) output.add(new CrowdFrame.Person(r.id,anchor,r.at,r.yaw,r.sit,true));
    }
}
