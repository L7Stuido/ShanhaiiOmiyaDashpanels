package com.shanhaii.omiyadashpanels.crew.client;

import com.shanhaii.omiyadashpanels.crew.CrowdFrame.Person;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PassengerIdleTest {
    @Test void stableYawIsSmallAndVariesOnBothSides() {
        int left = 0, right = 0;
        for (int i=-1024; i<1024; i++) {
            var angle = Math.toDegrees(PassengerIdle.seatYaw(i));
            assertTrue(Math.abs(angle)<=5);
            if (angle < -3) left++;
            if (angle > 3) right++;
        }
        assertTrue(left>300 && right>300);
    }

    @Test void lateJoinAndContinuousSampleAgreeAcrossChanges() {
        var animation = new PassengerIdle();
        for (boolean seated : new boolean[]{false,true}) {
            for (int id=-8; id<=8; id++) {
                float minimum=1, maximum=-1;
                for (int step=0; step<=1500; step++) {
                    float arm = animation.left;
                    float head = animation.look;
                    double time = 990000000L + step + .25;
                    animation.sample(id,seated,time,1);
                    if (step>0) {
                        assertTrue(Math.abs(arm-animation.left)<.04f);
                        assertTrue(Math.abs(head-animation.look)<.04f);
                    }
                    minimum=Math.min(minimum,animation.look);
                    maximum=Math.max(maximum,animation.look);
                    if (step%150==0) {
                        var join = new PassengerIdle();
                        join.sample(id,seated,time,1);
                        assertEquals(animation.look,join.look);
                        assertEquals(animation.lean,join.lean);
                        assertEquals(animation.left,join.left);
                        assertEquals(animation.right,join.right);
                    }
                }
                assertTrue(maximum-minimum>.05f);
                animation.sample(id,seated,1700,0);
                assertEquals(0f,Math.abs(animation.left));
                assertEquals(0f,Math.abs(animation.lean));
            }
        }
    }

    @Test void legacyConstructorOnlySettlesSeatedRiders() {
        assertFalse(new Person(1,null,null,0,0,false).settled());
        assertFalse(new Person(1,null,null,0,0,true).settled());
        assertFalse(new Person(1,null,null,0,.6f,true).settled());
        assertTrue(new Person(1,null,null,0,1,true).settled());
    }
}
