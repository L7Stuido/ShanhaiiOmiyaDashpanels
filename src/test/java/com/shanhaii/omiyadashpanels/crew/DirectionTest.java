package com.shanhaii.omiyadashpanels.crew;

import com.google.gson.Gson;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DirectionTest {
    @Test void explicitSeatFacesLocalDirectionEvenOnRotatedCars() {
        for (int yaw : new int[]{-180,-90,0,45,90,180}) {
            float angle=ModelSeats.seatYaw(yaw,Vec3.ZERO,Vec3.ZERO,true);
            for (int turn : new int[]{0,90,180,270}) {
                var actual=new Vec3(Math.sin(angle),0,Math.cos(angle)).yRot((float)Math.toRadians(-turn));
                var expected=Vec3.directionFromRotation(0,yaw+turn);
                assertTrue(actual.distanceTo(expected)<.0002, yaw+" turn "+turn+" actual "+actual+" expected "+expected);
            }
        }
    }

    @Test void oldEntrancesFaceAisleAndZeroIsExplicit() {
        var gson=new Gson();
        var old=gson.fromJson("{\"x\":-9,\"z\":32}",CabinPlan.Point.class);
        assertNull(old.yaw());
        assertEquals(new CabinPlan.Point(-9,32),old);
        assertEquals(0,ModelSeats.seatYaw(0,Vec3.ZERO,new Vec3(1,0,0),true),1e-6);
        assertEquals(Math.PI/2,ModelSeats.seatYaw(null,Vec3.ZERO,new Vec3(1,0,0),true),1e-6);
        assertEquals(-Math.PI/2,ModelSeats.seatYaw(null,new Vec3(1,0,0),Vec3.ZERO,true),1e-6);
        assertThrows(IllegalArgumentException.class,()->new CabinPlan.Point(0,0,181));
    }

    @Test void neutralDoesNotMoveCrewBetweenConsecutiveTurns() {
        var heading=Direction.NORTH;
        int changes=0;
        for (int sign : new int[]{1,0,0,-1,-1,0,-1,1,0,1}) {
            var next=CrewService.confirmedDirection(Direction.NORTH,heading,sign);
            if (next!=heading) changes++;
            heading=next;
        }
        assertEquals(2,changes);
        assertEquals(Direction.NORTH,heading);
    }
}
