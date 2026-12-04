package com.shanhaii.dashpanels.reverser.content;

import com.shanhaii.omiyadashpanels.cab.DeskDisplay;
import com.shanhaii.omiyadashpanels.cab.client.DeskDisplayRenderer;
import jp.omiyalab.omiyasignals.SignalRuntimeAccess.TrainSignal;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DeskDisplayTest {
    @Test void marqueeHoldsBothEndsAndIgnoresNeighbourChanges() {
        assertEquals(0f, DeskDisplayRenderer.scrollOffset(20,30,90));
        assertEquals(0f, DeskDisplayRenderer.scrollOffset(60,30,18));
        assertEquals(13f, DeskDisplayRenderer.scrollOffset(60,30,40),.001);
        assertEquals(30f, DeskDisplayRenderer.scrollOffset(60,30,67));
        var n=new DeskDisplay.Notice("黄灯",true);
        var a=DeskDisplay.WAIT.update("本务","12:33:01","A","上行","500 m",n,5);
        var b=a.update("本务","12:33:02","A","下行","499 m",n,25);
        assertEquals(5,b.stationSince());assertEquals(25,b.trackSince());assertEquals(5,b.instructionSince());
    }
    @Test void atsInstructionsReflectActualBrakeAndConfirmation() {
        var a=new CabAtsProtection(); var yellow=new TrainSignal("a",6);
        a.tick(true,yellow,false,false,true,false,false,true,false);
        assertTrue(a.notice(yellow,true,true,false).text().contains("先操作制动"));
        a.tick(true,yellow,false,false,true,false,false,true,false,true,0);
        assertTrue(a.notice(yellow,true,true,false).text().contains("请点按"));
        a.tick(true,yellow,false,false,true,true,false,true,false);
        var confirmed=a.notice(yellow,true,true,false);
        assertTrue(confirmed.text().contains("已确认"));assertTrue(confirmed.flash());
        a.approachingStop("横滨");
        assertTrue(a.notice(yellow,true,true,false).text().contains("横滨"));
        var callOn=new TrainSignal("a",6,"A01");
        a.tick(true,callOn,false,false,true,true,false,true,false);
        assertFalse(a.notice(callOn,true,true,false).flash());assertTrue(a.notice(callOn,true,true,false).text().contains("A01"));
        assertTrue(a.notice(callOn,true,true,true).flash());
    }
}
