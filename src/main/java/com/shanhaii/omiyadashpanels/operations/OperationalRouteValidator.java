package com.shanhaii.omiyadashpanels.operations;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.TrackEdge;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.rail.RailIds;
import net.minecraft.server.MinecraftServer;
import java.util.*;

/** Publishing resolves saved identities against the actual graph; never fills missing branches. */
public final class OperationalRouteValidator {
    public record Result(boolean valid,List<String> errors) {}
    public static Result validate(RailwayOperations.Route route,DispatchSavedData data) {
        return validate(route,data,1);
    }
    public static Result validate(RailwayOperations.Route route,DispatchSavedData data,double clockRate) {
        return validate(route, data, clockRate, null);
    }

    public static Result validate(RailwayOperations.Route route, DispatchSavedData data, double clockRate, MinecraftServer server) {
        List<String> errors=new ArrayList<>();
        if(route==null)return new Result(false,List.of("路径不存在"));
        Map<UUID,List<VehicleEnds.End>> ends = new HashMap<>();
        if (server != null && route.steps().stream().anyMatch(s -> s.vehicleEndId() != null)) {
            for (var level : server.getAllLevels()) {
                for (var end : VehicleEnds.all(level)) {
                    ends.computeIfAbsent(end.id(), key -> new ArrayList<>()).add(end);
                }
            }
        }
        Map<String,TrackEdge> edges=new HashMap<>();
        for(var graph:Create.RAILWAYS.trackNetworks.values()) for(var loc:graph.getNodes()) {
            var node=graph.locateNode(loc);if(node==null)continue;
            for(var edge:graph.getConnectionsFrom(node).values())edges.put(RailIds.edge(edge)+"|"+RailIds.node(edge.node1),edge);
        }
        String lastTo=null;TrackEdge previous=null;RailwayOperations.Step previousStep=null;long previousDeparture=0;
        for(int i=0;i<route.steps().size();i++) {
            var s=route.steps().get(i);String prefix="第 "+(i+1)+" 项：";
            var e=edges.get(s.edgeId()+"|"+s.fromNodeId());
            if(e==null){errors.add(prefix+"轨道不存在或未绑定");lastTo=null;previous=null;previousStep=null;continue;}
            String a=RailIds.node(e.node1),b=RailIds.node(e.node2),to;
            if(a.equals(s.fromNodeId()))to=b;else if(b.equals(s.fromNodeId()))to=a;
            else {errors.add(prefix+"行驶方向节点无效");lastTo=null;continue;}
            boolean same=previousStep!=null&&previousStep.edgeId().equals(s.edgeId());
            boolean reversed=previousStep!=null&&previousStep.action()==RailwayOperations.Action.REVERSE;
            double distance=0;
            if(same) {
                String expected=reversed?RailIds.node(previous.node2):previousStep.fromNodeId();
                if(!expected.equals(s.fromNodeId()))errors.add(prefix+"同轨道改变方向前必须换向停车");
                double start=reversed?1-previousStep.position():previousStep.position();
                distance=(s.position()-start)*e.getLength();
                if(distance<-.05)errors.add(prefix+"路径点位于前一作业点后方");
            }else if(previous!=null){
                if(!Objects.equals(lastTo,s.fromNodeId()))errors.add(prefix+"与前一轨道不连续");
                var travel=previous;
                if(reversed)travel=edges.get(previousStep.edgeId()+"|"+RailIds.node(previous.node2));
                if(travel==null||!OperationalPathfinder.canFollow(travel,e))errors.add(prefix+"轨道方向不可通行");
                distance=(reversed?previousStep.position():1-previousStep.position())*previous.getLength()+s.position()*e.getLength();
            }
            if(previousStep!=null&&distance>0){double maximum=Math.min(previousStep.speedLimit(),s.speedLimit())/3.6;
                if(maximum<=0||!route.untimed() && s.offsetSeconds()-previousDeparture+1e-6<distance/maximum*clockRate)errors.add(prefix+"计划运行时间短于轨道距离与限速允许的最小值");}

            if(!route.untimed() && s.offsetSeconds()<previousDeparture)errors.add(prefix+"到达早于上一项出发");
            if(!route.untimed() && s.departureOffsetSeconds()-s.offsetSeconds()<s.minimumDwell())errors.add(prefix+"计划停站短于最小停站时间");
            if(s.stationId()!=null) {
                var station=data.getStation(s.stationId());
                if(station==null) errors.add(prefix+"站点已删除");
                else {
                    if(s.trackId()!=null&&station.tracks().stream().noneMatch(t->t.id().equals(s.trackId())&&t.edgeIds().contains(s.edgeId())))errors.add(prefix+"股道引用与路径不符");
                    if(s.approachId()!=null&&station.approaches().stream().noneMatch(t->t.id().equals(s.approachId())))errors.add(prefix+"进路入口已删除");
                }
            } else if(s.action()==RailwayOperations.Action.STOP||s.action()==RailwayOperations.Action.ORIGIN||s.action()==RailwayOperations.Action.TERMINATE)
                errors.add(prefix+"停站作业必须绑定站点");
            if(s.action()==RailwayOperations.Action.ATTACH||s.action()==RailwayOperations.Action.DETACH){
                if(s.vehicleEndId()==null||s.targetEndId()==null||s.vehicleEndId().equals(s.targetEndId()))errors.add(prefix+"连解挂必须绑定两个不同车辆端部");
                else {
                    var own = ends.getOrDefault(s.vehicleEndId(), List.of());
                    var target = ends.getOrDefault(s.targetEndId(), List.of());
                    // An absent vehicle may simply be unloaded. Preserve its saved socket ID.
                    if (own.size() > 1 || target.size() > 1) errors.add(prefix+"端部标识重复，请重新绑定插座");
                    else if (!own.isEmpty() && !target.isEmpty()) {
                        var aEnd = own.getFirst();
                        var bEnd = target.getFirst();
                        if (aEnd.body() == null || bEnd.body() == null) errors.add(prefix+"端部尚未装配到物理车体");
                        else if (aEnd.body().equals(bEnd.body())) errors.add(prefix+"连解挂两端必须位于不同车体");
                        else if (aEnd.level() != bEnd.level() || !aEnd.level().dimension().equals(e.node1.getLocation().getDimension()))
                            errors.add(prefix+"连解挂两端必须与作业点位于同一维度");
                    }
                }
                if(s.minimumDwell()<5)errors.add(prefix+"连解挂至少预留 5 秒防溜确认时间");
            }
            if(s.action()==RailwayOperations.Action.LOOP && s.loopTo()>=0 && s.loopTo()<i){var target=route.steps().get(s.loopTo());
                if(!s.edgeId().equals(target.edgeId())||!s.fromNodeId().equals(target.fromNodeId())||Math.abs(s.position()-target.position())*e.getLength()>.75)errors.add(prefix+"循环末点须回到循环起点及行驶方向");}

            previous=e;previousStep=s;lastTo=s.action()==RailwayOperations.Action.REVERSE?s.fromNodeId():to;previousDeparture=s.departureOffsetSeconds();
        }
        return new Result(errors.isEmpty(),List.copyOf(errors));
    }
}
