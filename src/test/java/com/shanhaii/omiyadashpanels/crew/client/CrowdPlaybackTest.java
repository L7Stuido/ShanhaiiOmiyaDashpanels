package com.shanhaii.omiyadashpanels.crew.client;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class CrowdPlaybackTest {
    @Test void jitterAndBatchedArrivalsAtLowTps() {
        var clock=new CrowdPlayback();
        var random=new Random(24);
        double next=0, last=0;
        long latest=-4;
        int frozen=0;
        for (int frame=0;frame<3900;frame++) {
            double now=frame*1000d/60;
            while (next<=now) {
                latest+=4;
                clock.receive(latest,now);
                double delay=random.nextDouble()*90+((latest+4)%92==0 ? 310 : 0);
                next=(latest+4)*1000/14.9+delay;
            }
            double sample=clock.sample(now);
            assertTrue(sample>=last && sample<=latest);
            assertTrue(sample-last<.6);
            if (frame>=300 && sample==last) frozen++;
            last=sample;
        }
        assertTrue(frozen<36);
        assertTrue(clock.stale(70000));
    }

    @Test void longRunningWorldAndRenderPause() {
        var clock=new CrowdPlayback();
        long start=1L<<34;
        clock.receive(start,0);
        clock.receive(start+4,200);
        clock.receive(start+8,200);
        assertTrue(clock.sample(211)>start);
        assertTrue(clock.sample(1000)<start+4);
    }
}
