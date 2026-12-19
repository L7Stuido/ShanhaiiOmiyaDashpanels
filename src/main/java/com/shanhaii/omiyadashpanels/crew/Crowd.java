package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/** Server tick owner. No entities, chunk tickets or passenger AI tasks. */
final class Crowd {
    static final int STEP = 4;
    final CabinCache cabins = new CabinCache();
    private record Car(UUID body, BlockPos anchor) {}
    private record Group(Vec3 center,List<CrowdFrame.Person> people,List<CrowdFrame.Visual> visuals) {}
    private record VisualKey(BlockPos anchor, boolean riding) {}
    private final Map<Car,CarPassengers> cars = new HashMap<>();
    private final List<Group> visible = new ArrayList<>();
    private final Set<UUID> watching = new HashSet<>();
    private final Map<UUID,Map<VisualKey,Long>> layouts = new HashMap<>();
    private final List<PlatformPhotography> targets = new ArrayList<>();
    private final List<Platform> active = new ArrayList<>();
    private final List<Platform> remote = new ArrayList<>();
    private boolean configured;
    boolean managed;

    void start(ServerLevel level) {
        if (level.getGameTime()%STEP!=0) return;
        var book = PlatformPlan.Book.get(level);
        managed = book.managed;
        var platforms = book.platforms;
        configured = !platforms.isEmpty();
        visible.clear();
        targets.clear();
        active.clear();
        remote.clear();
        if (!configured) {
            cars.clear();
            return;
        }
        int hour=TrafficSchedule.hour(RailwayOperations.get(level.getServer()).seconds());
        var schedule=book.schedule;
        var sums=new HashMap<UUID,Integer>();
        for (var p:platforms.values()) {
            if (schedule.totals.containsKey(p.station))
                sums.merge(p.station,schedule.weight(p,hour),Integer::sum);
        }
        for (var platform : platforms.values()) {
            int total=schedule.totals.getOrDefault(platform.station,TrafficSchedule.INHERIT).get(hour);
            double rate=TrafficSchedule.share(total,schedule.weight(platform,hour),sums.getOrDefault(platform.station,0));
            platform.timetable(schedule,hour);
            if (level.isLoaded(platform.origin) && nearby(level,platform.origin.getCenter())) {
                platform.tick(level,rate);
                active.add(platform);
            } else {
                platform.background(level.getGameTime(),rate);
                remote.add(platform);
            }
        }
    }

    private static boolean nearby(ServerLevel level,Vec3 center) {
        for (var player:level.players()) if (player.distanceToSqr(center)<192*192) return true;
        return false;
    }

    boolean observing(ServerLevel level) {
        return level.getGameTime()%STEP==0 && !active.isEmpty();
    }

    void observe(ServerSubLevel body, BlockPos anchor, Direction axis) {
        if (active.isEmpty() || axis==null) return;
        var direction = new org.joml.Vector3d(axis.getStepX(),0,axis.getStepZ());
        body.logicalPose().transformNormal(direction);
        double length = Math.hypot(direction.x,direction.z);
        if (length<.01) return;
        var center = body.logicalPose().transformPosition(anchor.getCenter());
        targets.add(new PlatformPhotography(center,direction.x/length,direction.z/length));
    }

