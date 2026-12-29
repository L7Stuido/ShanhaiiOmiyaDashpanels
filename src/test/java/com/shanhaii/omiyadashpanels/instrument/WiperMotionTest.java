package com.shanhaii.omiyadashpanels.instrument;

import com.shanhaii.omiyadashpanels.api.VehicleWiperAccess;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static com.shanhaii.omiyadashpanels.instrument.WiperMotion.*;
import static org.junit.jupiter.api.Assertions.*;

class WiperMotionTest {
    @Test void singleStrokeAndRest() {
        var single=PARKED.select(SINGLE,100);
        assertArrayEquals(new float[]{1,0,0},single.sample(100,0));
        assertArrayEquals(new float[]{1,1,.5f},single.sample(118,0));
        assertFalse(single.finished(135));
        assertTrue(single.finished(136));
        assertArrayEquals(new float[]{0,0,0},single.sample(136,0));
        assertArrayEquals(new float[]{0,0,0},single.sample(150,0));
        assertNull(VehicleWiperAccess.sample(null,false,.4f));
    }

    @Test void intermittentWaitIsParked() {
        var w=PARKED.select(INTERMITTENT,0);
        assertArrayEquals(new float[]{2,1,.5f},w.sample(18,0));
        for(int i=36;i<100;i++)assertArrayEquals(new float[]{2,0,0},w.sample(i,.9f));
        assertArrayEquals(w.sample(9,.25f),w.sample(109,.25f));
        assertEquals(PARKED,w.select(OFF,65));
    }

    @Test void twoIndependentEndsAndLongWorldTime() {
        long t=(1L<<40)+7;
        var front=PARKED.select(LOW,t);
        var rear=PARKED.select(HIGH,t);
        assertEquals(1,front.sample(t+18,0)[1]);
        assertEquals(1,rear.sample(t+10,0)[1]);
        assertNotEquals(front.sample(t+10,0)[1],rear.sample(t+10,0)[1]);
        assertNotEquals(front.sample(t+10,.01f)[1],front.sample(t+10,.02f)[1]);
        assertArrayEquals(rear.sample(t+2,.875f),rear.sample(t+202,.875f));
        assertEquals(front.sample(t+12,.75f)[1],front.sample(t+23,.25f)[1]);
    }

    @Test void changesPreservePhaseAndOffCompletesTheReturn() {
        var low=PARKED.select(LOW,50);
        var high=low.select(HIGH,77);
        assertEquals(low.sample(77,0)[2],high.sample(77,0)[2]);
        assertTrue(high.sample(78,0)[1]<high.sample(77,0)[1]);
        var park=high.select(OFF,78);
        assertEquals(high.sample(78,0)[1],park.sample(78,0)[1]);
        assertEquals(0,park.sample(78,0)[0]);
        assertTrue(park.sample(81,0)[1]>0);
        assertArrayEquals(new float[]{0,0,0},park.sample(82,0));
        assertArrayEquals(new float[]{0,0,0},park.sample(122,0));
    }

    private static InstrumentState fromTag(String template,String source,int mode) {
        var n=new CompoundTag();
        n.putString("instrument_spec","{\"template\":\""+template+"\",\"channels\":[{\"name\":\"WIPER\",\"source\":\""
                +source+"\",\"clip\":\"WIPER\",\"type\":\"CUSTOM\",\"mode\":\"VALUE\",\"min\":0,\"max\":1,\"smooth\":0.5}],\"outputs\":\"0,1,2,3,4\"}");
        n.putString("instrument_hash","a".repeat(64));
        n.putDouble("iw_0",mode/4d);
        var state=new InstrumentState();
        state.load(n);
        return state;
    }

    @Test void oldSwitchAndSelectorModes() {
        assertEquals(LOW,fromTag("SWITCH","WIPER",4).wiper.mode());
        assertEquals(OFF,fromTag("SWITCH","WIPER",0).wiper.mode());
        for(var source:new String[]{"WIPER","WIPER_A","WIPER_B"})
            for(int mode=0;mode<=4;mode++)
                assertEquals(mode,fromTag("LEVER",source,mode).wiper.mode());
        assertEquals(-1,selected(fromTag("GAUGE","WIPER",4)));
        assertEquals(-1,selected(fromTag("LEVER","WIPER_OTHER",4)));
    }

    @Test void packetAndReloadKeepSameSubTickPosition() {
        var state=fromTag("LEVER","WIPER_B",HIGH);
        state.wiper=PARKED.select(LOW,101).select(HIGH,129);
        var n=new CompoundTag();
        state.save(n);
        var client=new InstrumentState();
        client.load(n);
        for(int i=129;i<=260;i++)
            assertArrayEquals(state.wiper.sample(i,.375f),client.wiper.sample(i,.375f));
        state.values[0]=0;
        state.wiper=state.wiper.select(OFF,132);
        state.save(n);
        client.load(n);
        assertEquals(state.wiper,client.wiper);
        assertEquals(0,client.wiper.sample(151,0)[1]);
    }
}
