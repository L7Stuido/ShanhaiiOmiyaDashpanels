package com.shanhaii.dashpanels.reverser.content;

import jp.omiyalab.omiyasignals.SignalRuntimeAccess.TrainSignal;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CabAtsAlarmTest {
    final CabAtsProtection ats=new CabAtsProtection();
    final TrainSignal green=new TrainSignal("G",0),yellow=new TrainSignal("Y",6),red=new TrainSignal("R",9);
    void step(long now, TrainSignal signal, boolean confirm, boolean reset, boolean stopped, boolean platform){
        ats.tick(true,signal,!stopped,false,true,confirm,reset,stopped,false,true,stopped?0:25,platform,now);
    }
    void startup(){
        step(0,green,false,false,true,false);step(50,green,false,false,true,false);step(100,green,true,false,true,false);
        assertEquals(0,ats.soundMask());
    }
    @Test void yellowTenSecondsFromFirstPressAndRepeatedConfirmCannotPostponeReset(){
        startup();step(1000,yellow,false,false,false,false);assertEquals(3,ats.soundMask());
        step(8000,yellow,false,false,false,false);assertFalse(ats.tripped());assertFalse(ats.cutTraction());
        step(8100,yellow,true,false,false,false);assertEquals(1,ats.soundMask());
        step(10000,yellow,true,false,false,false);step(18099,yellow,false,true,false,false);assertEquals(1,ats.soundMask());
        step(18100,yellow,false,true,false,false);assertEquals(0,ats.soundMask());
    }
    @Test void escalationAndPersistedEmergencyRequireAcknowledgementAndStop(){
        startup();step(200,yellow,false,false,false,false);step(250,yellow,true,false,false,false);
        step(300,red,false,false,false,false);assertEquals(3,ats.soundMask());
        step(5299,new TrainSignal("R2",9),false,false,false,false);assertFalse(ats.tripped());
        step(5300,red,false,false,false,false);assertTrue(ats.tripped());
        var restored=new CabAtsProtection();restored.load(ats.save());
        restored.tick(true,red,false,false,true,false,true,true,false,true,0,false,6000);assertTrue(restored.tripped());
        restored.tick(true,red,false,false,true,true,false,true,false,true,0,false,6050);assertEquals(1,restored.soundMask());
        restored.tick(true,red,true,false,true,false,true,false,false,true,12,false,6100);assertTrue(restored.tripped());
        restored.tick(true,red,false,false,true,false,true,true,false,true,0,false,6150);assertEquals(0,restored.soundMask());
        assertTrue(restored.cutTraction());
    }
    @Test void targetStationAndRestrictiveSignalHaveIndependentResetConditions(){
        startup();ats.approachingStop("神户",null,null,"edge",.5,60);
        step(1000,red,false,false,false,false);step(1100,red,true,false,false,false);assertEquals(1,ats.soundMask());
        step(1200,green,false,true,true,false);assertEquals(1,ats.soundMask());
        step(1300,green,false,true,true,true);assertEquals(0,ats.soundMask());
        step(2000,new TrainSignal("Y",6,"train"),false,false,false,false);assertEquals(0,ats.soundMask());
    }
    @Test void aClearedRedReminderCannotHideANewStopOnACouplingApproach(){
        startup();
        step(200,red,false,false,false,false);
        step(300,red,true,false,true,false);
        var permission=new TrainSignal("Y",6,"train");
        step(400,permission,false,false,true,false);
        ats.approachingStop("连挂实测");
        assertTrue(ats.description().contains("接近停车站"));
        step(500,permission,true,false,true,false);
        assertTrue(ats.description().contains("红灯已确认"));
        step(600,permission,false,true,true,true);
        assertEquals(0,ats.soundMask());
    }
}
