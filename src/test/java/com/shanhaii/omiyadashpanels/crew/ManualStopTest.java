package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ManualStopTest {
    private RailwayOperations.Run run() {
        var stop = new RailwayOperations.Step(RailwayOperations.Action.STOP,"Central",0,0,
                "edge","from",UUID.randomUUID(),UUID.randomUUID(),null,.5,7200,0,80,
                null,null,RailwayOperations.DoorSide.LEFT);
        var next = new RailwayOperations.Step(RailwayOperations.Action.PASS,"",8000,0);
        var route = new RailwayOperations.Route(UUID.randomUUID(),"A",1,List.of(stop,next),true);
        var run = new RailwayOperations.Run(UUID.randomUUID(),UUID.randomUUID(),"T03",route,0);
        run.arrived = 0;
        return run;
    }

    @Test void lateStopSurvivesTimetableAdvanceAndReopening() {
        var run = run();
        var expected = run.actionId();
        var stop = new ManualStop(run,Direction.SOUTH);
        run.step++;
        run.arrived = -1;
        assertNull(stop.boarding(100,false,9000,72));
        var first = stop.boarding(500,true,10440,72);
        assertEquals(expected,first.action());
        assertEquals(RailwayOperations.DoorSide.LEFT,first.step().doorSide());
        assertEquals(30,first.seconds());
        assertEquals(20,stop.boarding(700,true,11160,72).seconds());
        assertEquals(0,stop.boarding(1100,true,12600,72).seconds());
        assertNull(stop.boarding(1150,false,12780,72));
        var reopened = stop.boarding(1200,true,12960,72);
        assertEquals(30,reopened.seconds());
        assertEquals(expected,reopened.action());
    }

    @Test void longerPlannedDwellUsesOperatingClock() {
        var stop = new ManualStop(run(),Direction.NORTH);
        assertEquals(100,stop.boarding(100,true,0,72).seconds());
        assertEquals(40,stop.boarding(1300,true,4320,72).seconds());
    }

    @Test void completedRunAllowsLateUnloadingThenExpires() {
        var run = run();
        var stop = new ManualStop(run,Direction.NORTH);
        run.state = "CANCELLED";
        assertFalse(stop.retainTerminal(100));
        run.state = "COMPLETE";
        assertTrue(stop.retainTerminal(100));
        assertTrue(stop.retainTerminal(2490));
        stop.boarding(2490,true,9999,72);
        assertTrue(stop.retainTerminal(2800));
        assertFalse(stop.retainTerminal(3090));
    }
}
