package com.shanhaii.omiyadashpanels.crew;

import dev.ryanhcode.sable.companion.math.Pose3dc;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.IntSupplier;

/** Seat and standing place claims live on the physical car, even when the driving end changes. */
final class CarPassengers {
    private record Gate(Platform platform, Platform.Cell landing, Vec3 sill, Vec3 door, Direction outward, int lane, int width) {
        double depth(Vec3 point) {
            return door.subtract(point).dot(Vec3.atLowerCornerOf(outward.getNormal()));
        }

        boolean matches(Gate other) {
            return landing==other.landing && door.equals(other.door);
        }
    }
    private static final class Rider {
        final int id;
        int place;
        Vec3 at;
        float yaw, sit;
        Gate gate;
        boolean leaving, crossing;
        Direction film;
        final UUID boarded;
        final Deque<Vec3> path = new ArrayDeque<>();
        final Deque<Vec3> returnPath = new ArrayDeque<>();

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
    private final Map<Vec3,Long> admitUntil = new HashMap<>();
    private final BlockPos anchor;
    private Direction facing;
    private final CrowdPlan.Cabin car;
    private final List<ModelSeats.Place> layout;
    private CabinWalk walk;
    private record Journey(Vec3 door, int place) {}
    private final Map<Journey,List<Vec3>> paths = new HashMap<>();
    private int pathBudget;
    private long retryPaths;
    private final int limit;

    boolean matches(CrowdPlan.Cabin layout) { return car.equals(layout); }

    CarPassengers(Level level, CrowdPlan.Coach state, int initial, int limit, IntSupplier ids) {
        anchor = state.anchor();
        car = state.layout();
        layout = car.places();
        facing = car.facing()==null ? state.forward() : car.facing();
        this.limit = Math.min(limit,layout.size());
        walk = car.marked() ? new CabinWalk(level,anchor,car.floor()) : null;
        // A late observer sees the current load once. Later changes happen through doors.
        for (int i=0; i<layout.size() && riders.size()<Math.min(initial,this.limit); i++) {
            if (state.occupied().get(i)) continue;
            var r = new Rider(ids.getAsInt(),i,null);
            finish(r);
            riders.put(r.id,r);
        }
    }

