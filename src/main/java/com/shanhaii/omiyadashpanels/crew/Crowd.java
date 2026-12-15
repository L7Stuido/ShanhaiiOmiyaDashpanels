package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/** Server tick owner. No entities, chunk tickets or passenger AI tasks. */
final class Crowd {
    static final int STEP = 4;
    private record Car(UUID body, BlockPos anchor) {}
    private record Group(Vec3 center,List<CrowdFrame.Person> people) {}
    private final Map<Car,CarPassengers> cars = new HashMap<>();
    private final List<Group> visible = new ArrayList<>();
    private final Set<UUID> watching = new HashSet<>();
    private final List<Platform> active = new ArrayList<>();
    private boolean configured;
    boolean managed;

    void start(ServerLevel level) {
        if (level.getGameTime()%STEP!=0) return;
        var book = PlatformPlan.Book.get(level);
        managed = book.managed;
        var platforms = book.platforms;
        configured = !platforms.isEmpty();
        visible.clear();
        active.clear();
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
            if (!level.isLoaded(platform.origin) ||
                    level.players().stream().noneMatch(player -> player.distanceToSqr(platform.origin.getCenter())<192*192)) continue;
            int total=schedule.totals.getOrDefault(platform.station,TrafficSchedule.INHERIT).get(hour);
            double rate=TrafficSchedule.share(total,schedule.weight(platform,hour),sums.getOrDefault(platform.station,0));
            platform.tick(level,rate);
            active.add(platform);
        }
    }

    void train(ServerLevel level, List<CrewConsist.Car> models, Boarding stop) {
        long now = level.getGameTime();
        if (!configured || now%STEP!=0) return;
        for (var entry : models) {
            var car = entry.model();
            if (car.places.isEmpty() || car.doors.isEmpty() || entry.body().isRemoved()) continue;
            var body = entry.body();
            var key = new Car(body.getUniqueId(),car.anchor());
            var manifest = cars.computeIfAbsent(key,k -> new CarPassengers());
            manifest.update(level,body,car,stop,active,entry.travel(),now);
            var group = new ArrayList<CrowdFrame.Person>();
            manifest.append(group);
            if (!group.isEmpty()) visible.add(new Group(body.logicalPose().transformPosition(car.anchor().getCenter()),group));
        }
    }

    void send(ServerLevel level) {
        long now = level.getGameTime();
        if (now%STEP!=0 || !configured && watching.isEmpty()) return;
        cars.values().removeIf(car -> car.stale(now));
        for (var platform : active) {
            platform.assignDoors(level);
            var origin = Vec3.atLowerCornerOf(platform.origin);
            var people = new ArrayList<CrowdFrame.Person>();
            for (var w : platform.people) {
                people.add(new CrowdFrame.Person(w.id,platform.origin,w.position.subtract(origin),w.yaw,0,false));
            }
            if (!people.isEmpty()) visible.add(new Group(origin,people));
        }
        watching.removeIf(id -> level.getPlayerByUUID(id)==null);
        for (var p : level.players()) {
            if (!p.connection.hasChannel(CrowdFrame.TYPE)) continue;
            var people = new ArrayList<CrowdFrame.Person>();
            for (var group : visible) {
                if (p.distanceToSqr(group.center)<192*192 && people.size()+group.people.size()<=4096)
                    people.addAll(group.people);
            }
            if (people.isEmpty() && !watching.remove(p.getUUID())) continue;
            if (!people.isEmpty()) watching.add(p.getUUID());
            PacketDistributor.sendToPlayer(p,new CrowdFrame(now,people));
        }
    }
}
