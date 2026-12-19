package com.shanhaii.omiyadashpanels.crew;

import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.*;

/** One simulation per client world. Only the first observation seeds an existing population. */
public final class LocalTraffic {
    private static final class Waiting {
        final Platform platform;
        long arrivals;
        double fractional;
        long seen = Long.MIN_VALUE;

        Waiting(CrowdPlan.Station state) {
            platform = new Platform(state.anchor(),state.station(),state.layout());
            arrivals = state.arrivals() - state.count();
        }

        int arrivals(CrowdPlan.Station state, double density) {
            fractional += Math.max(0,state.arrivals()-arrivals)*density;
            arrivals = state.arrivals();
            int amount = (int)Math.floor(fractional + .5);
            fractional -= amount;
            return amount;
        }
    }

    private record Car(UUID body, BlockPos anchor) {}
    private final Map<BlockPos,Waiting> stations = new HashMap<>();
    private final Map<Car,CarPassengers> cars = new HashMap<>();
    private int sequence = new Random().nextInt();
    private long lastTick = Long.MIN_VALUE;

    private int nextId() {
        // An odd stride is a permutation of the entire 32-bit space.
        sequence += 0x9e3779b9;
        return sequence;
    }

    public CrowdFrame simulate(Level level, CrowdPlan frame, double density, int limit) {
        long now = frame.tick();
        if (now <= lastTick) return null;
        lastTick = now;
        var active = new ArrayList<Platform>();
        var output = new ArrayList<CrowdFrame.Person>();
        for (var state : frame.stations()) {
            var waiting = stations.get(state.anchor());
            if (state.layout()!=null && (waiting==null || !waiting.platform.plan.equals(state.layout())
                    || !waiting.platform.station.equals(state.station()) || state.arrivals()<waiting.arrivals)) {
                waiting = new Waiting(state);
                stations.put(state.anchor(),waiting);
            }
            if (waiting==null || waiting.seen==now) continue;
            waiting.seen = now;
            int cap = Math.min(limit, (int)Math.round(waiting.platform.plan.capacity()*density));
            waiting.platform.tick(level,state,waiting.arrivals(state,density),cap,this::nextId,now);
            active.add(waiting.platform);
        }
        stations.values().removeIf(w -> now-w.seen>40);
        var seen = new HashSet<Car>();
        for (var state : frame.cars()) {
            var key = new Car(state.body(),state.anchor());
            if (!seen.add(key)) continue;
            var car = cars.get(key);
            if (state.layout()!=null && (car==null || !car.matches(state.layout()))) {
                int initial = (int)Math.round(state.count()*density);
                int capacity = Math.min(limit,(int)Math.round(state.layout().places().size()*density));
                car = new CarPassengers(level,state,initial,capacity,this::nextId);
                cars.put(key,car);
            }
            if (car==null) continue;
            if (!(SableCompanion.INSTANCE.getContaining(level,state.anchor()) instanceof SubLevel body)
                    || !state.body().equals(body.getUniqueId())) continue;
            car.update(level,body.logicalPose(),state,active,now);
            car.append(output);
        }
        cars.keySet().retainAll(seen);
        for (var platform : active) {
            platform.photography(level,frame.targets());
            platform.assignDoors(level);
            platform.snapshot(now,output);
        }
        return new CrowdFrame(now,output);
    }
}