    void train(ServerLevel level, List<CrewConsist.Car> models, Boarding stop, RailwayOperations.Run run, ManualStop manual) {
        long now = level.getGameTime();
        if (!configured || now%STEP!=0) return;
        boolean stage = stop==null && manual==null && Boarding.approaching(run);
        var action = stage ? run.actionId() : null;
        // During opening, retain the approach queue until a real crossing can be offered.
        if (stop==null && !run.paused && run.doorsClosingAt==null && !run.platformObstruction
                && (manual!=null && manual.opening || run.doorsOpenedAt!=null)) {
            var step = manual==null ? run.route.steps().get(run.step) : manual.step;
            var opening = manual==null ? run.actionId() : manual.action;
            for (var platform:active) if (platform.station.equals(step.stationId())) platform.berthed(opening);
        }
        CrewConsist.Car front = null, rear = null;
        if (stop!=null && !models.isEmpty()) {
            var first = models.getFirst();
            var axis = new org.joml.Vector3d(first.travel().getStepX(),0,first.travel().getStepZ());
            first.body().logicalPose().transformNormal(axis);
            double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
            for (var entry : models) {
                if (entry.model().places.isEmpty() || entry.model().doors.isEmpty() || entry.body().isRemoved()) continue;
                var center = entry.center();
                double distance = axis.dot(center.x,center.y,center.z);
                if (distance<min) { min=distance; rear=entry; }
                if (distance>max) { max=distance; front=entry; }
            }
        }
        for (var entry : models) {
            var car = entry.model();
            if (!entry.body().isRemoved()) observe(entry.body(),car.anchor(),entry.travel());
            if (car.places.isEmpty() || car.doors.isEmpty() || entry.body().isRemoved()) continue;
            var body = entry.body();
            var key = new Car(body.getUniqueId(),car.anchor());
            var manifest = cars.computeIfAbsent(key,k -> new CarPassengers());
            if (stage) manifest.approach(level,body,car,active,entry.travel(),run.route.steps().get(run.step),
                    action,Math.max(0,run.remaining));
            manifest.update(level,body,car,stop,active,entry.travel(),now,entry==front,entry==rear);
            if (stop!=null && !remote.isEmpty())
                manifest.remoteStop(body,car,stop,remote,active,entry.travel(),now);
            if (!nearby(level,entry.center())) continue;
            var group = new ArrayList<CrowdFrame.Person>();
            manifest.append(group);
            var visual=manifest.visual(CrowdFrame.groupId(car.anchor(),true),car,now);
            if (!group.isEmpty() || visual!=null)
                visible.add(new Group(body.logicalPose().transformPosition(car.anchor().getCenter()),group,
                        visual==null ? List.of() : List.of(visual)));
        }
    }

    void send(ServerLevel level) {
        long now = level.getGameTime();
        if (now%STEP!=0 || !configured && watching.isEmpty()) return;
        cars.values().removeIf(car -> car.stale(now));
        for (var platform : active) {
            platform.photography(level,targets);
            platform.assignDoors(level);
            var origin = Vec3.atLowerCornerOf(platform.origin);
            var people = new ArrayList<CrowdFrame.Person>();
            platform.snapshot(now,people);
            var visual = platform.visual(CrowdFrame.groupId(platform.origin,false),now);
            if (!people.isEmpty() || visual != null)
                visible.add(new Group(origin,people,visual == null ? List.of() : List.of(visual)));
        }
        watching.removeIf(id -> level.getPlayerByUUID(id)==null);
        layouts.keySet().removeIf(id -> level.getPlayerByUUID(id) == null);
        for (var p : level.players()) {
            if (!p.connection.hasChannel(CrowdFrame.TYPE)) continue;
            var people = new ArrayList<CrowdFrame.Person>();
            var known = layouts.computeIfAbsent(p.getUUID(), ignored -> new HashMap<>());
            var seen = new HashSet<VisualKey>();
            var wireVisuals = new ArrayList<CrowdFrame.Visual>();
            int remainingSlots = CrowdFrame.SLOT_BUDGET;
            for (var group : visible) {
                if (p.distanceToSqr(group.center) >= 192 * 192) continue;
                if (people.size() + group.people.size() <= 4096) people.addAll(group.people);
                for (var visual : group.visuals) {
                    if (wireVisuals.size() >= 4096) break;
                    var key = new VisualKey(visual.anchor(), visual.riding());
                    Long previous = known.get(key);
                    // Stagger refreshes so a clock reset or a dropped client frame can self-heal.
                    boolean refresh = Math.floorMod(now / STEP + visual.id(), 50) == 0;
                    if (previous != null && previous == visual.seed() && !refresh) {
                        wireVisuals.add(visual.withoutSlots());
                    } else {
                        // A new layout that does not fit is retried on the next snapshot.
                        if (visual.slots().size() > remainingSlots) continue;
                        remainingSlots -= visual.slots().size();
                        known.put(key, visual.seed());
                        wireVisuals.add(visual);
                    }
                    seen.add(key);
                }
            }
            known.keySet().removeIf(key -> !seen.contains(key));
            if (people.isEmpty() && wireVisuals.isEmpty() && !watching.remove(p.getUUID())) continue;
            if (!people.isEmpty() || !wireVisuals.isEmpty()) watching.add(p.getUUID());
            PacketDistributor.sendToPlayer(p,new CrowdFrame(now,people,wireVisuals));
        }
    }
}
