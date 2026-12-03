package cn.wanggong.railbrakes;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class BpHoseCollisionTest {
    @Test void fastHeadCannotTunnelThroughThinWall() {
        var wall=List.of(new AABB(.5,-2,-2,.52,2,2));
        var stopped=BpHoseCollision.sweep(new Vec3(0,0,0),new Vec3(3,0,0),wall,.14);
        assertTrue(stopped.x<.36);assertTrue(stopped.x>.35);
        assertTrue(BpHoseCollision.clear(stopped,wall,.14));
    }
    @Test void embeddedHeadRecoversWithoutStretchingPastItsLength() {
        var anchor=new Vec3(0,1,0);var out=new Vec3(1,0,0);
        var wall=List.of(new AABB(-1,-4,-1,0,4,1));
        for(double length:new double[]{.25,.75,3}) {
            var result=BpHoseCollision.resolve(new Vec3(-.7,0,0),new Vec3(-3,-4,0),anchor,out,length,wall);
            assertTrue(result.distanceTo(anchor)<=length+1e-9);
            assertTrue(result.x>0);assertTrue(BpHoseCollision.clear(result,wall,Math.min(.14,length*.3)));
        }
    }
    @Test void aTautChainCanSlideAlongAFlushMountingPlate() {
        Vec3 start=new Vec3(.141,-.55,0), target=new Vec3(.09,-.2,.28);
        var wall=List.of(new AABB(-1,-2,-2,0,2,2));
        Vec3 result=BpHoseCollision.resolve(start,target,Vec3.ZERO,new Vec3(1,0,0),1,wall);
        assertTrue(result.x>=.14 && result.y>-.21 && result.z>.27);
    }
    @Test void lengthProjectionCannotSendHeadThroughAnObstacle() {
        var anchor=new Vec3(0,1,0);var out=new Vec3(1,0,0);
        var wall=List.of(new AABB(.4,-2,-1,.5,.7,1));
        var result=BpHoseCollision.resolve(new Vec3(.2,.8,0),new Vec3(2,-1,0),anchor,out,1,wall);
        assertTrue(result.distanceTo(anchor)<=1+1e-9);
        assertTrue(BpHoseCollision.clear(result,wall,.14));
        assertTrue(result.x<.4);
    }
    @Test void freeSpaceSweepDoesNotSlowOrShortenMotion() {
        var start=new Vec3(1,2,3);var end=new Vec3(2,3,4);
        assertEquals(end,BpHoseCollision.sweep(start,end,List.of(),.14));
        assertEquals(start,BpHoseCollision.sweep(start,start,List.of(),.14));
    }
}