    void update(Level level, Pose3dc pose, CrowdPlan.Coach state, Collection<Platform> platforms, long now) {
        lastSeen = now;
        pathBudget = 8;
        if (walk != null && now >= retryPaths) {
            // A freshly streamed car can receive its traffic plan before the Workshop floor.
            paths.values().removeIf(List::isEmpty);
            if (!walk.unchanged()) {
                paths.clear();
                walk = new CabinWalk(level,anchor,car.floor());
            }
            retryPaths = now + 100;
        }
        var forward = state.forward();
        facing = car.facing()==null ? forward : car.facing();
        var stop = state.call();
        reserve(state.occupied());
        var gates = new ArrayList<Gate>();
        if (stop==null || stop.remaining()>=0 || stop.openings()==0) {
            if (stop!=null) {
                for (var platform:platforms) {
                    if (!platform.station.equals(stop.station())) continue;
                    if (stop.remaining()>=0) approach(level,pose,platform,forward,stop);
                    else platform.berthed(stop.action());
                }
            }
            advance(pose,gates,0);
            return;
        }
        if (!stop.action().equals(action)) {
            if (action!=null) advance(pose,List.of(),0);
            action = stop.action();
            admitUntil.clear();
        }
        double seconds = stop.seconds();
        if (stop.terminal()) seconds = Double.POSITIVE_INFINITY;
        if (!(seconds>0)) {
            advance(pose,List.of(),0);
            return;
        }
        for (var platform : platforms) {
            if (platform.station.equals(stop.station())) gates(pose,platform,stop,level,gates);
        }
        advance(pose,gates,seconds);
        if (gates.isEmpty()) return;
        boolean terminal=stop.terminal();
        var outbound=new ArrayList<Rider>();
        for (var r:riders.values()) {
            if (r.gate!=null || action.equals(r.boarded)) continue;
            outbound.add(r);
        }
        // Reserve alternate lanes for outgoing traffic. A full or terminating car can use every lane.
        boolean allExits=terminal || riders.size()>=limit || taken.nextClearBit(0)>=layout.size();
        for (var gate : gates) {
            var platform=gate.platform;
            if (terminal) platform.berthed(action);
            else platform.boardingAt(action,seconds,gate.landing);
            var call=platform.split(action);
            if (busy(gate)) continue;
            // Once a walker has accepted the invitation, allow the walk to finish, even on
            // a deep platform. Only the initial search for a passenger has a time limit.
            var incoming=gate.landing.destination;
            boolean alternate=gate.width==1 && (incoming!=null && incoming.headingToDoor
                    || admitUntil.getOrDefault(gate.door,Long.MIN_VALUE)>now);
            boolean exitLane=gate.lane*2<gate.width || !platform.hasCandidate(action);
            if (!outbound.isEmpty() && (allExits || !alternate && exitLane)) {
                Rider nearest=null;
                double distance=Double.POSITIVE_INFINITY;
                for (var candidate:outbound) {
                    if (!terminal && !call.wantsExit(candidate.id,platform.plan.alighting())) continue;
                    if (candidate.at.distanceToSqr(gate.sill)>=distance*distance) continue;
                    double walk=length(candidate.place,gate);
                    if (walk<distance && seconds>=walk/platform.plan.speedFor(candidate.id)+1) {
                        nearest=candidate;
                        distance=walk;
                    }
                }
                if (nearest!=null) {
                    if (platform.makeRoom(gate.landing)) {
                        begin(nearest,gate,true);
                        outbound.remove(nearest);
                    }
                    continue;
                }
            }
            int place=terminal || riders.size()>=limit || call.board()==0 ? -1 : available(gate);
            if (place<0) continue;
            double time=seconds-.4;
            int end = -1;
            Direction aim = null;
            if ((state.front() || state.rear()) && gate.platform.hasPhotographers()) {
                double best = 0;
                var axis = Vec3.atLowerCornerOf(forward.getNormal());
                double entrance = gate.door.subtract(.5,0,.5).dot(axis);
                for (int i=taken.nextClearBit(0);i<layout.size();i=taken.nextClearBit(i+1)) {
                    var mark = layout.get(i);
                    if (!mark.standing()) continue;
                    double at = mark.point().subtract(.5,0,.5).dot(axis);
                    if (Math.abs(at)<=best || !(at>0 ? state.front() : state.rear())) continue;
                    // A single car has two eligible ends. Do not send two queues through one another.
                    if (state.front() && state.rear() && at*entrance<0) continue;
                    if (walk!=null && route(i,gate).isEmpty()) continue;
                    best=Math.abs(at);
                    aim=at>0 ? forward : forward.getOpposite();
                    end=i;
                }
            }
            // A boarding deadline covers the threshold. The rest of the walk can continue after departure.
            double crossing=gate.sill.distanceTo(gate.door)+.4;
            if (time<=0) continue;
            var w = platform.invite(action,gate.landing,time,crossing,end<0 ? Double.POSITIVE_INFINITY : crossing);
            if (w==null) {
                if (alternate && !platform.hasCandidate(action)) admitUntil.remove(gate.door);
                continue;
            }
            if (riders.containsKey(w.id)) continue;
            admitUntil.remove(gate.door);
            w.release();
            gate.platform.people.remove(w);
            if (w.boardForPhoto) place=end;
            var r = new Rider(w.id,place,action);
            if (w.boardForPhoto) r.film=aim;
            taken.set(place);
            riders.put(r.id,r);
            begin(r,gate,false);
        }
    }

    private void reserve(BitSet occupied) {
        taken.clear();
        taken.or(occupied);
        // Keep other passengers in their current seats when a player takes one.
        for (var r : riders.values()) taken.set(r.place);
        for (var r : riders.values()) {
            if (occupied.get(r.place)) {
                int replacement = taken.nextClearBit(0);
                if (replacement>=layout.size()) { r.place = -1; continue; }
                r.place = replacement;
                r.film = null;
                finish(r);
            }
            taken.set(r.place);
        }
        riders.values().removeIf(r -> r.place<0);
    }

    private void approach(Level level, Pose3dc pose, Platform platform, Direction forward, CrowdPlan.Call call) {
        var origin=Vec3.atLowerCornerOf(anchor).relative(forward,call.remaining());
        for (int i=0; i<car.doors().size(); i++) {
            if ((call.openings() & (1L<<i))==0) continue;
            var opening=car.doors().get(i);
            var vector=pose.transformNormal(Vec3.atLowerCornerOf(opening.outward().getNormal()));
            for (var lane:opening.lanes()) {
                var edge=pose.transformPosition(origin.add(lane)).add(vector);
                platform.stage(level,call.action(),edge,vector);
            }
        }
    }

