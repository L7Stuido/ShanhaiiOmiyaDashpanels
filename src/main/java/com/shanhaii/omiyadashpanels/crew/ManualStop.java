package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import com.shanhaii.omiyadashpanels.operations.RailxPlatformDoors;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** A verified manual arrival survives advancement to the next instruction, including COMPLETE. */
final class ManualStop {
    private static final int BUFFER_TICKS = 30 * 20;
    private static final int TERMINAL_TICKS = 120 * 20;

    final RailwayOperations.Run run;
    final RailwayOperations.Step step;
    final UUID action, controller;
    final Direction forward;
    private final long departure;
    private Set<UUID> platformDoors;
    private long retryAt, terminalUntil, openedAt = -1;
    private double previous;
    boolean opening;
    int side;

    ManualStop(RailwayOperations.Run run, Direction forward) {
        this.run = run;
        step = run.route.steps().get(run.step);
        controller = run.controller;
        action = run.actionId();
        departure = run.earliestDeparture();
        this.forward = forward;
        side = step.doorSide()==RailwayOperations.DoorSide.RIGHT ? -1 : 1;
    }

    boolean retainTerminal(long now) {
        if (!"COMPLETE".equals(run.state) || run.paused) return false;
        if (terminalUntil==0) terminalUntil = now + TERMINAL_TICKS;
        return now<terminalUntil;
    }

    Boarding observe(ServerLevel level, List<CrewConsist.Car> cars, double speed, long now) {
        double progress = 0;
        for (var car : cars) {
            for (var door : car.model().doors) {
                if (!door.serves(car.travel(),step.doorSide())) continue;
                double value = door.leaf().opening(now);
                if (value>progress) {
                    progress = value;
                    side = door.side(car.travel());
                }
            }
        }
        if (progress!=previous) opening = progress>previous;
        previous = progress;
        boolean clear = progress>=.995 && Math.abs(speed)<.05/3.6 && !run.paused && !run.platformObstruction
                && !"EMERGENCY".equals(run.state) && !"FAULT".equals(run.state) && platformClear(level,now);
        var ops = RailwayOperations.get(level.getServer());
        return boarding(now,clear,ops.seconds(),ops.clockRate());
    }

    Boarding boarding(long now, boolean clear, double seconds, double clockRate) {
        if (!clear) {
            openedAt = -1;
            return null;
        }
        if (openedAt<0) {
            openedAt = now;
            if (terminalUntil!=0) terminalUntil = Math.max(terminalUntil,now+BUFFER_TICKS);
        }
        double planned = (departure-seconds)/Math.max(.001,clockRate);
        double buffer = (openedAt+BUFFER_TICKS-now)/20.0;
        return new Boarding(step,action,Math.max(planned,buffer));
    }

    private boolean platformClear(ServerLevel level, long now) {
        if (now<retryAt) return false;
        try {
            if (platformDoors==null) platformDoors = RailxPlatformDoors.observe(level,step);
            return RailxPlatformDoors.fullyOpen(level,platformDoors);
        } catch (IllegalStateException unavailable) {
            // A missing, suspended or ambiguous group cannot authorize a crossing.
            retryAt = now + 20;
            return false;
        }
    }
}
