package com.shanhaii.omiyadashpanels.operations;

import com.omiyaplus.railx.platform.door.*;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.*;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.*;
import jp.omiyalab.omiyasignals.rail.RailIds;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Optional server-side bridge to the actual RailX platform door groups and their collision latches. */
public final class RailxPlatformDoors {
    private record Rail(UUID track,Vec3 a,Vec3 b,boolean oriented) {}
    private record Match(UUID track,RailwayOperations.DoorSide side,double distance) {}
    private RailxPlatformDoors(){}

    static void bind(ServerLevel level,RailwayOperations ops,RailwayOperations.Run run){
        var selected=matching(level,run.route.steps().get(run.step));
        for(var id:selected.keySet()){
            if(ops.runs().stream().anyMatch(r->r!=run && r.platformDoorControls!=null && r.platformDoorControls.containsKey(id)))
                throw new IllegalStateException("该站台屏蔽门正在服务另一班列车");
        }
        run.platformDoorControls=selected;ops.setDirty();
    }

    /** Observe existing doors without claiming a group or changing its inputs. */
    public static Set<UUID> observe(ServerLevel level,RailwayOperations.Step step){
        return TimetableDoors.PLATFORM_DOORS ? Set.copyOf(matching(level,step).keySet()) : Set.of();
    }

    private static Map<UUID,Integer> matching(ServerLevel level,RailwayOperations.Step step){
        var signals=DispatchSavedData.get(level.getServer());
        var berth=ManualTimetable.platform(signals,step);
        var station=step.stationId()==null?null:signals.getStation(step.stationId());
        var selected=new LinkedHashMap<UUID,Integer>();
        var data=DoorData.get(level);
        if(berth!=null && station!=null && station.dimension().equals(level.dimension().location().toString()) && !data.groups.isEmpty()){
            var rails=rails(station,berth,step);
            for(var group:data.groups.values()){
                int matches=0;
                for(var door:group.doors){
                    if(!station.coversSegment(door.origin.x,door.origin.z,door.origin.x,door.origin.z))continue;
                    var match=nearest(door,rails,berth);
                    if(match!=null && berth.id().equals(match.track) && (step.doorSide()==RailwayOperations.DoorSide.BOTH || match.side==step.doorSide()))matches++;
                }
                if(matches==0)continue;
                if(matches!=group.doors.size())throw new IllegalStateException("屏蔽门组跨越股道、开门侧或站界，请按站台侧拆分门组");
                selected.put(group.id,group.manual);
            }
        }
        return selected;
    }

    private static List<Rail> rails(StationZone station,StationTrack berth,RailwayOperations.Step step){
        var rails=new ArrayList<Rail>();
        var wanted=new HashSet<String>();
        for(var track:station.tracks())wanted.addAll(track.edgeIds());
        for(var graph:Create.RAILWAYS.trackNetworks.values()){
            var edges=new HashMap<String,TrackEdge>();
            TrackEdge marker=null;
            for(var loc:graph.getNodes()){
                if(loc.getDimension()==null || !station.dimension().equals(loc.getDimension().location().toString()))continue;
                for(var edge:graph.getConnectionsFrom(graph.locateNode(loc)).values()){
                    String id=RailIds.edge(edge);
                    if(wanted.contains(id))edges.putIfAbsent(id,edge);
                    if(id.equals(step.edgeId()) && RailIds.node(edge.node1).equals(step.fromNodeId()))marker=edge;
                }
            }
            var directions=new HashMap<String,TrackEdge>();
            var queue=new ArrayDeque<TrackEdge>();
            if(marker!=null)queue.add(marker);
            while(!queue.isEmpty()){
                var e=queue.remove();
                if(directions.putIfAbsent(RailIds.edge(e),e)!=null)continue;
                for(var next:graph.getConnectionsFrom(e.node2).values())
                    if(berth.edgeIds().contains(RailIds.edge(next)) && OperationalPathfinder.canFollow(e,next))queue.add(next);
                for(var back:graph.getConnectionsFrom(e.node1).values()){
                    var before=graph.getConnectionsFrom(back.node2).get(back.node1);
                    if(before!=null && berth.edgeIds().contains(RailIds.edge(before)) && OperationalPathfinder.canFollow(before,e))queue.add(before);
                }
            }
            for(var track:station.tracks())for(String id:track.edgeIds()){
                var edge=directions.getOrDefault(id,edges.get(id));if(edge==null)continue;
                var spans=track.spans().isEmpty()?List.of(new StationTrack.Span(id,0,1)):track.spans();
                for(var span:spans)if(id.equals(span.edgeId())){
                    double lo=Math.min(span.start(),span.end()),hi=Math.max(span.start(),span.end());
                    if(!id.startsWith(RailIds.node(edge.node1)+"~")){double end=1-lo;lo=1-hi;hi=end;}
                    int samples=edge.isTurn()?Math.max(1,(int)Math.ceil((hi-lo)*edge.getLength()/2)):1;
                    Vec3 a=edge.getPosition(graph,lo);
                    for(int i=1;i<=samples;i++){
                        Vec3 b=edge.getPosition(graph,lo+(hi-lo)*i/samples);
                        rails.add(new Rail(track.id(),a,b,directions.containsKey(id)));a=b;
                    }
                }
            }
        }
        return rails;
    }

