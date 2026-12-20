package com.shanhaii.omiyadashpanels.crew;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Server accounting for both observed and distant cars. IDs keep the hourly draw stable on retries. */
final class PassengerLoad {
    private final Map<Integer, UUID> aboard = new LinkedHashMap<>();
    private final BitSet occupied = new BitSet();
    private final int[] credits = new int[64];
    private UUID action;
    private long lastTick = Long.MIN_VALUE;
    private ModelSeats model;
    private Direction travel;
    private CrowdPlan.Cabin layout;

    boolean stale(long tick) {
        return tick - lastTick > 1200;
    }

    int count() { return aboard.size(); }

    Map<Integer, UUID> manifest() { return Map.copyOf(aboard); }

    static PassengerLoad resume(Map<Integer, UUID> seats, long tick) {
        var load = new PassengerLoad();
        load.aboard.putAll(seats);
        load.lastTick = tick - 1;
        return load;
    }

    CrowdPlan.Coach snapshot(UUID body, boolean front, boolean rear, CrowdPlan.Call call) {
        if (layout == null) layout = CrowdPlan.Cabin.of(model, travel);
        return new CrowdPlan.Coach(model.anchor(), body, travel, front, rear, count(),
                (BitSet)occupied.clone(), call, layout);
    }

    void update(ServerLevel level, ServerSubLevel body, ModelSeats car, Direction forward,
                CrowdPlan.Call call, Collection<Platform> platforms, long tick) {
        if (tick == lastTick) return;
        if (model != car || travel != forward) layout = null;
        model = car;
        travel = forward;
        lastTick = tick;
        occupied.clear();
        Vec3 origin = Vec3.atLowerCornerOf(car.anchor());
        for (var player : level.players()) {
            var mount = player.getVehicle();
            if (mount == null || mount.getPersistentData().getInt("OmiyaSeatIndex") <= 0) continue;
            Vec3 position = mount.position().subtract(origin);
            for (int i = 0; i < car.places.size(); i++) {
                int seat = car.places.get(i).seat();
                if (seat >= 0 && position.distanceToSqr(car.seats.get(seat)) < .04) occupied.set(i);
            }
        }
        int capacity = car.places.size() - occupied.cardinality();
        while (aboard.size() > capacity) aboard.remove(aboard.keySet().iterator().next());
        if (call == null || call.remaining() >= 0 || call.openings() == 0 ||
                !call.terminal() && call.seconds() <= 0) {
            Arrays.fill(credits, 0);
            return;
        }
        if (!call.action().equals(action)) {
            action = call.action();
            Arrays.fill(credits, 0);
        }
        var doors = car.openings(forward);
        for (int i = 0; i < doors.size(); i++) {
            if ((call.openings() & (1L << i)) == 0) {
                credits[i] = 0;
                continue;
            }
            var door = doors.get(i).first();
            var outside = door.point().relative(forward.getCounterClockWise(),door.side(forward));
            var world = body.logicalPose().transformPosition(origin.add(outside));
            Platform nearest = null;
            double distance = 2.25;
            for (var platform : platforms) {
                if (!platform.station.equals(call.station())) continue;
                double d = platform.distanceToLanding(world);
                if (d < distance) {
                    nearest = platform;
                    distance = d;
                }
            }
            if (nearest == null) continue;
            credits[i] += Crowd.STEP * doors.get(i).lanes().size();
            int slots = credits[i] / 20;
            credits[i] %= 20;
            exchange(nearest, call, capacity, slots);
        }
    }

    void exchange(Platform platform, CrowdPlan.Call call, int capacity, int slots) {
        var split = platform.split(call.action());
        for (var it = aboard.entrySet().iterator(); slots > 0 && it.hasNext();) {
            var passenger = it.next();
            if (call.action().equals(passenger.getValue())) continue;
            if (!call.terminal() && !split.wantsExit(passenger.getKey(),platform.plan.alighting())) continue;
            it.remove();
            slots--;
        }
        if (call.terminal()) return;
        while (slots-- > 0 && aboard.size() < capacity) {
            Integer id = platform.takeWaiting(call.action(),aboard.keySet());
            if (id == null) return;
            aboard.put(id,call.action());
        }
    }
}
