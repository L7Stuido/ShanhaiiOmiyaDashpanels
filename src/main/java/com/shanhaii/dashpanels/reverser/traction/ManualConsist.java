package com.shanhaii.dashpanels.reverser.traction;

import cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity;
import com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.shanhaii.dashpanels.reverser.content.CouplingPanels;
import com.shanhaii.dashpanels.reverser.content.CouplingSocketModule;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.server.level.ServerLevel;

import java.util.*;

/** A tick-local snapshot. Electrical reach enables motors. Mechanical reach determines inertia. */
final class ManualConsist {
    record Car(ServerSubLevel body, CarPerformance profile, List<PhysicsBogeyBlockEntity> bogeys,
               int motors, boolean emergency, double mass, List<AirBrakeBlockEntity> brakes) {}

    // The 101 pivot bodies move with the frame but are absent from its block mass tracker.
    // Measured on the 3M5T and 6M4T fixtures: 0.93 of the requested level-track acceleration.
    static final double INERTIA = 1.07;

    final List<Car> cars = new ArrayList<>();
    double tonnes, power, force, mass;
    int motors;
    boolean complete = true;
    boolean emergency;

    static Map<ServerSubLevel, CarPerformance> profiles(ServerLevel level) {
        var result = new IdentityHashMap<ServerSubLevel, CarPerformance>();
        for (var panel : CouplingPanels.loaded(level)) for (var module : panel.getModules().values()) {
            if (module instanceof CouplingSocketModule socket && socket.performance() != null
                    && CouplingPanels.body(socket) instanceof ServerSubLevel body) {
                if (result.containsKey(body) && !socket.performance().equals(result.get(body))) result.put(body, null);
                else result.put(body, socket.performance());
            }
        }
        return result;
    }

    // Simurail counts front/rear contact points even for a three-wheelset model.
    // OSP's driver group represents the complete coupled set of driving wheels.
    static boolean motor(PhysicsBogeyBlockEntity bogey, TractionSettings settings) {
        if (bogey.isUnpowered()) return false;
        if (!settings.steam() || !settings.full()) return true;
        var type = bogey.getOptions().type;
        return type != null && type.extra() != null && "driver".equals(type.extra().getString("bbmodel_steam"));
    }

    static ManualConsist sample(ServerLevel level, TrainControlModule desk, ServerSubLevel seed,
                                 Map<ServerSubLevel, CarPerformance> profiles) {
        if (!profiles.containsKey(seed) || !desk.traction().full()) return null;
        var bodies = TrainDynamicsSampler.connectedBodies(level, seed);
        // The desk rating is a single-car test mode. A missing neighbour must never enable it.
        if (bodies.size() == 1 && desk.trainlineCars.size() == 1 && profiles.get(seed) != null
                && profiles.get(seed).powerKW() == 0 && !hasPartner(seed)) return null;
        var consist = new ManualConsist();
        for (var body : bodies) {
            var profile = profiles.get(body);
            double mass = body.getMassTracker().getMass();
            if (profile == null || !Double.isFinite(mass) || mass <= 0) {
                consist.complete = false;
                continue;
            }
            var bogeys = new ArrayList<PhysicsBogeyBlockEntity>();
            var brakes = new ArrayList<AirBrakeBlockEntity>();
            boolean urgent = false;
            for (var holder : body.getPlot().getLoadedChunks()) for (var be : holder.getChunk().getBlockEntities().values()) {
                if (be.isRemoved()) continue;
                if (be instanceof PhysicsBogeyBlockEntity b && b.getOptions().enabled) bogeys.add(b);
                if (be instanceof AirBrakeBlockEntity air) {
                    if (desk.traction().steam()) {
                        brakes.add(air);
                        if (!desk.automatic()) air.releaseSteamBrake();
                    }
                    if (!desk.automatic() && desk.trainlineCars.contains("body:" + body.getUniqueId()))
                        air.manualTrain(level.getGameTime());
                    if (air.isEmergency()) urgent = true;
                }
            }
            int motors = 0;
            if (profile.powerKW() > 0 && desk.trainlineCars.contains("body:" + body.getUniqueId())) {
                for (var bogey : bogeys) if (motor(bogey,desk.traction())) motors++;
            }
            consist.cars.add(new Car(body, profile, bogeys, motors, urgent, mass, brakes));
            consist.tonnes += profile.tonnes();
            consist.mass += mass;
            consist.motors += motors;
            consist.emergency |= urgent;
            if (motors > 0) {
                consist.power += profile.powerKW();
                consist.force += profile.forceKN();
            }
        }
        return consist;
    }

    private static boolean hasPartner(ServerSubLevel body) {
        for (var actor : body.getPlot().getBlockEntityActors())
            if (actor instanceof AutomaticCouplerBlockEntity coupler && coupler.hasCouplerPartner()) return true;
        return false;
    }
}
