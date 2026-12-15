package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import com.shanhaii.omiyadashpanels.operations.RailxPlatformDoors;
import net.minecraft.server.level.ServerLevel;

import java.util.UUID;

/** One physical stop shared by every car, even when the timetable has already advanced. */
record Boarding(RailwayOperations.Step step, UUID action, double seconds) {
    static Boarding automatic(ServerLevel level, RailwayOperations.Run run) {
        if (run.doorsOpenedAt==null || run.doorsClosingAt!=null || run.paused || run.platformObstruction
                || Math.abs(run.lastSpeed)>=.1 || !RailxPlatformDoors.fullyOpen(level,run)) return null;
        var ops = RailwayOperations.get(level.getServer());
        double seconds = (run.earliestDeparture()-ops.seconds())/Math.max(.001,ops.clockRate());
        return new Boarding(run.route.steps().get(run.step),run.actionId(),seconds);
    }
}
