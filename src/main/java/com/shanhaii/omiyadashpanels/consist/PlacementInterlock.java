package com.shanhaii.omiyadashpanels.consist;

import jp.omiyalab.omiyasignals.OmiyaEvents;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.*;
import java.util.*;

/** Checks the live Signals model. It never changes signals, switch positions or existing routes. */
final class PlacementInterlock {
    private PlacementInterlock() { }
    static Set<String> check(ServerLevel level,List<AABB> boxes,Set<UUID> ownTrainTickets) {
        var service=OmiyaEvents.snapshotsFor(level.getServer());
        if(service==null)throw new IllegalStateException("信号与轨网快照尚未就绪，请稍后重试");
        var data=DispatchSavedData.get(level.getServer());
        String dimension=level.dimension().location().toString();
        var edges=new HashSet<String>();var groups=new HashSet<UUID>();
        for(var rows:service.signRails().values())for(var row:rows) {
            if(!dimension.equals(row.dimension()))continue;
            boolean hit=false;
            for(int i=1;i<row.points().size()&&!hit;i++) {
                var a=row.points().get(i-1);var b=row.points().get(i);
                var start=new Vec3(a.x(),a.y(),a.z());var end=new Vec3(b.x(),b.y(),b.z());
                for(var bounds:boxes)if(intersectsRail(bounds,start,end)){hit=true;break;}
            }
            if(hit) {
                edges.add(row.edgeId());
                try{groups.add(UUID.fromString(row.groupId()));}catch(IllegalArgumentException ignored){ }
            }
        }
        if(edges.isEmpty())throw new IllegalStateException("放车区域轨网尚未识别，请等待区块与轨网加载");
        if(com.shanhaii.omiyadashpanels.operations.shadow.RemoteFleet.reserved(level,edges))
            throw new IllegalStateException("股道已由远端列车占用或预留");
        for(var stop:data.emergencyStops())if(stop.active()&&dimension.equals(stop.dimension()))
            for(var box:boxes)if(box.inflate(stop.radius()).contains(stop.x(),stop.y(),stop.z()))
                throw new IllegalStateException("放车范围存在调度急停/施工保护，请先由调度处理");
        for(var group:groups)if(data.isSectionClosed(group)||data.isEmergencyGroup(group))
            throw new IllegalStateException("放车股道已封锁或处于紧急保护");
        for(var section:data.signalSections())if(!Collections.disjoint(section.edgeIds(),edges)) {
            if(section.closed()||data.isSectionClosed(section.id())||data.isRouteSectionLocked(section.id()))
                throw new IllegalStateException("放车股道闭塞已封锁或锁闭："+section.name());
        }
        for(var route:data.activeStationRoutes().values())
            if(!Collections.disjoint(route.pathEdgeIds(),edges)||!Collections.disjoint(route.crossingEdges(),edges))
                throw new IllegalStateException("放车股道与已办理进路冲突："+route.id());
        for(var train:service.physicalTrains()) {
            if(!dimension.equals(train.dimension())||ownTrainTickets.contains(train.ticketOwner()))continue;
            if(!Collections.disjoint(train.occupiedEdges(),edges))throw new IllegalStateException("放车股道已被实车占用："+train.name());
        }
        return Set.copyOf(edges);
    }
    static boolean intersectsRail(AABB box,Vec3 a,Vec3 b) {
        var band=new AABB(box.minX-.1,box.minY-1.5,box.minZ-.1,box.maxX+.1,box.maxY,box.maxZ+.1);
        return band.contains(a)||band.contains(b)||band.clip(a,b).isPresent();
    }
}
