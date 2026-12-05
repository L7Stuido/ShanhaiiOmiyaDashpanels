package com.shanhaii.omiyadashpanels.operations;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import com.shanhaii.omiyadashpanels.cab.*;
import jp.omiyalab.omiyasignals.SignalRuntimeAccess;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import moth.boxxed.panels.api.panel.AbstractPanelBlock;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import java.util.*;

public final class CabNavigation {
    private record Lock(UUID marker,String from) {}
    private static final Map<ServerLevel,Map<UUID,Lock>> LOCKS=new WeakHashMap<>();
    private static final Map<ServerLevel,Map<UUID,List<CabPackets.ParkingChoice>>> OPTIONS=new WeakHashMap<>();
    private static final Map<ServerLevel,Map<UUID,UUID>> CHOICES=new WeakHashMap<>();
    private static final Map<ServerLevel,Map<UUID,List<CabPackets.ServiceChoice>>> SERVICES=new WeakHashMap<>();
    public static CabPackets.ParkingOptions options(ServerLevel level,UUID cab){return new CabPackets.ParkingOptions(cab,OPTIONS.getOrDefault(level,Map.of()).getOrDefault(cab,List.of()),CHOICES.getOrDefault(level,Map.of()).get(cab),SERVICES.getOrDefault(level,Map.of()).getOrDefault(cab,List.of()));}
    public static boolean choose(ServerLevel level,UUID cab,UUID marker){
        if(marker!=null&&options(level,cab).choices().stream().noneMatch(c->c.id().equals(marker)))return false;
        var choices=CHOICES.computeIfAbsent(level,k->new HashMap<>());var locks=LOCKS.computeIfAbsent(level,k->new HashMap<>());
        if(marker==null){choices.remove(cab);locks.remove(cab);}else{choices.put(cab,marker);locks.put(cab,new Lock(marker,""));}return true;
    }
    public record Target(String name,double distance,long planned,UUID id) {}
    public record Sample(RailPosition position,Target parking,Target station,RailwayOperations.Run run,String unavailable) {}
    public static String number(String value){return value==null?"":value.strip().toUpperCase(Locale.ROOT);}
    public static RailwayOperations.Run matchingRun(ServerLevel level,String train) {
        if(number(train).isEmpty())return null;
        var matches=RailwayOperations.get(level.getServer()).runs().stream()
                .filter(r->number(r.trainNumber).equals(number(train))&&!Set.of("COMPLETE","CANCELLED").contains(r.state)).toList();
        return matches.size()==1?matches.getFirst():null;
    }
    public static RailwayOperations.Run matchingRun(ServerLevel level,TrainControlModule controller){
        return matchingRun(level,controller,null);
    }
    public static RailwayOperations.Run displayRun(ServerLevel level,TrainControlModule controller,String train) {
        return train.isEmpty()?null:matchingRun(level,controller,number(train));
    }
    private static RailwayOperations.Run matchingRun(ServerLevel level,TrainControlModule controller,String displayNumber){
        UUID id=((com.shanhaii.dashpanels.reverser.content.ModuleIdentity)(Object)controller).moduleId();
        var body=com.shanhaii.dashpanels.reverser.content.CouplingPanels.body(controller);
        if(body==null)return null;
        var runs=RailwayOperations.get(level.getServer()).runs();
        UUID vehicle=body.getUniqueId();
        var bound=runs.stream().filter(r->id.equals(r.controller)&&vehicle.equals(r.vehicle)
                && (displayNumber==null || displayNumber.equals(number(r.trainNumber)))
                && !Set.of("COMPLETE","CANCELLED").contains(r.state)).toList();
        if(bound.size()==1)return bound.getFirst();
        if(!bound.isEmpty() || runs.stream().anyMatch(r->body.getUniqueId().equals(r.vehicle) && r.controller!=null
                && !Set.of("COMPLETE","CANCELLED").contains(r.state)))return null;
        var legacy=runs.stream().filter(r->id.equals(r.controller) && r.vehicle==null
                && (displayNumber==null || displayNumber.equals(number(r.trainNumber)))
                && !Set.of("COMPLETE","CANCELLED").contains(r.state)).toList();
        if(!legacy.isEmpty()){
            var possible=legacy.stream().filter(r->r.requiredVehicle==null||vehicle.equals(r.requiredVehicle)).toList();
            if(possible.size()==1 && (vehicle.equals(possible.getFirst().requiredVehicle) || uniqueLoadedController(level,id)))
                return possible.getFirst();
        }
        var number=displayNumber==null?number(ControllerTrainIdentity.resolve(controller).number()):displayNumber;
        if(number.isEmpty())return null;
        var matches=RailwayOperations.get(level.getServer()).runs().stream().filter(r->r.controller==null
                && (r.requiredVehicle==null||r.requiredVehicle.equals(body.getUniqueId()))
                && (r.vehicle==null||r.vehicle.equals(body.getUniqueId())) && number.equals(number(r.trainNumber))
                && !Set.of("COMPLETE","CANCELLED").contains(r.state)).toList();
        return matches.size()==1?matches.getFirst():null;
    }
    private static boolean uniqueLoadedController(ServerLevel level,UUID id){
        int found=0;
        for(var world:level.getServer().getAllLevels())
            for(var panel:com.shanhaii.dashpanels.reverser.content.CouplingPanels.loaded(world))
                for(var m:panel.getModules().values())
                    if(m instanceof TrainControlModule && id.equals(((com.shanhaii.dashpanels.reverser.content.ModuleIdentity)m).moduleId()) && ++found>1)return false;
        return found==1;
    }
    private static RailPosition position(ServerLevel level, AbstractPanelBlockEntity panel, TrainControlModule controller) {
        var cabBinding=controller==null?null:com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.cab(controller);
        var facing=cabBinding!=null&&cabBinding.forward!=null?cabBinding.forward:panel.getBlockState().getValue(AbstractPanelBlock.FACING);
        var reverseControls=com.shanhaii.dashpanels.reverser.content.CouplingPanels.loaded(level).stream()
                .filter(p->p.getBlockState().getValue(AbstractPanelBlock.FACING)==panel.getBlockState().getValue(AbstractPanelBlock.FACING))
                .flatMap(p->p.getModules().values().stream())
                .filter(m->m instanceof com.shanhaii.dashpanels.reverser.content.KeyedReverserModule)
                .filter(m->Objects.equals(com.shanhaii.dashpanels.reverser.content.CouplingPanels.body(m),dev.ryanhcode.sable.Sable.HELPER.getContaining(panel)))
                .filter(m->controller==null||controller.autoReverser.get().isBlank()||m.getName().equals(controller.autoReverser.get())).toList();
        Integer sign=controller==null?null:com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.reverserSign(controller,com.shanhaii.dashpanels.reverser.traction.PhysicalTraction.cabModules(controller));
        if(sign!=null?sign<0:!reverseControls.isEmpty()&&reverseControls.stream().allMatch(m->((com.shanhaii.dashpanels.reverser.content.KeyedReverserModule)m).getPosition()<0))facing=facing.getOpposite();
        return RailPosition.sample(level,panel.getBlockPos(),facing,controller==null?0:controller.frontOffset.get());
    }
    private static String displayNumber(AbstractPanelBlockEntity panel,TrainControlModule controller) {
        if (controller!=null) return number(ControllerTrainIdentity.forDisplay(controller).number());
        var body=dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContaining(panel);
        if (body==null) return "";
        var responders=jp.omiyalab.omiyasignals.block.AtsResponderBlockEntity.LOADED.stream()
                .filter(r->r.active() && !r.isRemoved() && r.getLevel()==panel.getLevel()
                        && dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContaining(r)==body).toList();
        return responders.size()==1?number(responders.getFirst().trainNumber()):"";
    }
    public static Sample sample(ServerLevel level,UUID cab,AbstractPanelBlockEntity panel,TrainControlModule controller) {
        return sample(level,cab,panel,controller,displayNumber(panel,controller));
    }
    private static Sample sample(ServerLevel level,UUID cab,AbstractPanelBlockEntity panel,TrainControlModule controller,String train) {
        var run=controller==null?matchingRun(level,train):displayRun(level,controller,train);
        if(controller==null && run!=null){
            var body=dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContaining(panel);
            if(body==null || run.vehicle!=null && !run.vehicle.equals(body.getUniqueId())
                    || run.requiredVehicle!=null && !run.requiredVehicle.equals(body.getUniqueId()))run=null;
        }
        var position=position(level,panel,controller);
        if(position==null){OPTIONS.computeIfAbsent(level,k->new HashMap<>()).put(cab,List.of());CHOICES.computeIfAbsent(level,k->new HashMap<>()).remove(cab);return new Sample(null,null,null,run,"轨道定位不可用");}
        // While moving use actual travel direction; at rest the selected cab/reverser decides.
        if(position.speed()<-.1){var reversed=TrackPath.reversed(position);if(reversed!=null)position=reversed;}
        var signals=DispatchSavedData.get(level.getServer());var path=TrackPath.forward(position,200,signals);
        var markers=ParkingMarkers.get(level.getServer());Target parking=null;
        var locks=LOCKS.computeIfAbsent(level,k->new HashMap<>());var lock=locks.get(cab);
        if(lock!=null) {
            var marker=markers.get(lock.marker);Double distance=null;
            if(marker!=null) {
                distance=TrackPath.distance(path,marker.edgeId(),marker.fromNodeId(),marker.position(),true);
                if(distance==null){var reverse=TrackPath.reversed(position);if(reverse!=null){
                    var behindPath=TrackPath.forward(reverse,30,signals);
                    Double behind=TrackPath.distance(behindPath,marker.edgeId(),marker.fromNodeId(),marker.position(),false);
                    boolean sameDirection=behindPath.segments().stream().anyMatch(s->s.id().equals(marker.edgeId())&&!s.from().equals(marker.fromNodeId()));
                    if(sameDirection&&behind!=null&&behind>=0&&behind<=30)distance=-behind;
                }}
            }
            // A changed heading releases the target, even if the same marker lies nearby.
            if(marker!=null&&distance!=null&&distance>=-30&&distance<=200)
                parking=new Target(marker.name(),distance,0,marker.id());
            else locks.remove(cab);
        }
        var candidates=new ArrayList<CabPackets.ParkingChoice>();
        for(var marker:markers.all()) {
            if(!marker.dimension().equals(level.dimension().location().toString()))continue;
            Double distance=TrackPath.distance(path,marker.edgeId(),marker.fromNodeId(),marker.position(),true);
            if(distance!=null&&distance>=0&&distance<=200)candidates.add(new CabPackets.ParkingChoice(marker.id(),marker.name()+" · "+marker.purpose(),distance));
        }
        candidates.sort(Comparator.comparingDouble(CabPackets.ParkingChoice::distance));
        OPTIONS.computeIfAbsent(level,k->new HashMap<>()).put(cab,List.copyOf(candidates.stream().limit(32).toList()));
        if(parking==null){CHOICES.computeIfAbsent(level,k->new HashMap<>()).remove(cab);if(!candidates.isEmpty()){var first=candidates.getFirst();parking=new Target(first.name(),first.distance(),0,first.id());}}
        if(parking!=null)locks.put(cab,new Lock(parking.id,jp.omiyalab.omiyasignals.rail.RailIds.node(position.edge().node1)));
        if(parking!=null&&Math.abs(parking.distance())<=.75&&RailwayOperations.stopped(position.speed()))parking=new Target(parking.name()+" · 已停稳",parking.distance(),parking.planned(),parking.id());
        Target station=null;
        var ahead=TrackPath.forward(position,100000,signals);
        if(run!=null)for(int i=run.step;i<run.route.steps().size();i++) {
            var step=run.route.steps().get(i);
            if(step.action()!=RailwayOperations.Action.STOP&&step.action()!=RailwayOperations.Action.TERMINATE)continue;
            var stop=step.stationId()==null?null:signals.getStation(step.stationId());
            Double distance=TrackPath.distance(ahead,step.edgeId(),step.fromNodeId(),step.position(),true);
            if(distance!=null&&distance>=-30 && (stop!=null||!step.station().isBlank()))
                station=new Target(stop!=null?stop.name():step.station(),distance,!run.hasTimetable()?0:run.departure+run.cycleOffset+step.offsetSeconds(),step.stationId());
            break;
        }
        if(run==null&&!number(train).isEmpty())for(var timetable:signals.timetable()) {
            if(!timetable.enabled()||!number(timetable.trainNumber()).equals(number(train)))continue;
            var stop=signals.getStation(timetable.stationId());if(stop==null)continue;
            if(signals.routesForStation(stop.id()).stream().noneMatch(r->r.approachId().equals(timetable.approachId())&&r.trackId().equals(timetable.trackId())))continue;
            var track=stop.tracks().stream().filter(t->t.id().equals(timetable.trackId())).findFirst().orElse(null);if(track==null)continue;
            for(var segment:ahead.segments())if(track.edgeIds().contains(segment.id())) {
                double distance=Math.max(0,segment.startDistance());
                if(station==null||distance<station.distance)station=new Target(stop.name(),distance,0,stop.id());break;
            }
        }
        return new Sample(position,parking,station,run,path.ambiguous()?"前方道岔方向未确定":"");
    }
    private static TrainControlModule controller(ServerLevel level,CabBindings.Cab cab){
        TrainControlModule found=null;
        for(var ref:cab.panels)if(SableDashpanelsAccess.findBlockEntity(level,ref.pos()) instanceof AbstractPanelBlockEntity p)
            for(var m:p.getModules().values())if(m instanceof TrainControlModule c){
                if(found!=null)return null;
                found=c;
            }
        return found;
    }
    private static List<RailwayOperations.Candidate> candidates(ServerLevel level,TrainControlModule c,String train){
        if(train.isEmpty()||c==null||!c.isTransmitter()||c.status()!=TrainControlModule.TRANSMITTING||c.automatic())return List.of();
        var body=com.shanhaii.dashpanels.reverser.content.CouplingPanels.body(c);
        return body==null?List.of():RailwayOperations.get(level.getServer()).candidates(train,body.getUniqueId()).stream()
                .filter(candidate->train.equals(number(candidate.number()))).toList();
    }
    public static void selectService(ServerLevel level,CabBindings.Cab cab,UUID choice){
        var c=controller(level,cab);
        if(c==null)return;
        for(var candidate:candidates(level,c,displayNumber(c.parentBlockEntity,c)))if(candidate.id().equals(choice)){
            var ops=RailwayOperations.get(level.getServer());var run=ops.select(candidate);
            if(run!=null){
                run.controller=((com.shanhaii.dashpanels.reverser.content.ModuleIdentity)(Object)c).moduleId();
                run.vehicle=cab.body;run.dimension=level.dimension().location().toString();ops.setDirty();
            }
            return;
        }
    }
    public static List<CabTelemetry.Row> rows(ServerLevel level,CabBindings.Cab cab) {
        var ops=RailwayOperations.get(level.getServer());long now=(long)ops.seconds();
        var clock=text("clock","当前运行时间",time(now));
        var controller=controller(level,cab);
        AbstractPanelBlockEntity panel=controller==null?null:controller.parentBlockEntity;
        if(panel==null)for(var ref:cab.panels)if(SableDashpanelsAccess.findBlockEntity(level,ref.pos()) instanceof AbstractPanelBlockEntity p){panel=p;break;}
        String train=panel==null?"":displayNumber(panel,controller);
        var choices=candidates(level,controller,train).stream().map(c->new CabPackets.ServiceChoice(c.id(),c.number()+" · "+c.route()+" · "+time(c.departure()))).toList();
        SERVICES.computeIfAbsent(level,k->new HashMap<>()).put(cab.id,choices);
        if(panel==null){OPTIONS.computeIfAbsent(level,k->new HashMap<>()).put(cab.id,List.of());return List.of(clock);}
        var sample=sample(level,cab.id,panel,controller,train);

        var displayRun=sample.run;
        if(displayRun==null && controller!=null && !train.isEmpty() && cab.body!=null){
            var deskId=((com.shanhaii.dashpanels.reverser.content.ModuleIdentity)(Object)controller).moduleId();
            displayRun=ops.runs().stream().filter(r->"COMPLETE".equals(r.state)&&train.equals(number(r.trainNumber))&&deskId.equals(r.controller)&&Objects.equals(cab.body,r.vehicle))
                    .max(Comparator.comparingLong(r->r.lastObserved)).orElse(null);
        }
        var view=controller==null?null:com.shanhaii.dashpanels.reverser.content.TrainControlNetwork.view(level,controller);
        var atsDesk=view!=null&&view.transmitter()!=null?view.transmitter():controller;
        var signal=atsDesk==null?SignalRuntimeAccess.provider().sampleTrain(level,panel.getBlockPos()):DeskDisplaySync.signal(level,atsDesk);
        String ats=atsDesk==null?"无总控":!atsDesk.atsEnabled()?"ATS 已关闭":atsDesk.internalAts()?atsDesk.protection.description():"外置 ATS 接线";
        return List.of(row("parking","停车对标",sample.parking,sample.unavailable.isEmpty()?"前方 200 m 无停车标":sample.unavailable),
                stationRow(sample,now,level.getServer().overworld().getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DAYLIGHT)?ops.clockRate():0),
                text("signal","信号",signal==null?"不可用":"信号代码 "+signal.power()),
                text("timetable","运行时刻表",train.isEmpty()?"无车次":displayRun==null?(choices.isEmpty()?"未绑定运行实例":"在 F8 时刻表属性中选择班次"):timetable(displayRun,now)),
                clock,text("ats","车载 ATS-S",ats));
    }
    public static String timetable(RailwayOperations.Run r,long now){
        var step=r.route.steps().get(r.step);
        String action=switch(step.action()){case ORIGIN->"始发";case STOP->"停车";case PASS->"通过";case REVERSE->"折返";case ATTACH->"连挂";case DETACH->"解编";case TERMINATE->"终到";case LOOP->"循环";};
        var lines=new ArrayList<String>();
        lines.add(r.trainNumber+" · "+(r.step+1)+"/"+r.route.steps().size()+" "+action+" "+step.station());
        if(r.hasTimetable())lines.add("计划到 "+time(r.plannedArrival())+"  发 "+time(r.plannedDeparture()));
        if(r.arrived>=0){
            lines.add("实到 "+time(r.arrived)+(!r.hasTimetable()?"":"  "+deviation(r.arrived-r.plannedArrival())));
            if(r.hasTimetable() || r.route.untimed()){
                long wait=r.earliestDeparture()-now;
                lines.add(wait>0?"等待发车 "+wait+" 秒":r.route.untimed()?"已满足停站时间":"已到发车时刻");
            }
        }
        if(!r.actual.isEmpty()){
            var last=r.actual.getLast();var completed=r.route.steps().get(last.step());
            lines.add(completed.action()==RailwayOperations.Action.TERMINATE?"终到 "+completed.station()+" 实到 "+time(last.arrived())
                    :"上次 "+completed.station()+" 实到 "+time(last.arrived())+"  实发 "+time(last.departed()));
            if(r.hasTimetable() && last.cycle()==r.cycle)
                lines.add(deviation(last.departed()-(r.departure+r.cycleOffset+(completed.action()==RailwayOperations.Action.TERMINATE?completed.offsetSeconds():completed.departureOffsetSeconds()))));
        }
        if(!r.reason.isBlank())lines.add(r.reason);
        return String.join("\n",lines);
    }
    private static String deviation(long delta){return delta==0?"正点":(delta>0?"晚点 ":"早点 ")+Math.abs(delta)+" 秒";}
    public static long estimatedArrival(long now,double distance,double speed,double rate){
        return now+(long)Math.ceil(distance/Math.abs(speed)*rate);
    }
    private static CabTelemetry.Row stationRow(Sample sample,long now,double rate){
        var target=sample.station;if(target==null)return row("next_station","下一站",null,sample.unavailable.isBlank()?"无已确定的同车次进路":sample.unavailable);
        String label=target.name;
        if(target.planned>0)label+="\n计划 "+time(target.planned);
        if(sample.position!=null&&Math.abs(sample.position.speed())>.5&&rate>0&&target.distance>0)
            label+="\n预计 "+time(estimatedArrival(now,target.distance,sample.position.speed(),rate));
        return new CabTelemetry.Row("system/next_station","下一站",Component.literal(label),List.of(new CabTelemetry.Reading("",target.distance,"m",0,100000)),appearance("next_station",true));
    }
    public record StopDisplay(String station, String track, String distance) {
        public static final StopDisplay EMPTY = new StopDisplay("无下一停车站", "—", "—");
    }

    public static StopDisplay nextStop(ServerLevel level, TrainControlModule controller) {
        var run = displayRun(level,controller,displayNumber(controller.parentBlockEntity,controller));
        if (run == null) return StopDisplay.EMPTY;
        var signals = DispatchSavedData.get(level.getServer());
        for (int i = run.step; i < run.route.steps().size(); i++) {
            var step = run.route.steps().get(i);
            if (step.action() != RailwayOperations.Action.STOP && step.action() != RailwayOperations.Action.TERMINATE) continue;
            var station = step.stationId() == null ? null : signals.getStation(step.stationId());
            String name = station == null ? step.station() : station.name();
            String track = station == null ? "—" : station.tracks().stream().filter(t -> t.id().equals(step.trackId()))
                    .map(t -> t.name()).filter(n -> !n.isBlank()).findFirst().orElse("—");
            Double remaining = null;
            if (i == run.step && run.distanceKnown && run.distanceStep == i && run.distanceCycle == run.cycle) {
                remaining = run.remaining;
            } else {
                var position = position(level, controller.parentBlockEntity, controller);
                if (position != null && position.speed() < -.1) position = TrackPath.reversed(position);
                if (position != null) remaining = TrackPath.distance(TrackPath.forward(position, 100000, signals),
                        step.edgeId(), step.fromNodeId(), step.position(), true);
            }
            return new StopDisplay(name.isBlank() ? "未命名站" : name, track,
                    remaining == null || !Double.isFinite(remaining) ? "—" : Math.round(remaining) + " m");
        }
        return StopDisplay.EMPTY;
    }
    public static String time(long seconds){long day=Math.floorDiv(seconds,86400);long t=Math.floorMod(seconds,86400);return (day>0?"D"+(day+1)+" ":"")+String.format(Locale.ROOT,"%02d:%02d:%02d",t/3600,t/60%60,t%60);}
    private static CabTelemetry.Row row(String id,String title,Target target,String unavailable) {
        return new CabTelemetry.Row("system/"+id,title,Component.literal(target==null?unavailable:target.name),target==null?List.of():List.of(new CabTelemetry.Reading("",target.distance,"m",-30,200)),appearance(id,target!=null));
    }
    private static CabTelemetry.Row text(String id,String title,String value){return new CabTelemetry.Row("system/"+id,title,Component.literal(value),List.of(),appearance(id,true));}
    private static CabTelemetry.Appearance appearance(String id,boolean ready){return new CabTelemetry.Appearance(ResourceLocation.parse("reverser_addon:navigation_"+id),false,0,0,0,true,ready,false,0);}
}
