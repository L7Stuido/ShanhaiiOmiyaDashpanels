package com.shanhaii.omiyadashpanels.crew;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GuardDepartureTest {
    @Test void nextApproachWaitsForTheReturnWalk() {
        assertFalse(CrewService.approachReady(true,true,0,198));
        assertFalse(CrewService.approachReady(false,false,200,200));
        assertFalse(CrewService.approachReady(false,false,200,295));
        assertTrue(CrewService.approachReady(false,false,200,296));
        assertTrue(CrewService.approachReady(false,false,0,1));
    }
}
