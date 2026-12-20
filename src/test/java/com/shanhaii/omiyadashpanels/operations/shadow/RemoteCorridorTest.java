package com.shanhaii.omiyadashpanels.operations.shadow;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class RemoteCorridorTest {
    private final RemoteCorridor line = new RemoteCorridor(UUID.randomUUID(),Vec3.ZERO,
            new Vec3(0,0,1),20,2,List.of(
            new RemoteCorridor.Span("a~b","a",-20,0,UUID.randomUUID()),
            new RemoteCorridor.Span("b~c","b",0,16,UUID.randomUUID()),
            new RemoteCorridor.Span("c~d","c",16,64,UUID.randomUUID())));

    @Test void trailingBoundaryRemainsOccupiedAndReservedUntilClear() {
        assertTrue(line.occupied(20).containsKey("a~b"));
        assertTrue(line.reservation(20).contains("a~b"));
        assertFalse(line.reservation(20.01).contains("a~b"));
        assertFalse(line.occupied(20.01).containsKey("a~b"));
        assertEquals(3,line.groups(14).size());
        assertEquals(2,line.groups(21).size());
    }

    @Test void reverseUsesCanonicalEdgeFractions() {
        var span = new RemoteCorridor.Span("a~b","b",0,100,null);
        assertEquals("a",span.heading());
        assertEquals(.7,span.extent(10,30).low(),1e-9);
        assertEquals(.9,span.extent(10,30).high(),1e-9);
    }

    @Test void fastVisitorAndTrainWakeBeforeMeeting() {
        assertTrue(RemoteFleet.approaching(line,0,20,new Vec3(0,0,300),Vec3.ZERO,220));
        assertTrue(RemoteFleet.approaching(line,0,0,new Vec3(255,0,-18),new Vec3(-20,0,0),220));
        assertFalse(RemoteFleet.approaching(line,0,0,new Vec3(255,0,-18),new Vec3(20,0,0),220));
    }

    @Test void weakBrakingRequiresEarlierPhysicalHandoff() {
        assertEquals(12,RemoteFleet.approach(0,1));
        assertTrue(RemoteFleet.approach(2.72,.1)>56);
        assertTrue(RemoteFleet.approach(20,.5)>RemoteFleet.approach(20,1));
    }
}
