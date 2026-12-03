package cn.wanggong.railbrakes;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HangingChainTest {
    @Test void gravityAndPaidOutLength() {
        Vec3 start = new Vec3(1,3,-2);
        for (Vec3 span : new Vec3[]{new Vec3(1,.3,.2),new Vec3(0,-.8,0),new Vec3(0,.5,0),Vec3.ZERO}) {
            Vec3 end = start.add(span);
            double length = span.length()+.6;
            var curve = new HangingChain(start,end,length);
            assertEquals(start,curve.point(0));
            assertEquals(end,curve.point(1));
            assertTrue(curve.point(.5).y < start.lerp(end,.5).y);
            Vec3 previous=start;
            double measured=0;
            for(int i=1;i<=512;i++) {
                Vec3 point=curve.point(i/512.);
                measured+=point.distanceTo(previous);
                previous=point;
            }
            assertEquals(length,measured,.004);
        }
    }
    @Test void tautChainIsStraight() {
        Vec3 end = new Vec3(.4,-.1,1.1);
        assertTrue(new HangingChain(Vec3.ZERO,end,end.length()).point(.35).distanceTo(end.scale(.35))<1e-9);
    }
}
