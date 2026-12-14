package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import com.shanhaii.omiyadashpanels.operations.RailxPlatformDoors;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Seat claims live on the physical car, even when the driving end changes. */
final class CarPassengers {
    private record Gate(Platform platform, Platform.Cell landing, Vec3 sill, boolean front, int side) {}
    private static final class Rider {
        final int id;
        int seat;
        Vec3 at;
        float yaw, sit;
        Gate gate;
        boolean leaving;
        final UUID boarded;
        final Deque<Vec3> path = new ArrayDeque<>();

        Rider(int id, int seat, UUID action) {
            this.id = id;
            this.seat = seat;
            this.boarded = action;
        }
    }

    private final Map<Integer,Rider> riders = new LinkedHashMap<>();
    private final BitSet taken = new BitSet();
    private UUID action;
    private long lastSeen;
    private BlockPos anchor;

    boolean stale(long now) { return now-lastSeen>60; }

    void update(ServerLevel level, ServerSubLevel body, ModelSeats car, RailwayOperations.Run run,
                Collection<Platform> platforms, Direction forward, long now) {
        lastSeen = now;
        anchor = car.anchor();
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
                int direction = car.forward == forward ? 1 : -1;
                if (step.doorSide()!=RailwayOperations.DoorSide.RIGHT)
                    gates(body,car,platform,direction,level,now,gates);
                if (step.doorSide()!=RailwayOperations.DoorSide.LEFT)
                    gates(body,car,platform,-direction,level,now,gates);
            }
        }
        advance(car,gates);
        if (seconds<6 || gates.isEmpty()) return;
        boolean unloading = false;
        for (var r : riders.values()) {
            if (r.boarded.equals(action)) continue;
            if (r.leaving) { unloading = true; continue; }
            Gate g = closest(car,r,gates);
            if (Math.floorMod(r.id ^ action.hashCode(),100)>=g.platform.plan.alighting()
                    && step.action()!=RailwayOperations.Action.TERMINATE) continue;
            unloading = true;
            if (busy(g) || !enoughTime(car,r.seat,g,seconds,r.id)) continue;
            if (!g.platform.makeRoom(level,g.landing)) continue;
            begin(car,r,g,true);
        }
        if (unloading || step.action()==RailwayOperations.Action.TERMINATE) return;
        for (var gate : gates) {
            if (!gate.platform.serves(run) || busy(gate)) continue;
            int seat = available(car,gate);
            if (seat<0) continue;
            var w = gate.platform.invite(level,gate.landing);
            if (w==null || !enoughTime(car,seat,gate,seconds,w.id)) continue;
            w.release();
            gate.platform.people.remove(w);
            var r = new Rider(w.id,seat,action);
            taken.set(seat);
            riders.put(r.id,r);
            begin(car,r,gate,false);
        }
    }

    private void reserve(ServerLevel level,ModelSeats car) {
        taken.clear();
        for (var player : level.players()) {
            var mount = player.getVehicle();
            if (mount==null) continue;
            int seat = mount.getPersistentData().getInt("OmiyaSeatIndex")-1;
            if (seat>=0 && seat<car.seats.size() &&
                    mount.position().distanceToSqr(Vec3.atLowerCornerOf(anchor).add(car.seats.get(seat)))<.04) taken.set(seat);
        }
        // Keep other passengers in their current seats when a player takes one.
        var occupied = (BitSet)taken.clone();
        for (var r : riders.values()) taken.set(r.seat);
        for (var r : riders.values()) {
            if (occupied.get(r.seat)) {
                int replacement = taken.nextClearBit(0);
                if (replacement>=car.seats.size()) { r.seat = -1; continue; }
                r.seat = replacement;
                finish(r,car);
            }
            taken.set(r.seat);
        }
        riders.values().removeIf(r -> r.seat<0);
    }

    private void gates(ServerSubLevel body, ModelSeats car, Platform platform, int side,
                       ServerLevel level, long now, List<Gate> result) {
        for (boolean front : new boolean[]{false,true}) {
            if (!car.open(side,front,now)) continue;
            Vec3 sill = new Vec3(.5,1.54,.5).relative(car.forward,front ? 8.453125 : -7.546875)
                    .relative(car.forward.getCounterClockWise(),side*3);
            Vec3 world = body.logicalPose().transformPosition(Vec3.atLowerCornerOf(anchor).add(sill));
            var landing = platform.landing(level,world);
            if (landing!=null) {
                Vec3 local = body.logicalPose().transformPositionInverse(landing.feet).subtract(Vec3.atLowerCornerOf(anchor));
                result.add(new Gate(platform,landing,local,front,side));
            }
        }
    }

    private boolean busy(Gate g) {
        for (var r : riders.values()) {
            if (r.gate!=null && r.gate.front==g.front) return true;
        }
        return false;
    }

    private static Gate closest(ModelSeats car, Rider r, List<Gate> gates) {
        return Collections.min(gates,Comparator.comparingDouble(g -> g.sill.distanceToSqr(car.seats.get(r.seat))));
    }

    private int available(ModelSeats car, Gate gate) {
        double best = Double.MAX_VALUE;
        int selected = -1;
        for (int i=taken.nextClearBit(0); i<car.seats.size(); i=taken.nextClearBit(i+1)) {
            double distance = gate.sill.distanceToSqr(car.seats.get(i));
            if (distance<best) { best = distance; selected = i; }
        }
        return selected;
    }

    private static boolean enoughTime(ModelSeats car,int seat,Gate gate,double seconds,int id) {
        var delta = car.seats.get(seat).subtract(gate.sill);
        double length = Math.abs(delta.x)+Math.abs(delta.z)+2.6;
        return seconds > 6.5+length/gate.platform.plan.speedFor(id);
    }

    private static Vec3 cushion(ModelSeats car,int seat) {
        return car.seats.get(seat).add(0,-.506875,0);
    }

    private void begin(ModelSeats car, Rider r, Gate g, boolean leaving) {
        var seat = cushion(car,r.seat);
        var center = new Vec3(.5,1.54,.5);
        var aisle = center.relative(car.forward,seat.subtract(center).dot(Vec3.atLowerCornerOf(car.forward.getNormal())));
        var door = center.relative(car.forward,g.front ? 8.453125 : -7.546875);
        r.leaving = leaving;
        r.gate = g;
        r.at = leaving ? seat : g.sill;
        // Stay on the door centerline through the sill. Cut the two inside turns in the vestibule and row.
        Vec3 cutIn = door.lerp(g.sill,.12);
        Vec3 cutOut = aisle.lerp(seat,.29);
        var route = List.of(g.sill,cutIn,door.lerp(aisle,.13),aisle.lerp(door,.09),cutOut,seat);
        r.path.addAll(leaving ? route.reversed() : route);
        r.path.removeFirst();
    }

    private static void finish(Rider r,ModelSeats car) {
        r.path.clear();
        r.gate = null;
        r.at = cushion(car,r.seat);
        r.yaw = (float)Math.atan2(car.forward.getStepX(),car.forward.getStepZ());
        r.sit = 1;
        r.leaving = false;
    }

    private void advance(ModelSeats car, List<Gate> gates) {
        for (var it=riders.values().iterator(); it.hasNext();) {
            var r = it.next();
            var g = r.gate;
            if (g==null) continue;
            if (gates.stream().noneMatch(door -> door.landing==g.landing && door.side==g.side && door.front==g.front)) {
                if (!r.leaving && r.path.size()==5 && g.landing.occupant==null) {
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
                } else {
                    r.yaw = (float)Math.atan2(car.forward.getStepX(),car.forward.getStepZ());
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
