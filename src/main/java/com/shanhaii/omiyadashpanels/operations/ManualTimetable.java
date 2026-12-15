package com.shanhaii.omiyadashpanels.operations;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.traction.PhysicalTraction;
import com.shanhaii.omiyadashpanels.crew.CrewService;
import com.simibubi.create.content.trains.graph.TrackEdge;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.rail.RailIds;
import moth.boxxed.panels.api.panel.AbstractPanelBlock;
import net.minecraft.server.level.ServerLevel;
import java.util.*;

/** Observations from the driver's axle advance the same run and action IDs used by automatic driving. */
public final class ManualTimetable {
    private record Approach(UUID action,UUID desk,long tick,double distance){}
    private static final Map<RailwayOperations.Run,Approach> approaches=new WeakHashMap<>();
    static void forget(RailwayOperations.Run run){approaches.remove(run);}
    public static boolean occupied(ServerLevel level,TrainControlModule c){
        var cab=PhysicalTraction.cab(c);
        return cab!=null&&level.players().stream().anyMatch(p->p.isAlive()&&!p.isSpectator()
                &&cab.seat.equals(com.shanhaii.omiyadashpanels.cab.CabBindings.occupiedSeat(p)));
    }
    static void observe(ServerLevel level,RailwayOperations ops,RailwayOperations.Run run,TrainControlModule c){
        if(run.paused||Set.of("COMPLETE","CANCELLED","FAULT","EMERGENCY").contains(run.state)){forget(run);return;}
        var cab=PhysicalTraction.cab(c);
        var facing=cab!=null&&cab.forward!=null?cab.forward:c.parentBlockEntity.getBlockState().getValue(AbstractPanelBlock.FACING);
        var sign=PhysicalTraction.reverserSign(c,PhysicalTraction.cabModules(c));
        if(sign!=null&&sign<0)facing=facing.getOpposite();
        var p=RailPosition.sample(level,c.getParentPos(),facing,c.frontOffset.get());
        if(p==null||!p.vehicle().equals(run.vehicle)){
            forget(run);run.distanceKnown=false;
            AutomaticDriving.state(ops,run,"MANUAL","等待本车轨道定位");return;
        }
        if(p.speed()<=-RailwayOperations.STOPPED_SPEED)p=TrackPath.reversed(p);
        if(p==null){forget(run);return;}
        var step=run.route.steps().get(run.step);
        var data=DispatchSavedData.get(level.getServer());
        var platform=step.passengerReversal()?null:platform(data,step);
        if(observePlatformStop(ops,run,p,platform,false)){
            // A late train may advance immediately, before the driver has opened the doors.
            CrewService.manualArrival(level,run,facing,sign==null || sign==0);
            if(run.departureDue((long)ops.seconds()))ops.completeAction(run.id,run.actionId(),run.step);
            forget(run);
            return;
        }
        double speed=Math.abs(p.speed());
        boolean reverseDeparture=run.arrived>=0 && step.action()==RailwayOperations.Action.REVERSE;
        // On departure from a reversing stop, measure the axle in its original arrival orientation.
        var ahead=TrackPath.forward(p,100000,data);
        if(c.atsEnabled() && c.internalAts()) warnApproachingStop(c,run,p,ahead,ops);
        Double distance=distance(p,data,step,ahead);
        if(reverseDeparture && distance==null){
            var inbound=TrackPath.reversed(p);
            if(inbound!=null)distance=distance(inbound,data,step);
        }
        long tick=level.getGameTime();
        var desk=((ModuleIdentity)(Object)c).moduleId();
        var previous=approaches.remove(run);
        boolean continuous=previous!=null&&previous.action.equals(run.actionId())&&previous.desk.equals(desk)&&previous.tick+1==tick;
        run.lastSpeed=speed;run.lastObserved=(long)ops.seconds();run.distanceKnown=distance!=null;
        if(distance==null){AutomaticDriving.state(ops,run,"MANUAL","等待目标股道及行车方向匹配");return;}
        run.remaining=distance;run.distanceCycle=run.cycle;run.distanceStep=run.step;
        approaches.put(run,new Approach(run.actionId(),desk,tick,distance));
        long now=(long)ops.seconds();
        boolean moving=!RailwayOperations.stopped(speed);
        boolean atTarget=platform==null && Math.abs(distance)<=.75&&onPlatform(data,step,p.edge());
        boolean ready=false;
        if(step.action()==RailwayOperations.Action.PASS){
            ready=continuous&&crossed(previous.distance,distance,speed);
        }else{
            if(atTarget&&!moving && run.arrived<0){run.arrived=now;ops.setDirty();}
            if(atTarget&&!moving){
                CrewService.manualArrival(level,run,facing,sign==null || sign==0);
                if(!run.actionId().equals(run.manualArrivalAction)){
                    run.manualArrivalAction=run.actionId();ops.setDirty();
                }
            }
            if(run.arrived>=0){
                boolean leaving=moving&&continuous&&distance<-.75&&previous.distance>=-.75&&distance<previous.distance;
                boolean reversing=reverseDeparture&&moving&&continuous&&distance>.75&&previous.distance<=.75&&distance>previous.distance
                        &&distance(p,data,step)==null;
                switch(step.action()){
                    case TERMINATE -> ready=atTarget&&!moving && (!run.route.untimed() || run.departureDue(now));
                    case ATTACH, DETACH -> {
                        if(atTarget&&!moving&&AutomaticCoupling.manualWorkComplete(level,run,step)){
                            if(!run.manualWorkDone){run.manualWorkDone=true;ops.setDirty();}
                        }
                        ready=run.manualWorkDone&&leaving;
                    }
                    case REVERSE -> ready=reversing;
                    default -> ready=leaving;
                }
            }
        }
        if(moving && run.route.untimed() && run.arrived>=0 && !run.departureDue(now)){
            run.arrived=-1;run.manualArrivalAction=null;ready=false;ops.setDirty();
        }
        String reason=run.arrived<0?(distance<-.75?"已越过目标，未记到达":"按表行驶"):run.departureDue(now)?"已到发车条件，等待实际驶离":"已到达，等待发车时间或最短停站";
        AutomaticDriving.state(ops,run,"MANUAL",reason);
        if(ready){ops.completeAction(run.id,run.actionId(),run.step);forget(run);}
    }
    private static void warnApproachingStop(TrainControlModule cab, RailwayOperations.Run run, RailPosition p,
                                            TrackPath.Scan ahead, RailwayOperations ops) {
        int index = run.step;
        while (index < run.route.steps().size() && run.route.steps().get(index).action()==RailwayOperations.Action.PASS) index++;
        if (index==run.route.steps().size() || index==run.step && run.arrived>=0) return;
        var stop = run.route.steps().get(index);
        if (stop.action()==RailwayOperations.Action.ORIGIN || stop.action()==RailwayOperations.Action.LOOP
                || stop.stationId()==null && stop.station().isBlank()) return;
        var action = run.actionId(index);
        if (action.equals(run.warnedStop)) return;
        var path = new ArrayList<TrackEdge>();
        for (var segment : ahead.segments()) {
            path.add(segment.edge());
            if (!segment.id().equals(stop.edgeId()) || !segment.from().equals(stop.fromNodeId())) continue;
            if (segment.distance(stop.position(),stop.fromNodeId())<=0) return;
            if (jp.omiyalab.omiyasignals.SignalRuntimeAccess.provider().withinOneSection(path,
                    p.position()/p.edge().getLength(),stop.position())) {
                var station = stop.stationId()==null ? null : DispatchSavedData.get(cab.parentBlockEntity.getLevel().getServer()).getStation(stop.stationId());
                cab.protection.approachingStop(station==null ? stop.station() : station.name(),stop.stationId(),stop.trackId(),
                        stop.edgeId(),stop.edgeId().startsWith(stop.fromNodeId()+"~")?stop.position():1-stop.position(),segment.edge().getLength());
                cab.parentBlockEntity.setChanged();
                run.warnedStop=action;
                ops.setDirty();
            }
            return;
        }
    }
    private static boolean crossed(double before,double after,double speed){
        return before>=0 && after<=0 && before>after && speed>=.05 && before-after<=Math.max(2,speed*.1+1);
    }
    static jp.omiyalab.omiyasignals.model.StationTrack platform(DispatchSavedData data,RailwayOperations.Step step){
        if(!step.passengerReversal() && step.action()!=RailwayOperations.Action.STOP && step.action()!=RailwayOperations.Action.ORIGIN
                && !(step.action()==RailwayOperations.Action.TERMINATE && step.doorSide()!=RailwayOperations.DoorSide.NONE))return null;
        var station=step.stationId()==null?null:data.getStation(step.stationId());
        if(station==null)return null;
        if(step.trackId()!=null)return station.tracks().stream().filter(t->t.id().equals(step.trackId())).findFirst().orElse(null);
        // Older itineraries may store the surveyed point but no platform UUID.
        if(step.edgeId().isEmpty() || step.fromNodeId().isEmpty())return null;
        double fraction=step.edgeId().startsWith(step.fromNodeId()+"~")?step.position():1-step.position();
        var matches=station.tracks().stream().filter(t->t.contains(step.edgeId(),fraction,fraction)).toList();
        return matches.size()==1?matches.getFirst():null;
    }

