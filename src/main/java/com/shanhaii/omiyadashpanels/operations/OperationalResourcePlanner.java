package com.shanhaii.omiyadashpanels.operations;

import java.util.*;
import java.util.function.Function;

/** Planned resource conflicts use operating-day arithmetic, including overnight and weekly services. */
public final class OperationalResourcePlanner {
    private static final long DAY=86400;
    private record Window(String resource,long start,long end){}
    public static void validate(RailwayOperations.Service candidate,Collection<RailwayOperations.Service> services,Function<UUID,RailwayOperations.Route> routes){
        var route=routes.apply(candidate.route());
        var own=windows(candidate,route);
        for(var other:services){
            if(other.id().equals(candidate.id()))continue;
            if(CabNavigation.number(candidate.trainNumber()).equals(CabNavigation.number(other.trainNumber()))
                    && candidate.departureSecond()>=0 && other.departureSecond()>=0){
                var start=new Window("车次",candidate.departureSecond(),candidate.departureSecond()+1);
                var otherStart=new Window("车次",other.departureSecond(),other.departureSecond()+1);
                if(overlap(candidate,start,other,otherStart))
                    throw new IllegalArgumentException("同车次在同一运营日已有相同发车时刻");
                // One train executes its jobs serially, including a late turnback.
                continue;
            }
            for(var a:own)for(var b:windows(other,routes.apply(other.route())))if(a.resource.equals(b.resource)&&overlap(candidate,a,other,b))
                throw new IllegalArgumentException("与班次 "+other.trainNumber()+" 的计划资源时间冲突："+a.resource);
        }
    }
    private static List<Window> windows(RailwayOperations.Service service,RailwayOperations.Route route){
        if(route==null || route.untimed())return List.of();var result=new ArrayList<Window>();var last=route.steps().getLast();
        long repeat=0;
        if(last.action()==RailwayOperations.Action.LOOP){
            long period=Math.max(service.minimumCycleInterval(),last.departureOffsetSeconds()-route.steps().get(last.loopTo()).offsetSeconds());
            repeat=service.maxCycles()==0?Long.MAX_VALUE/8:Math.max(0,service.maxCycles()-1L)*period;
        }
        long duration=Math.max(1,last.departureOffsetSeconds()+repeat);
        result.add(new Window("车次 "+CabNavigation.number(service.trainNumber()),service.departureSecond(),service.departureSecond()+duration));
        if(service.requiredVehicle()!=null)result.add(new Window("机车 "+service.requiredVehicle(),service.departureSecond(),service.departureSecond()+duration));
        for(var step:route.steps())if(step.action()==RailwayOperations.Action.ATTACH||step.action()==RailwayOperations.Action.DETACH){
            long start=service.departureSecond()+step.offsetSeconds(),end=service.departureSecond()+Math.max(step.departureOffsetSeconds()+1,step.offsetSeconds()+step.minimumDwell()+1)+repeat;
            for(UUID id:new UUID[]{step.vehicleEndId(),step.targetEndId()})if(id!=null)result.add(new Window("车辆端部 "+id,start,end));
        }
        return result;
    }
    private static boolean overlap(RailwayOperations.Service a,Window x,RailwayOperations.Service b,Window y){
        long minDelta=Math.floorDiv(x.start-y.end,DAY)+1,maxDelta=Math.floorDiv(x.end-y.start-1,DAY);
        for(int da=0;da<7;da++)if((a.operatingDays()&(1<<da))!=0)for(int db=0;db<7;db++)if((b.operatingDays()&(1<<db))!=0){
            long amin=first(a.effectiveDay(),da),amax=last(a.daily()?a.finalDay():a.effectiveDay(),da);
            long bmin=first(b.effectiveDay(),db),bmax=last(b.daily()?b.finalDay():b.effectiveDay(),db);
            if(amin>amax||bmin>bmax)continue;
            long lower=Math.max(minDelta,bmin-amax),upper=Math.min(maxDelta,bmax-amin);
            if(lower<=upper&&lower+Math.floorMod(db-da-Math.floorMod(lower,7),7)<=upper)return true;
        }
        return false;
    }
    private static long first(long day,int weekday){return day+Math.floorMod(weekday-Math.floorMod(day,7),7);}
    private static long last(long day,int weekday){return day-Math.floorMod(Math.floorMod(day,7)-weekday,7);}
}