    private static Match nearest(DoorInstance door,List<Rail> rails,StationTrack berth){
        Match best=null;double other=Double.POSITIVE_INFINITY;
        for(var rail:rails){
            var delta=rail.b.subtract(rail.a);
            if(delta.lengthSqr()<1e-8)continue;
            var forward=delta.normalize();
            if(Math.abs(forward.dot(door.along))<.70)continue;
            var offset=door.origin.subtract(rail.a);
            double t=offset.dot(delta)/delta.lengthSqr();
            if(t<-.02/delta.length() || t>1+.02/delta.length())continue;
            var gap=offset.subtract(delta.scale(Math.clamp(t,0,1)));
            if(Math.abs(gap.y)>4 || gap.horizontalDistanceSqr()>64)continue;
            double d=gap.length();
            if(!berth.id().equals(rail.track)){other=Math.min(other,d);continue;}
            if(best==null || d<best.distance){
                // Facing south, east is on the left in Minecraft world coordinates.
                var side=forward.z*gap.x-forward.x*gap.z>0?RailwayOperations.DoorSide.LEFT:RailwayOperations.DoorSide.RIGHT;
                best=new Match(rail.track,rail.oriented?side:null,d);
            }
        }
        if(best==null || other<best.distance-.05)return null;
        if(other<=best.distance+.05 || best.side==null)throw new IllegalStateException("无法唯一确定屏蔽门所属股道或行车方向");
        return best;
    }

    static boolean obstructed(ServerLevel level,RailwayOperations.Run run){
        if(run.platformDoorControls==null || run.platformDoorControls.isEmpty())return false;
        var data=DoorData.get(level);
        return run.platformDoorControls.keySet().stream().map(id->group(data,id)).flatMap(g->g.doors.stream()).anyMatch(d->d.motion.blocked);
    }

    public static boolean fullyOpen(ServerLevel level,RailwayOperations.Run run){
        return run.platformDoorControls==null || fullyOpen(level,run.platformDoorControls.keySet());
    }

    public static boolean fullyOpen(ServerLevel level,Set<UUID> groups){
        if(groups.isEmpty())return true;
        var data=DoorData.get(level);
        for(var id:groups){
            var group=group(data,id);
            if(!group.powered || group.doors.stream().anyMatch(d->!d.motion.open || d.motion.blocked || d.motion.moving() || d.motion.phase<1-1e-6))return false;
        }
        return true;
    }

    static boolean command(ServerLevel level,RailwayOperations.Run run,boolean open){
        if(run.platformDoorControls==null || run.platformDoorControls.isEmpty())return true;
        var data=DoorData.get(level);boolean sealed=true;
        for(var id:run.platformDoorControls.keySet()){
            var g=group(data,id);
            set(data,g,open?1:0);
            if(g.powered || g.doors.stream().anyMatch(d->d.motion.open || d.motion.blocked || d.motion.phase>1e-6))sealed=false;
        }
        return sealed;
    }

    static void release(ServerLevel level,RailwayOperations.Run run){
        if(run.platformDoorControls==null || run.platformDoorControls.isEmpty())return;
        var data=DoorData.get(level);
        for(var entry:run.platformDoorControls.entrySet()){
            var g=group(data,entry.getKey());
            if(entry.getValue()<0 && g.inputs.keySet().stream().anyMatch(p->!level.hasChunkAt(p) || level.hasNeighborSignal(p)))
                throw new IllegalStateException("站台屏蔽门仍有红石开门请求或节点未加载，等待发车");
        }
        run.platformDoorControls.forEach((id,prior)->set(data,group(data,id),prior<0?-1:0));
    }

    private static DoorGroup group(DoorData data,UUID id){
        var g=data.groups.get(id);
        if(g==null || g.suspended || g.doors.isEmpty())throw new IllegalStateException("已绑定的站台屏蔽门组缺失或暂停");
        return g;
    }
    private static void set(DoorData data,DoorGroup group,int mode){
        if(group.manual==mode)return;
        group.manual=mode;data.signalsDirty=true;data.changed(group);
    }
}