    private void gates(Pose3dc pose, Platform platform,
                       CrowdPlan.Call call, Level level, List<Gate> result) {
        var origin=Vec3.atLowerCornerOf(anchor);
        var used=new HashSet<Platform.Cell>();
        for (int i=0; i<car.doors().size(); i++) {
            if ((call.openings() & (1L<<i))==0) continue;
            var opening=car.doors().get(i);
            for (int j=0;j<opening.lanes().size();j++) {
                var door=opening.lanes().get(j);
                double depth=opening.lanes().size()==1 ? 1 : (j%2==0 ? .85 : 1.35);
                Vec3 outside=door.relative(opening.outward(),depth);
                var world=pose.transformPosition(origin.add(outside));
                var threshold=pose.transformPosition(origin.add(door));
                var outward=world.subtract(threshold).normalize();
                boolean diagonal=Math.abs(outward.x*outward.z)>.01;
                Platform.Cell reserved=null;
                if (diagonal) for (var rider:riders.values()) {
                    if (rider.gate!=null && (rider.crossing || rider.leaving)
                            && rider.gate.platform==platform && rider.gate.door.equals(door)) {
                        reserved=rider.gate.landing;
                        break;
                    }
                }
                var landing=platform.landing(level,world,used,threshold,diagonal ? outward : null,reserved);
                if (landing==null || result.stream().anyMatch(g->g.door.equals(door))) continue;
                var local=pose.transformPositionInverse(landing.feet).subtract(origin);
                used.add(landing);
                result.add(new Gate(platform,landing,local,door,opening.outward(),j,opening.lanes().size()));
            }
        }
    }

    private boolean busy(Gate g) {
        for (var r : riders.values()) {
            if (r.gate!=null && (r.crossing || r.leaving) && r.gate.matches(g)) return true;
        }
        return false;
    }

    private int available(Gate gate) {
        double best = Double.MAX_VALUE;
        int selected = -1;
        for (int i=taken.nextClearBit(0); i<layout.size(); i=taken.nextClearBit(i+1)) {
            if (layout.get(i).standing() && selected>=0 && !layout.get(selected).standing()) break;
            double distance = gate.sill.distanceToSqr(layout.get(i).point());
            if (distance<best && (walk==null || !route(i,gate).isEmpty())) {
                best=distance;
                selected=i;
            }
        }
        return selected;
    }

