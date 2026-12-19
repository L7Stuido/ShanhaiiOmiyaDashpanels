package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Seat and standing place claims live on the physical car, even when the driving end changes. */
final class CarPassengers {
    private record Gate(Platform platform, Platform.Cell landing, Vec3 sill, ModelSeats.Door door, int lane, int width) {
        boolean matches(Gate other) {
            return landing==other.landing && door.point().equals(other.door.point())
                    && door.leaf().id().equals(other.door.leaf().id());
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

        Rider(int id, int place, UUID action) {
            this.id = id;
            this.place = place;
            this.boarded = action;
        }
    }

    private final Map<Integer,Rider> riders = new LinkedHashMap<>();
    private final BitSet taken = new BitSet();
    private final BitSet playerTaken = new BitSet();
    private UUID action;
    private final Map<Vec3,Long> admitUntil = new HashMap<>();
    private long lastSeen, lastRemote=Long.MIN_VALUE;
    private int laneTicks;
    private BlockPos anchor;
    private List<ModelSeats.Place> layout = List.of();
    private Direction facing;

    boolean stale(long now) { return now-lastSeen>1200; }

    void update(ServerLevel level, ServerSubLevel body, ModelSeats car, Boarding stop,
                Collection<Platform> platforms, Direction forward, long now, boolean front, boolean rear) {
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
        reserve(level,car);
        var gates = new ArrayList<Gate>();
        if (stop==null) {
            advance(car,gates,0);
            return;
        }
        var step = stop.step();
        if (!stop.action().equals(action)) {
            if (action!=null) advance(car,List.of(),0);
            action = stop.action();
            admitUntil.clear();
            laneTicks=0;
        }
        double seconds = stop.seconds();
        if (!(seconds>0) && step.action()!=RailwayOperations.Action.TERMINATE) {
            advance(car,List.of(),0);
            return;
        }
        for (var platform : platforms) {
            if (!platform.station.equals(step.stationId())) continue;
            gates(body,car,platform,forward,step.doorSide(),level,now,gates);
        }
        advance(car,gates,seconds);
        if (gates.isEmpty()) return;
        boolean terminal=step.action()==RailwayOperations.Action.TERMINATE;
        var outbound=new ArrayList<Rider>();
        for (var r:riders.values()) {
            if (r.gate!=null || r.boarded.equals(action)) continue;
            outbound.add(r);
        }
        // Reserve alternate lanes for outgoing traffic. A full or terminating car can use every lane.
        boolean allExits=terminal || taken.nextClearBit(0)>=layout.size();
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
                    || admitUntil.getOrDefault(gate.door.point(),Long.MIN_VALUE)>now);
            boolean exitLane=gate.lane*2<gate.width || !platform.hasCandidate(action);
            if (!outbound.isEmpty() && (allExits || !alternate && exitLane)) {
                Rider nearest=null;
                double distance=Double.POSITIVE_INFINITY;
                for (var candidate:outbound) {
                    if (!terminal && !call.wantsExit(candidate.id,platform.plan.alighting())) continue;
                    if (candidate.at.distanceToSqr(gate.sill)>=distance*distance) continue;
                    double walk=length(car,candidate.place,gate);
                    if (walk<distance && seconds>=walk/platform.plan.speedFor(candidate.id)+1) {
                        nearest=candidate;
                        distance=walk;
                    }
                }
                if (nearest!=null) {
                    if (platform.makeRoom(gate.landing)) {
                        begin(car,nearest,gate,true);
                        outbound.remove(nearest);
                    }
                    continue;
                }
            }
            int place=terminal || call.board()==0 ? -1 : available(gate,car);
            if (place<0) continue;
            double time=seconds-.4;
            int end = -1;
            Direction aim = null;
            if ((front || rear) && gate.platform.hasPhotographers()) {
                double best = 0;
                var axis = Vec3.atLowerCornerOf(forward.getNormal());
                double entrance = gate.door.point().subtract(.5,0,.5).dot(axis);
                for (int i=taken.nextClearBit(0);i<layout.size();i=taken.nextClearBit(i+1)) {
                    var mark = layout.get(i);
                    if (!mark.standing()) continue;
                    double at = mark.point().subtract(.5,0,.5).dot(axis);
                    if (Math.abs(at)<=best || !(at>0 ? front : rear)) continue;
                    // A single car has two eligible ends. Do not send two queues through one another.
                    if (front && rear && at*entrance<0) continue;
                    if (car.walk!=null && route(car,i,gate).isEmpty()) continue;
                    best=Math.abs(at);
                    aim=at>0 ? forward : forward.getOpposite();
                    end=i;
                }
            }
            // A boarding deadline covers the threshold. The rest of the walk can continue after departure.
            double crossing=gate.sill.distanceTo(gate.door.point())+.4;
            if (time<=0) continue;
            var w = platform.invite(action,gate.landing,time,crossing,end<0 ? Double.POSITIVE_INFINITY : crossing);
            if (w==null) {
                if (alternate && !platform.hasCandidate(action)) admitUntil.remove(gate.door.point());
                continue;
            }
            if (riders.containsKey(w.id)) continue;
            admitUntil.remove(gate.door.point());
            w.release();
            gate.platform.people.remove(w);
            if (w.boardForPhoto) place=end;
            var r = new Rider(w.id,place,action);
            if (w.boardForPhoto) r.film=aim;
            taken.set(place);
            riders.put(r.id,r);
            begin(car,r,gate,false);
        }
    }

    // Account for service only while the timetable AND the physical doors allow a crossing.
    // No credit carries over from a previous stop or accrues while the game is suspended.
    void remoteStop(ServerSubLevel body,ModelSeats car,Boarding stop,List<Platform> remote,
                    List<Platform> active,Direction forward,long now) {
        boolean terminal=stop.step().action()==RailwayOperations.Action.TERMINATE;
        if (now==lastRemote || !stop.action().equals(action) || !terminal && !(stop.seconds()>0)) return;
        lastRemote=now;
        var origin=Vec3.atLowerCornerOf(anchor);
        var side=stop.step().doorSide();
        for (var opening:car.openings(forward)) {
            var door=opening.first();
            if (!door.serves(forward,side) || !opening.open(car,now)) continue;
            var outside=door.point().relative(forward.getCounterClockWise(),door.side(forward));
            var world=body.logicalPose().transformPosition(origin.add(outside));
            Platform selected=null;
            double best=2.25;
            for (var platform:remote) {
                if (!platform.station.equals(stop.step().stationId())) continue;
                double distance=platform.distanceToLanding(world);
                if (distance<best) {
                    best=distance;
                    selected=platform;
                }
            }
            if (selected==null) continue;
            boolean visible=false;
            for (var platform:active) {
                if (platform.station.equals(selected.station) && platform.distanceToLanding(world)<2.25) {
                    visible=true;
                    break;
                }
            }
            if (visible) continue;
            // One crossing per lane per second, sharing the budget between both directions.
            laneTicks+=Crowd.STEP*opening.lanes().size();
            int count=laneTicks/20;
            laneTicks%=20;
            if (count==0) continue;
            var split=selected.split(action);
            for (var it=riders.values().iterator();it.hasNext() && count>0;) {
                var r=it.next();
                if (r.boarded.equals(action) || !terminal && !split.wantsExit(r.id,selected.plan.alighting())) continue;
                taken.clear(r.place);
                it.remove();
                count--;
            }
            if (terminal) continue;
            while (count-->0) {
                int place=taken.nextClearBit(0);
                if (place>=layout.size()) break;
                Integer id=selected.takeWaiting(action,riders.keySet());
                if (id==null) break;
                var rider=new Rider(id,place,action);
                finish(rider,car);
                taken.set(place);
                riders.put(id,rider);
            }
        }
    }

    private void reserve(ServerLevel level,ModelSeats car) {
        taken.clear();
        playerTaken.clear();
        for (var player : level.players()) {
            var mount = player.getVehicle();
            if (mount==null) continue;
            if (mount.getPersistentData().getInt("OmiyaSeatIndex")<=0) continue;
            var position=mount.position().subtract(Vec3.atLowerCornerOf(anchor));
            for (int i=0;i<layout.size();i++) {
                int seat=layout.get(i).seat();
                if (seat>=0 && position.distanceToSqr(car.seats.get(seat))<.04) {
                    taken.set(i);
                    playerTaken.set(i);
                }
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
                r.film = null;
                finish(r,car);
            }
            taken.set(r.place);
        }
        riders.values().removeIf(r -> r.place<0);
    }

    void approach(ServerLevel level, ServerSubLevel body, ModelSeats car, Collection<Platform> platforms,
                  Direction forward, RailwayOperations.Step step, UUID action, double remaining) {
        var origin=Vec3.atLowerCornerOf(car.anchor());
        var pose=body.logicalPose();
        for (var platform:platforms) {
            if (!platform.station.equals(step.stationId())) continue;
            for (var opening:car.openings(forward)) {
                var door=opening.first();
                if (!door.serves(forward,step.doorSide())) continue;
                var outward=forward.getCounterClockWise();
                var vector=pose.transformNormal(Vec3.atLowerCornerOf(outward.getNormal()).scale(door.side(forward)));
                var aligned=origin.relative(forward,remaining);
                for (var lane:opening.lanes()) {
                    var edge=pose.transformPosition(aligned.add(lane.point())).add(vector);
                    platform.stage(level,action,edge,vector);
                }
            }
        }
    }

    private void gates(ServerSubLevel body, ModelSeats car, Platform platform, Direction forward,
                       RailwayOperations.DoorSide side, ServerLevel level, long now, List<Gate> result) {
        var origin=Vec3.atLowerCornerOf(anchor);
        var used=new HashSet<Platform.Cell>();
        for (var opening:car.openings(forward)) {
            if (!opening.first().serves(forward,side) || !opening.open(car,now)) continue;
            for (int j=0;j<opening.lanes().size();j++) {
                var door=opening.lanes().get(j);
                double depth=opening.lanes().size()==1 ? 1 : (j%2==0 ? .85 : 1.35);
                Vec3 outside=door.point().relative(forward.getCounterClockWise(),door.side(forward)*depth);
                var world=body.logicalPose().transformPosition(origin.add(outside));
                var threshold=body.logicalPose().transformPosition(origin.add(door.point()));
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
                var local=body.logicalPose().transformPositionInverse(landing.feet).subtract(origin);
                used.add(landing);
                result.add(new Gate(platform,landing,local,door,j,opening.lanes().size()));
            }
        }
    }

    private boolean busy(Gate g) {
        for (var r : riders.values()) {
            if (r.gate!=null && (r.crossing || r.leaving) && r.gate.matches(g)) return true;
        }
        return false;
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
            // Riders already waiting just inside this door need not double back to the
            // centre aisle. CabinWalk still validates the short route against the floor.
            if (car.walk==null || !place.standing() || entry.distanceToSqr(end)>1.5*1.5) {
                int from = nearest(car.aisle,entry);
                int to = nearest(car.aisle,place.entrance());
                for (int i=from; ; i+=Integer.signum(to-from)) {
                    path.add(car.aisle.get(i));
                    if (i==to) break;
                }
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
        r.crossing = !leaving;
        r.gate = g;
        r.path.clear();
        var path = route(car,r.place,g);
        r.path.addAll(leaving ? path.reversed() : path);
        r.at = r.path.removeFirst();
    }

    private void finish(Rider r,ModelSeats car) {
        r.path.clear();
        r.gate = null;
        r.crossing=false;
        var place = car.places.get(r.place);
        r.at = place.point();
        var look = r.film!=null ? r.film : facing;
        r.yaw = place.standing() ? (float)Math.atan2(look.getStepX(),look.getStepZ()) : place.yaw();
        r.sit = place.standing() ? 0 : 1;
        r.leaving = false;
    }

    private void advance(ModelSeats car, List<Gate> gates,double seconds) {
        for (var it=riders.values().iterator(); it.hasNext();) {
            var r=it.next();
            var g=r.gate;
            if (g==null) continue;
            if (r.crossing || r.leaving) {
                if (gates.stream().noneMatch(g::matches)) {
                    if (!r.leaving) {
                        g.platform.returnWalker(r.id,g.landing);
                        taken.clear(r.place);
                        it.remove();
                    } else finish(r,car);
                    continue;
                }
            }
            if (r.leaving && r.sit>0) { r.sit=Math.max(0,r.sit-.4f); continue; }
            if (r.path.isEmpty()) {
                if (r.leaving) {
                    g.platform.exit(r.id,g.landing);
                    if (g.width==1) admitUntil.put(g.door.point(),lastSeen+36);
                    taken.clear(r.place);
                    it.remove();
                } else if (layout.get(r.place).standing()) finish(r,car);
                else {
                    r.yaw=layout.get(r.place).yaw();
                    r.sit=Math.min(1,r.sit+.4f);
                    if (r.sit>=1) finish(r,car);
                }
                continue;
            }
            double speed=g.platform.plan.speedFor(r.id);
            if (r.crossing && !r.leaving)
                speed=Platform.pace(speed,r.at.distanceTo(g.door.point())+.4,seconds-.4);
            walk(r,speed*Crowd.STEP/20);
        }
    }

    private void walk(Rider rider,double remaining) {
        while (!rider.path.isEmpty() && remaining>1e-6) {
            Vec3 target = rider.path.getFirst();
            Vec3 delta = target.subtract(rider.at);
            double distance = delta.length();
            Vec3 next = distance<=remaining ? target : rider.at.add(delta.scale(remaining/distance));
            rider.yaw = (float)Math.atan2(delta.x,delta.z);
            rider.at = next;
            var threshold=rider.gate.door.point();
            // Both directions occupy the threshold as soon as the front of the body
            // reaches it. The outgoing rider keeps the slot until on the platform.
            if (rider.crossing!=rider.leaving) {
                var inward=facing.getClockWise();
                double depth=next.subtract(threshold).dot(Vec3.atLowerCornerOf(inward.getNormal()))
                        * rider.gate.door.side(facing);
                if (rider.leaving) rider.crossing=depth<=.30 && next.distanceToSqr(threshold)<.6*.6;
                else if (depth>=.30) rider.crossing=false;
            }
            if (distance>remaining) return;
            rider.path.removeFirst();
            remaining -= distance;
        }
    }

    void append(List<CrowdFrame.Person> output) {
        for (var r : riders.values()) {
            if (r.film!=null && r.gate==null && r.sit==0)
                output.add(new CrowdFrame.Person(r.id,anchor,r.at,r.yaw,r.sit,true,true,CrowdFrame.Person.FILM));
            else if (r.gate!=null)
                output.add(new CrowdFrame.Person(r.id,anchor,r.at,r.yaw,r.sit,true,false,CrowdFrame.Person.NORMAL));
        }
    }

    CrowdFrame.Visual visual(int id,ModelSeats car,long now) {
        int count=0,seated=0;
        Vec3 min=new Vec3(Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY);
        Vec3 max=new Vec3(Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY);
        var slots=new ArrayList<CrowdFrame.Slot>();
        for (int i=0;i<layout.size();i++) {
            if (playerTaken.get(i)) continue;
            var place=layout.get(i);
            slots.add(new CrowdFrame.Slot(place.point(),place.yaw(),!place.standing()));
        }
        for (var r:riders.values()) {
            if (r.film!=null) continue;
            if (r.gate!=null) continue;
            count++;
            if (r.gate==null && r.sit>=.95) seated++;
            var point=r.at;
            min=new Vec3(Math.min(min.x,point.x),Math.min(min.y,point.y),Math.min(min.z,point.z));
            max=new Vec3(Math.max(max.x,point.x),Math.max(max.y,point.y),Math.max(max.z,point.z));
        }
        if (count==0) return null;
        int doorMask=0;
        for (int i=0;i<car.doors.size();i++) if (car.open(car.doors.get(i),now)) doorMask|=1<<Math.min(i,30);
        long seed=anchor.asLong()*0xC2B2AE3D27D4EB4FL;
        for (var slot:slots) seed=seed*31+slot.point().hashCode();
        return new CrowdFrame.Visual(id,anchor,min,max,count,seated,true,seed,slots,doorMask);
    }
}
