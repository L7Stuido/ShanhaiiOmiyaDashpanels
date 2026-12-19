package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import com.shanhaii.omiyadashpanels.operations.RailxPlatformDoors;
import net.minecraft.server.level.ServerLevel;

import java.util.UUID;

/** One physical stop shared by every car, even when the timetable has already advanced. */
record Boarding(RailwayOperations.Step step, UUID action, double seconds) {
    static boolean approaching(RailwayOperations.Run run) {
        if (!run.distanceKnown || run.distanceStep!=run.step || run.distanceCycle!=run.cycle
                || run.paused || run.doorsOpenedAt!=null || run.doorsClosingAt!=null
                || !Double.isFinite(run.remaining) || run.remaining<-.75 || run.remaining>48
                || run.step<0 || run.step>=run.route.steps().size()) return false;
        var step=run.route.steps().get(run.step);
        return step.stationId()!=null && step.doorSide()!=RailwayOperations.DoorSide.NONE
                && step.action()!=RailwayOperations.Action.TERMINATE
                && switch (run.state) {
                    case "FAULT","EMERGENCY","CANCELLED","COMPLETE","WAITING_TIME" -> false;
                    default -> true;
                };
    }

    static Boarding automatic(ServerLevel level, RailwayOperations.Run run) {
        if (run.doorsOpenedAt==null || run.doorsClosingAt!=null || run.paused || run.platformObstruction
                || !(Math.abs(run.lastSpeed)<.05/3.6) || !RailxPlatformDoors.fullyOpen(level,run)) return null;
        var ops = RailwayOperations.get(level.getServer());
        double seconds = (run.earliestDeparture()-ops.seconds())/Math.max(.001,ops.clockRate());
        return new Boarding(run.route.steps().get(run.step),run.actionId(),seconds);
    }
}
