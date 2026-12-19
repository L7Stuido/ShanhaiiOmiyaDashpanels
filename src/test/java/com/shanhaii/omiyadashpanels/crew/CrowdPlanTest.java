package com.shanhaii.omiyadashpanels.crew;

import dev.ryanhcode.sable.companion.math.Pose3d;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static com.shanhaii.omiyadashpanels.crew.CrowdPlan.*;
import static com.shanhaii.omiyadashpanels.crew.PlatformPlan.*;
import static org.junit.jupiter.api.Assertions.*;

class CrowdPlanTest {
    private final UUID station = new UUID(1,2);
    private final UUID body = new UUID(3,4);
    private final UUID trip = new UUID(5,6);
    private final PlatformPlan platform = new PlatformPlan(0,120,320,100,16,120,120,List.of(
            new Area(Kind.WALK,2,-5,8,5),new Area(Kind.SPAWN,8,0,8,0),
            new Area(Kind.WAIT,4,-4,7,4),new Area(Kind.EXIT,8,4,8,4)),0);
    private final Cabin cabin = new Cabin(Direction.SOUTH,0,false,List.of(Vec3.ZERO),
            List.of(new ModelSeats.Place(0,new Vec3(.5,1,1),Vec3.ZERO,1.5f),
                    new ModelSeats.Place(-1,new Vec3(.5,1,-1),Vec3.ZERO,0)),
            List.of(new Opening(Direction.EAST,List.of(new Vec3(1.5,1,.5)))));
    private final Call call = new Call(station,trip,false,-1,60,1);

    private Coach coach(int count, Call stop, Cabin layout) {
        return new Coach(new BlockPos(1000,0,0),body,Direction.SOUTH,true,true,count,
                new BitSet(),stop,layout);
    }

    @Test void fullLayoutAndSummaryRoundTrip() {
        var snapshot = new CrowdPlan(1000,List.of(new Station(BlockPos.ZERO,station,320,1280,100,-1,platform)),
                List.of(coach(2,call,cabin),coach(0,null,null)),List.of(new PlatformPhotography(Vec3.ZERO,1,0)));
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            CODEC.encode(buf,snapshot);
            assertEquals(snapshot,CODEC.decode(buf));
            assertEquals(0,buf.readableBytes());
        } finally {
            buf.release();
        }
    }

    @Test void loadIsSeededOnceAndOccupantsSurviveStopAndSummaryChanges() {
        var ids = new AtomicInteger();
        var car = new CarPassengers(null,coach(2,null,cabin),2,512,ids::incrementAndGet);
        var before = new ArrayList<CrowdFrame.Person>();
        car.append(before);
        assertEquals(2,before.size());
        var pose = new Pose3d();
        for (var state : List.of(coach(1,call,null),coach(0,null,null),coach(2,call,cabin))) {
            car.update(null,pose,state,List.of(),4);
            var after = new ArrayList<CrowdFrame.Person>();
            car.append(after);
            assertEquals(before,after);
        }
    }

    @Test void serverKeepsAccountingWithoutWalkersOrDoubleCounting() {
        var stop = new Platform(BlockPos.ZERO,station,platform);
        stop.timetable(new TrafficSchedule(),0);
        for (int t=0;t<100;t+=4) {
            stop.background(t,120);
            stop.background(t,120);
        }
        assertTrue(stop.people.isEmpty());
        assertEquals(10,stop.waitingCount());
        var car = new PassengerLoad();
        car.exchange(stop,call,3,8);
        assertEquals(3,car.count());
        assertEquals(7,stop.waitingCount());
        car.exchange(stop,call,3,8);
        assertEquals(3,car.count());
        assertEquals(7,stop.waitingCount());
        car.exchange(stop,new Call(station,new UUID(7,8),true,-1,0,1),3,4);
        assertEquals(0,car.count());
        assertEquals(10,stop.summary(false).arrivals());
    }
}