package com.shanhaii.omiyadashpanels.crew;

import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DoorLanesTest {
    private ModelSeats.Door door(double z, double size) {
        var box=new AABB(-1,0,z,-.95,2,z+size);
        var leaf=new WorkshopCar.Leaf(BlockPos.ZERO,""+z,"",box,null,null);
        return new ModelSeats.Door(leaf,new Vec3(-1,0,z+size/2));
    }

    @Test void capacityAndSeparateApertures() {
        assertEquals(1,DoorLanes.capacity(Double.NaN));
        assertEquals(1,DoorLanes.capacity(0));
        assertEquals(2,DoorLanes.capacity(.9));
        assertEquals(2,DoorLanes.capacity(1.19));
        assertEquals(4,DoorLanes.capacity(1.20));
        assertEquals(6,DoorLanes.capacity(1.8));
        assertEquals(20,DoorLanes.capacity(6));
        assertEquals(4,DoorLanes.capacity(1.53));
        assertEquals(20,DoorLanes.capacity(7));
        var lanes=DoorLanes.layout(List.of(door(0,.74),door(.76,.74),door(4,.9),door(8,8)),Direction.NORTH);
        assertEquals(3,lanes.size());
        assertNotNull(lanes.getFirst().second());
        assertEquals(4,lanes.getFirst().lanes().size());
        assertEquals(2,lanes.get(1).lanes().size());
        assertEquals(20,lanes.getLast().lanes().size());
        assertTrue(lanes.getFirst().first().serves(Direction.NORTH,RailwayOperations.DoorSide.LEFT));
        assertFalse(lanes.getFirst().first().serves(Direction.SOUTH,RailwayOperations.DoorSide.LEFT));
    }

    @Test void approachUsesCurrentStepAndCycleOnly() {
        var stop=new RailwayOperations.Step(RailwayOperations.Action.STOP,"Test",0,0,
                "e","from",UUID.randomUUID(),null,null,0,0,30,80,null,null,RailwayOperations.DoorSide.LEFT);
        var route=new RailwayOperations.Route(UUID.randomUUID(),"T",1,List.of(stop));
        var run=new RailwayOperations.Run(UUID.randomUUID(),UUID.randomUUID(),"T",route,0);
        run.remaining=21;
        run.distanceKnown=true;
        run.state="MANUAL";
        assertTrue(Boarding.approaching(run));
        run.state="BRAKING";
        assertTrue(Boarding.approaching(run));
        run.distanceStep=1;
        assertFalse(Boarding.approaching(run));
        run.distanceStep=0;
        run.cycle++;
        assertFalse(Boarding.approaching(run));
        run.distanceCycle++;
        run.state="CANCELLED";
        assertFalse(Boarding.approaching(run));
        run.state="MANUAL";
        run.paused=true;
        assertFalse(Boarding.approaching(run));
    }
}