    static boolean atPlatform(RailPosition position,jp.omiyalab.omiyasignals.model.StationTrack track){
        if(track==null)return false;
        double fraction=RailIds.fraction(position.edge(),position.position());
        return track.contains(RailIds.edge(position.edge()),fraction,fraction);
    }

    static boolean observePlatformStop(RailwayOperations ops,RailwayOperations.Run run,RailPosition position,
                                       jp.omiyalab.omiyasignals.model.StationTrack track,boolean automatic){
        if(!atPlatform(position,track) || !RailwayOperations.stopped(position.speed()))return false;
        long now=(long)ops.seconds();
        if(run.arrived<0){run.arrived=now;ops.setDirty();}
        run.remaining=0;run.lastSpeed=Math.abs(position.speed());run.lastObserved=now;
        run.distanceStep=run.step;run.distanceCycle=run.cycle;run.distanceKnown=true;
        AutomaticDriving.state(ops,run,automatic?"DWELL":"MANUAL","已在 "+track.name()+" 停妥，等待发车条件");
        if(automatic && run.departureDue(now) && run.route.steps().get(run.step).doorSide()==RailwayOperations.DoorSide.NONE)
            ops.completeAction(run.id,run.actionId(),run.step);
        return true;
    }
    private static boolean onPlatform(DispatchSavedData signals,RailwayOperations.Step step,TrackEdge current){
        if(step.trackId()==null)return true;
        var station=step.stationId()==null?null:signals.getStation(step.stationId());
        return station!=null&&station.tracks().stream().anyMatch(t->t.id().equals(step.trackId())&&t.edgeIds().contains(RailIds.edge(current)));
    }
    private static Double distance(RailPosition p,DispatchSavedData signals,RailwayOperations.Step step){
        return distance(p,signals,step,TrackPath.forward(p,100000,signals));
    }
    private static Double distance(RailPosition p,DispatchSavedData signals,RailwayOperations.Step step,TrackPath.Scan ahead){
        Double d=TrackPath.distance(ahead,step.edgeId(),step.fromNodeId(),step.position(),true);
        if(d!=null)return d;
        var reverse=TrackPath.reversed(p);
        if(reverse==null)return null;
        for(var segment:TrackPath.forward(reverse,35,signals).segments())
            if(segment.id().equals(step.edgeId())&&!segment.from().equals(step.fromNodeId()))
                return -segment.distance(step.position(),step.fromNodeId());
        return null;
    }
}

