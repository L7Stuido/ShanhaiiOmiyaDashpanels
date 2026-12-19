package com.shanhaii.omiyadashpanels.crew.client;

import com.shanhaii.omiyadashpanels.crew.CrewFrame;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CrewPlaybackTest {
    private static final long START = 1L<<30;

    private CrewFrame frame(long offset, float demand, long close) {
        return new CrewFrame(null,null,null,START+offset,0,1,demand,demand,
                START+16,START-240,START-150,close,START,0,0,1,0);
    }

    @Test void oldWorldRetainsFractionalFramesForBothRoles() {
        var sample = new CrewPlayback(frame(0,0,START-80),0,null);
        float lastLean=1, lastWalk=1, lastStanding=1;
        int leanFrames=0, walkFrames=0, sitFrames=0, pointing=0;
        float previousPoint=0;
        for (int i=1;i<=96*3;i++) {
            double now = i/3d;
            if (i%6==0) sample=new CrewPlayback(frame(i/3,0,START-80),now,sample);
            double tick=sample.time(now);
            assertEquals(START+now,tick,1e-6);
            float lean=sample.lean(tick), walk=sample.walk(tick), standing=sample.standing(tick);
            assertTrue(lean<=lastLean && walk<=lastWalk && standing<=lastStanding);
            if (lean<lastLean) leanFrames++;
            if (walk<lastWalk) walkFrames++;
            if (standing<lastStanding) sitFrames++;
            float point=CrewPlayback.pulse(tick,START+16,28);
            if (point!=previousPoint) pointing++;
            previousPoint=point;
            lastLean=lean;
            lastWalk=walk;
            lastStanding=standing;
        }
        assertEquals(39,leanFrames);
        assertEquals(162,walkFrames);
        assertEquals(36,sitFrames);
        assertEquals(36,pointing);
        assertEquals(0,lastStanding);
    }

    @Test void delayedAndBatchedPacketsNeverRewindOrSnap() {
        var sample = new CrewPlayback(frame(0,0,START-80),0,null);
        double last = sample.time(0);
        for (int i=1;i<=140;i++) {
            if (i%2==0 && (i<20 || i>=36)) {
                var incoming = frame(i+(i%6==0 ? -2 : 0),i/150f,START-80);
                var next = new CrewPlayback(incoming,i,sample);
                assertEquals(sample.time(i),next.time(i));
                assertEquals(sample.command(true,i),next.command(true,i));
                sample=next;
            }
            double time=sample.time(i);
            assertTrue(time>=last && time-last<=1.5);
            last=time;
        }
        assertEquals(0,sample.standing(last));
    }

    @Test void sameTickBurstPreservesTheRenderedFraction() {
        var before = new CrewPlayback(frame(10,0,START-80),10,null);
        double displayed = before.time(10.95);
        var after = new CrewPlayback(frame(8,1,START-80),10.95,before);
        assertTrue(after.time(10.99)>displayed);
        assertTrue(after.time(30)>after.time(20));
    }

    @Test void handlesAndReopenBlendFromCurrentPose() {
        var before = new CrewPlayback(frame(-20,0,START-80),0,null);
        var after = new CrewPlayback(frame(-18,1,0),2,before);
        assertEquals(1,after.lean(after.time(2)));
        assertEquals(.5,after.command(true,3),.0001);
        assertEquals(.5,after.command(false,3),.0001);
        assertEquals(1,after.command(true,4));
        after = new CrewPlayback(frame(-10,1,0),10,after);
        assertTrue(after.lean(after.time(10))>0);
        assertEquals(0,after.lean(after.time(15)));
        var join = new CrewPlayback(frame(58,1,START-80),1,null);
        assertEquals(0,join.lean(join.time(1)));
        assertTrue(join.walk(join.time(1))>0 && join.walk(join.time(1))<1);
    }
}
