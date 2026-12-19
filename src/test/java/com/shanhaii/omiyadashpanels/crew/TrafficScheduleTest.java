package com.shanhaii.omiyadashpanels.crew;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class TrafficScheduleTest {
    @Test void independentPlatformHoursSurviveSaveAndRemoval() {
        var schedule=new TrafficSchedule();
        var pos=BlockPos.ZERO;
        var id=new UUID(1,2);
        var board=new ArrayList<>(TrafficSchedule.INHERIT);
        board.set(23,100);
        board.set(0,0);
        schedule.boarding.put(pos,board);
        schedule.alighting.put(pos.east(),Collections.nCopies(24,37));
        var tag=new CompoundTag();
        schedule.save(tag);
        var read=new TrafficSchedule();
        read.load(tag);
        assertTrue(read.overrides.isEmpty());
        assertEquals(new TrafficSchedule.Split(id,100,-1),read.split(pos,id,TrafficSchedule.hour(86399)));
        assertEquals(new TrafficSchedule.Split(id,0,-1),read.split(pos,id,TrafficSchedule.hour(86400)));
        assertEquals(new TrafficSchedule.Split(id,-1,37),read.split(pos.east(),id,23));
        read.remove(pos);
        assertEquals(new TrafficSchedule.Split(id,-1,-1),read.split(pos,id,23));
    }

    @Test void stableDecisionPerCallAndInheritedBehavior() {
        var first=new TrafficSchedule.Split(new UUID(1,2),50,50);
        var next=new TrafficSchedule.Split(new UUID(2,3),50,50);
        var old=new TrafficSchedule.Split(first.action(),-1,-1);
        var ends=new TrafficSchedule.Split(first.action(),0,100);
        int changed=0;
        for (int id=-500;id<500;id++) {
            assertEquals(first.wantsBoard(id,true),first.wantsBoard(id,false));
            assertFalse(old.wantsBoard(id,false));
            assertTrue(old.wantsBoard(id,true));
            assertEquals(Math.floorMod(id^old.action().hashCode(),100)<32,old.wantsExit(id,32));
            assertFalse(ends.wantsBoard(id,true));
            assertTrue(ends.wantsExit(id,0));
            if (first.wantsBoard(id,true)!=next.wantsBoard(id,true)) changed++;
        }
        assertTrue(changed>400 && changed<600);
    }

    @Test void rushUsesIndividualWalkingSpeed() {
        assertEquals(1.2,Platform.pace(1.2,4,15));
        assertEquals(1.5,Platform.pace(1.2,6,5));
        assertEquals(2.4,Platform.pace(1.2,6,1));
        assertEquals(3.6,Platform.pace(1.8,6,0));
    }
}