    private double length(int place,Gate gate) {
        Vec3 previous = gate.sill;
        double length = 0;
        var route=route(place,gate);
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

    private List<Vec3> route(int index,Gate gate) {
        var place = layout.get(index);
        Vec3 end = place.point();
        Vec3 entry = gate.door;
        if (!car.aisle().isEmpty()) {
            var path = new ArrayList<Vec3>();
            path.add(gate.sill);
            path.add(entry);
            // Riders already waiting just inside this door need not double back to the
            // centre aisle. CabinWalk still validates the short route against the floor.
            if (walk==null || !place.standing() || entry.distanceToSqr(end)>1.5*1.5) {
                int from = nearest(car.aisle(),entry);
                int to = nearest(car.aisle(),place.entrance());
                for (int i=from; ; i+=Integer.signum(to-from)) {
                    path.add(car.aisle().get(i));
                    if (i==to) break;
                }
            }
            path.add(place.entrance());
            if (walk!=null) {
                var key = new Journey(gate.door,index);
                var inside = paths.get(key);
                if (inside == null) {
                    if (pathBudget == 0) return List.of();
                    pathBudget--;
                    inside = walk.route(path.subList(1,path.size()));
                    paths.put(key,inside);
                }
                if (inside.isEmpty()) return List.of();
                path.subList(1,path.size()).clear();
                path.addAll(inside);
            }
            if (!end.equals(path.getLast())) path.add(end);
            return path;
        }
        var center = new Vec3(.5,1.54,.5);
        var axis = Vec3.atLowerCornerOf(facing.getNormal());
        var aisle = center.relative(facing,end.subtract(center).dot(axis));
        var door = center.relative(facing,entry.subtract(center).dot(axis));
        return List.of(gate.sill,entry,door.lerp(gate.sill,.12),door.lerp(aisle,.13),
                aisle.lerp(door,.09),aisle.lerp(end,.29),end);
    }

    private void begin(Rider r, Gate g, boolean leaving) {
        r.leaving = leaving;
        r.crossing = !leaving;
        r.gate = g;
        r.path.clear();
        var path = route(r.place,g);
        r.returnPath.clear();
        r.path.addAll(leaving ? path.reversed() : path);
        if (leaving) {
            r.returnPath.addFirst(r.at);
        } else {
            r.at = r.path.removeFirst();
        }
    }

    private void finish(Rider r) {
        r.path.clear();
        r.returnPath.clear();
        r.gate = null;
        r.crossing=false;
        var place = layout.get(r.place);
        r.at = place.point();
        var look = r.film!=null ? r.film : facing;
        r.yaw = place.standing() ? (float)Math.atan2(look.getStepX(),look.getStepZ()) : place.yaw();
        r.sit = place.standing() ? 0 : 1;
        r.leaving = false;
    }

    private void advance(Pose3dc pose,List<Gate> gates,double seconds) {
        for (var it=riders.values().iterator(); it.hasNext();) {
            var r=it.next();
            var g=r.gate;
            if (g==null) continue;
            if (r.crossing || r.leaving) {
                if (gates.stream().noneMatch(g::matches)) {
                    if (g.depth(r.at) < 0) {
                        // Already outside. Continue from the projected feet, including a cancelled boarding.
                        Vec3 world = pose.transformPosition(Vec3.atLowerCornerOf(anchor).add(r.at));
                        g.platform.fromDoor(r.id,g.landing,world,r.leaving);
                        taken.clear(r.place);
                        it.remove();
                    } else if (!r.leaving) {
                        r.crossing = false;
                    } else {
                        // The door closed while still on board. Retrace the aisle to the reserved seat.
                        r.leaving = r.crossing = false;
                        r.path.clear();
                        r.path.addAll(r.returnPath);
                        r.returnPath.clear();
                    }
                    continue;
                }
            }
            if (r.leaving && r.sit>0) { r.sit=Math.max(0,r.sit-.4f); continue; }
            if (r.path.isEmpty()) {
                if (r.leaving) {
                    g.platform.exit(r.id,g.landing);
                    if (g.width==1) admitUntil.put(g.door,lastSeen+36);
                    taken.clear(r.place);
                    it.remove();
                } else if (layout.get(r.place).standing()) finish(r);
                else {
                    r.yaw=layout.get(r.place).yaw();
                    r.sit=Math.min(1,r.sit+.4f);
                    if (r.sit>=1) finish(r);
                }
                continue;
            }
            double speed=g.platform.plan.speedFor(r.id);
            if (r.crossing && !r.leaving)
                speed=Platform.pace(speed,r.at.distanceTo(g.door)+.4,seconds-.4);
            walk(r,speed*Crowd.STEP/20);
        }
    }

    private void walk(Rider rider,double remaining) {
        while (!rider.path.isEmpty() && remaining>1e-6) {
            Vec3 target = rider.path.getFirst();
            Vec3 delta = target.subtract(rider.at);
            double distance = delta.length();
            Vec3 next = distance<=remaining ? target : rider.at.add(delta.scale(remaining/distance));
            if (distance>1e-6) rider.yaw = (float)Math.atan2(delta.x,delta.z);
            rider.at = next;
            var threshold=rider.gate.door;
            // Both directions occupy the threshold as soon as the front of the body
            // reaches it. The outgoing rider keeps the slot until on the platform.
            if (rider.crossing!=rider.leaving) {
                double depth=rider.gate.depth(next);
                if (rider.leaving) rider.crossing=depth<=.30 && next.distanceToSqr(threshold)<.6*.6;
                else if (depth>=.30) rider.crossing=false;
            }
            if (distance>remaining) return;
            rider.path.removeFirst();
            if (rider.leaving) rider.returnPath.addFirst(target);
            remaining -= distance;
        }
    }

    void append(List<CrowdFrame.Person> output) {
        for (var r : riders.values()) {
            boolean filming = r.film!=null && r.gate==null && r.sit==0;
            output.add(new CrowdFrame.Person(r.id,anchor,r.at,r.yaw,r.sit,true,r.gate==null,
                    filming ? CrowdFrame.Person.FILM : CrowdFrame.Person.NORMAL));
        }
    }
}
