package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/** Server tick owner. No entities, chunk tickets or passenger AI tasks. */
final class Crowd {
    static final int STEP = 4;
    private static final boolean TIERED = Boolean.getBoolean("omiya.local.tieredCrowd");
    private static final int NEAR_SQUARED = 192 * 192;
    final CabinCache cabins = new CabinCache();
    private record Car(UUID body, BlockPos anchor) {}
    private record Visible(Vec3 center, CrowdPlan.Coach car) {}
    private record Key(BlockPos anchor, UUID body) {}
    private final Map<Car,PassengerLoad> cars = new HashMap<>();
    List<CrewService.Manifest> manifests(Set<UUID> ids) {
        var result = new ArrayList<CrewService.Manifest>();
        cars.forEach((key, load) -> {
            if (ids.contains(key.body()) && load.count() != 0)
                result.add(new CrewService.Manifest(key.body(), key.anchor().asLong(), load.manifest()));
        });
        return List.copyOf(result);
    }

    void restore(List<CrewService.Manifest> saved, long tick) {
        for (var entry : saved)
            cars.put(new Car(entry.body(), BlockPos.of(entry.anchor())), PassengerLoad.resume(entry.seats(), tick));
    }

    private final List<Visible> visible = new ArrayList<>();
    private final Set<UUID> watching = new HashSet<>();
    private final Map<UUID,Map<Key,Object>> layouts = new HashMap<>();
    // A reconnect or respawn can reuse a UUID. Never inherit another client world's baseline.
    private final Map<ServerPlayer,CrowdStream> streams = new IdentityHashMap<>();
    private final List<PlatformPhotography> targets = new ArrayList<>();
    private final List<Platform> active = new ArrayList<>();
    private Collection<Platform> all = List.of();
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
        all = platforms.values();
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
            platform.background(level.getGameTime(),rate);
            if (level.isLoaded(platform.origin) && nearby(level,platform.origin.getCenter())) active.add(platform);
        }
    }

    private static boolean nearby(ServerLevel level,Vec3 center) {
        for (var player:level.players()) if (player.distanceToSqr(center)<NEAR_SQUARED) return true;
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
        boolean opening = stop==null && !run.paused && run.doorsClosingAt==null && !run.platformObstruction
                && (manual != null ? manual.opening : run.doorsOpenedAt != null);
        var step = stop != null ? stop.step() : manual != null ? manual.step : run.route.steps().get(run.step);
        UUID action = stop != null ? stop.action() : manual != null ? manual.action : run.actionId();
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
            var load = cars.computeIfAbsent(key,k -> new PassengerLoad());
            CrowdPlan.Call call = null;
            if ((stage || opening || stop != null) && step.stationId() != null) {
                var doors = car.openings(entry.travel());
                long mask = 0;
                for (int i = 0; i < doors.size(); i++) {
                    var door = doors.get(i);
                    if (door.first().serves(entry.travel(),step.doorSide()) && (stage || stop != null && door.open(car,now)))
                        mask |= 1L << i;
                }
                call = new CrowdPlan.Call(step.stationId(),action,step.action()==RailwayOperations.Action.TERMINATE,
                        stage ? (float)Math.max(0,run.remaining) : -1,stop == null ? 0 : (float)stop.seconds(),mask);
            }
            load.update(level,body,car,entry.travel(),call,all,now);
            var center = body.logicalPose().transformPosition(car.anchor().getCenter());
            if (nearby(level,center))
                visible.add(new Visible(center,load.snapshot(key.body(),entry==front,entry==rear,call)));
        }
    }

    // 800 KiB for layout data leaves room for all bounded summaries and camera targets.
    private static final class LayoutBudget {
        private int remaining = 800 * 1024;
        private final Map<Key,Object> known;
        private final Set<Key> seen = new HashSet<>();

        LayoutBudget(Map<Key,Object> known) {
            this.known = known;
        }

        boolean send(Key key, Object layout, int bytes, long now) {
            seen.add(key);
            boolean refresh = Math.floorMod(now / STEP + key.hashCode(),50) == 0;
            if (remaining < bytes || !refresh && layout.equals(known.get(key))) return false;
            remaining -= bytes;
            known.put(key,layout);
            return true;
        }
    }

    void send(ServerLevel level) {
        long now = level.getGameTime();
        if (now%STEP!=0 || !configured && watching.isEmpty() && streams.isEmpty()) return;
        cars.values().removeIf(car -> car.stale(now));
        watching.removeIf(id -> level.getPlayerByUUID(id)==null);
        layouts.keySet().removeIf(id -> level.getPlayerByUUID(id)==null);
        streams.keySet().removeIf(player -> level.getPlayerByUUID(player.getUUID()) != player);
        for (var player : level.players()) {
            boolean delta = TIERED && player.connection.hasChannel(CrowdDelta.TYPE);
            if (!delta) streams.remove(player);
            else if (!configured && !streams.containsKey(player)) continue;
            if (delta) {
                var stream = streams.computeIfAbsent(player, ignored -> new CrowdStream());
                var packet = snapshot(player.getUUID(),player.position(),now,stream);
                if (packet != null) PacketDistributor.sendToPlayer(player,packet);
                if (!stream.active()) streams.remove(player);
                continue;
            }
            if (!player.connection.hasChannel(CrowdPlan.TYPE)) {
                if (player.connection.hasChannel(CrowdFrame.TYPE)) sendLegacy(player,now);
                continue;
            }
            var packet = snapshot(player.getUUID(),player.position(),now,null);
            if (packet != null) PacketDistributor.sendToPlayer(player,packet);
        }
    }

    CustomPacketPayload snapshot(UUID id, Vec3 eye, long now, CrowdStream stream) {
        var budget = stream == null ? new LayoutBudget(layouts.computeIfAbsent(id,ignored -> new HashMap<>())) : null;
        var stations = new ArrayList<CrowdPlan.Station>();
        var coaches = new ArrayList<CrowdPlan.Coach>();
        for (var p : active) {
            if (stations.size() >= CrowdPlan.MAX_GROUPS) break;
            if (eye.distanceToSqr(p.origin.getCenter()) >= NEAR_SQUARED) continue;
            boolean full = budget == null || budget.send(new Key(p.origin,null),p.plan,32+9*p.plan.areas().size(),now);
            stations.add(p.summary(full));
        }
        for (var entry : visible) {
            if (coaches.size() >= CrowdPlan.MAX_GROUPS) break;
            if (eye.distanceToSqr(entry.center) >= NEAR_SQUARED) continue;
            var c = entry.car;
            boolean full = budget == null || budget.send(new Key(c.anchor(),c.body()),c.layout(),c.layoutBytes(),now);
            coaches.add(full ? c : c.withLayoutOf(null));
        }
        if (budget != null) {
            budget.known.keySet().retainAll(budget.seen);
            if (stations.isEmpty() && coaches.isEmpty()) {
                if (!watching.remove(id)) return null;
            } else watching.add(id);
        }
        var photos = stations.isEmpty() ? List.<PlatformPhotography>of() : targets.stream()
                .filter(t -> eye.distanceToSqr(t.center()) < 256*256).limit(CrowdPlan.MAX_GROUPS).toList();
        var plan = new CrowdPlan(now,stations,coaches,photos);
        return stream == null ? plan : stream.next(plan);
    }

    // Older clients can still show an aggregate crowd without server-side pathfinding.
    private void sendLegacy(net.minecraft.server.level.ServerPlayer player,long now) {
        var groups = new ArrayList<CrowdFrame.Visual>();
        int remaining = CrowdFrame.SLOT_BUDGET;
        var id = player.getUUID();
        var known = layouts.computeIfAbsent(id,ignored -> new HashMap<>());
        var seen = new HashSet<Key>();
        for (var p : active) {
            if (groups.size() >= 4096 || p.waitingCount()==0 || player.distanceToSqr(p.origin.getCenter())>=192*192)
                continue;
            var key = new Key(p.origin,null);
            boolean refresh = !p.plan.equals(known.get(key)) || Math.floorMod(now/STEP+key.hashCode(),50)==0;
            var slots = refresh ? p.legacySlots() : List.<CrowdFrame.Slot>of();
            if (slots.size()>remaining) continue;
            groups.add(legacy(p.origin,false,p.waitingCount(),0,slots));
            remaining -= slots.size();
            known.put(key,p.plan);
            seen.add(key);
        }
        for (var entry : visible) {
            var c = entry.car;
            if (groups.size() >= 4096 || c.count()==0 || player.distanceToSqr(entry.center)>=192*192) continue;
            var key = new Key(c.anchor(),c.body());
            var places = c.layout().places();
            var slots = new ArrayList<CrowdFrame.Slot>();
            int seats = 0;
            for (int i=0; i<places.size(); i++) {
                if (c.occupied().get(i)) continue;
                var place = places.get(i);
                if (!place.standing()) seats++;
                slots.add(new CrowdFrame.Slot(place.point(),place.yaw(),!place.standing()));
            }
            boolean refresh = !slots.equals(known.get(key)) || Math.floorMod(now/STEP+key.hashCode(),50)==0;
            if (refresh && slots.size()>remaining) continue;
            if (refresh) remaining -= slots.size();
            groups.add(legacy(c.anchor(),true,c.count(),Math.min(seats,c.count()),refresh ? slots : List.of()));
            known.put(key,slots);
            seen.add(key);
        }
        known.keySet().retainAll(seen);
        if (groups.isEmpty()) {
            if (!watching.remove(id)) return;
        } else watching.add(id);
        PacketDistributor.sendToPlayer(player,new CrowdFrame(now,List.of(),groups));
    }

    private static CrowdFrame.Visual legacy(BlockPos anchor,boolean riding,int count,int seats,
                                            List<CrowdFrame.Slot> slots) {
        int id = CrowdFrame.groupId(anchor,riding);
        return new CrowdFrame.Visual(id,anchor,Vec3.ZERO,Vec3.ZERO,count,seats,riding,id,slots,0);
    }
}
