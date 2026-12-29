package com.shanhaii.omiyadashpanels.instrument;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static com.shanhaii.omiyadashpanels.instrument.WiperMotion.*;
import static org.junit.jupiter.api.Assertions.*;

class WiperPlaybackTest {
    @Test void cachedMotorSurvivesAControllerRefreshAndSharesFrameAcrossPasses() throws Exception {
        var access=com.shanhaii.omiyadashpanels.api.VehicleWiperAccess.class;
        var type=Class.forName(access.getName()+"$End");
        var constructor=type.getDeclaredConstructor();
        constructor.setAccessible(true);
        var end=constructor.newInstance();
        var motor=type.getDeclaredField("motor");
        var seen=type.getDeclaredField("seen");
        var frame=access.getDeclaredField("frame");
        var time=access.getDeclaredField("frameTime");
        for(var field:java.util.List.of(motor,seen,frame,time)) field.setAccessible(true);
        var read=type.getDeclaredMethod("sample",long.class,float.class,boolean.class);
        read.setAccessible(true);
        long originalFrame=frame.getLong(null);
        double originalTime=time.getDouble(null);
        try {
            var command=PARKED.select(LOW,1000);
            motor.set(end,command);
            seen.setLong(end,1016);
            for(int i=0;i<16;i++){
                double now=1016+i/3d;
                time.setDouble(null,now);
                frame.setLong(null,originalFrame+1+i);
                var a=(float[])read.invoke(end,(long)now,0f,true);
                var b=(float[])read.invoke(end,(long)now,1f,true);
                assertArrayEquals(a,b);
                assertEquals(command.sample((long)now,(float)(now%1))[1],a[1],1e-6);
                assertTrue(a[1]>.9);
                a[1]=0;
                assertTrue(((float[])read.invoke(end,(long)now,.1f,true))[1]>.9);
            }
            frame.setLong(null,originalFrame+17);
            assertNull(read.invoke(end,1037,0f,true));
        } finally {
            frame.setLong(null,originalFrame);
            time.setDouble(null,originalTime);
        }
    }

    @Test void repeatedAndReorderedPollsCannotAdvanceOrRewindAFrame() {
        var clock=new WiperClock();
        var motor=PARKED.select(HIGH,1000);
        var end=new WiperPlayback();
        double time=clock.advance(1000,0,0,20,false);
        for(int i=1;i<=600;i++) {
            long nanos=Math.round(i*1e9/60);
            long tick=1000+i/3;
            double before=time;
            time=clock.advance(tick,(i%3)/3f,nanos,20,false);
            assertEquals(1/3d,time-before,1e-6);
            float[] first=end.sample(motor,time);
            assertArrayEquals(first,end.sample(motor,clock.advance(tick,.01f,nanos,20,false)));
            assertArrayEquals(first,end.sample(motor,clock.advance(tick,.99f,nanos,20,false)));
            assertEquals(motor.sample(tick,(i%3)/3f)[1],first[1],1e-6);
        }
    }

    @Test void clockHandlesPacketCorrectionsAndPause() {
        var clock=new WiperClock();
        long start=1L<<30;
        double previous=clock.advance(start,0,0,20,false);
        for(int i=1;i<=600;i++){
            long corrected=start+i/3+(i>=180 && i<240?-4:0);
            double time=clock.advance(corrected,(i%3)/3f,Math.round(i*1e9/60),20,false);
            assertTrue(time>previous && time-previous<=.375);
            previous=time;
        }
        assertEquals(start+200,previous,.01);
        assertEquals(previous,clock.advance(start+200,0,12_000_000_000L,20,true));
        assertEquals(previous,clock.advance(start+200,0,15_000_000_000L,20,false));
        assertEquals(previous+1,clock.advance(start+201,0,15_050_000_000L,20,false),.01);
    }

    @Test void lateSwitchAndReloadFollowContinuousStrokeThenPark() {
        var slow=PARKED.select(LOW,0);
        var fast=slow.select(HIGH,17);
        var off=fast.select(OFF,53);
        var playback=new WiperPlayback();
        float prior=0;
        for(int i=0;i<=400;i++){
            double tick=i/4d;
            var command=tick<21?slow:tick<55?fast:off;
            var tag=new CompoundTag();
            command.save(tag);
            var result=playback.sample(WiperMotion.load(tag,command.mode()),tick);
            assertTrue(Math.abs(result[1]-prior)<.05,"tick "+tick);
            prior=result[1];
            if(tick>=80)assertArrayEquals(new float[]{0,0,0},result);
        }
    }

    @Test void lateJoinBothEndsAndSingleWipe() {
        var a=new WiperPlayback();
        var b=new WiperPlayback();
        var low=PARKED.select(LOW,0);
        var high=PARKED.select(HIGH,0);
        for(int i=0;i<60;i++) {
            double t=700+i*.5;
            assertEquals(low.sample((long)t,(float)(t%1))[1],a.sample(low,t)[1],1e-6);
            assertEquals(high.sample((long)t,(float)(t%1))[1],b.sample(high,t)[1],1e-6);
        }
        var single=PARKED.select(SINGLE,1000);
        assertEquals(1,a.sample(single,1018)[1]);
        assertArrayEquals(new float[]{0,0,0},a.sample(single,1036));
        assertArrayEquals(new float[]{0,0,0},a.sample(PARKED,1040));
    }

    @Test void intervalStartsAndStopsOnTheSameFrame() {
        var intermittent=PARKED.select(INTERMITTENT,30);
        var p=new WiperPlayback();
        for(int i=0;i<1600;i++) {
            double t=30+i/8d;
            assertArrayEquals(intermittent.sample((long)t,(float)(t%1)),p.sample(intermittent,t),1e-6f);
        }
    }
}
