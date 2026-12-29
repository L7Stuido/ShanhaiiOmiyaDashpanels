package com.shanhaii.omiyadashpanels.operations;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.content.*;
import com.simibubi.create.content.trains.graph.TrackEdge;
import dev.ryanhcode.sable.Sable;
import jp.omiyalab.omiyasignals.OmiyaEvents;
import jp.omiyalab.omiyasignals.compat.PhysicalTrainView;
import jp.omiyalab.omiyasignals.rail.RailSnapshotService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.world.chunk.*;
import java.util.*;

/** Run-owned tickets are independent of player presence and the general Signals loading preference. */
public final class OperationalChunkTickets {
    private static final TicketController TICKETS=new TicketController(ReverserAddon.path("operations"),(level,helper)->{
        // Reconcile from authoritative Run records on the first server tick, never resurrect orphaned tickets.
        helper.getBlockTickets().keySet().forEach(helper::removeAllTickets);helper.getEntityTickets().keySet().forEach(helper::removeAllTickets);
    });
    private record Key(ServerLevel level,UUID run){}
    private static final Map<Key,Set<Long>> ACTIVE=new HashMap<>();
    private record Approach(long tick,String train,Set<Long> chunks){}
    private static final Map<RailwayOperations.Run,Approach> APPROACHES=new WeakHashMap<>();
    public static void register(RegisterTicketControllersEvent event){event.register(TICKETS);}
    public static void observe(ServerLevel level,RailwayOperations.Run run,BlockPos controller){
        var chunks=new HashSet<Long>();
        var centers=new HashSet<Long>();
        add(chunks,centers,Sable.HELPER.projectOutOfSubLevel(level,controller.getCenter()));
        // Walk the socket graph too: trailers need no total controller to stay in the loaded consist.
        var start=com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess.findBlockEntity(level,controller);
        Set<String> vehicles=new HashSet<>();if(start instanceof moth.boxxed.panels.api.panel.AbstractPanelBlockEntity panel)
            panel.getModules().values().stream().findFirst().ifPresent(m->vehicles.add(CouplingPanels.vehicle(m)));
        var links=CouplingNetworkSavedData.links(level);boolean added;
        do{added=false;for(var link:links){var a=CouplingNetworkSavedData.resolve(level.getServer(),link.first());var b=CouplingNetworkSavedData.resolve(level.getServer(),link.second());
            if(a!=null&&b!=null&&(vehicles.contains(CouplingPanels.vehicle(a))||vehicles.contains(CouplingPanels.vehicle(b)))){added|=vehicles.add(CouplingPanels.vehicle(a));added|=vehicles.add(CouplingPanels.vehicle(b));}
        }}while(added);
        for(var panel:CouplingPanels.loaded(level))for(var module:panel.getModules().values())if(vehicles.contains(CouplingPanels.vehicle(module)))add(chunks,centers,CouplingPanels.worldPoint(module));
        var step=run.route.steps().get(run.step);for(UUID id:new UUID[]{step.vehicleEndId(),step.targetEndId()}){var end=VehicleEnds.resolve(level,id);if(end!=null)add(chunks,centers,end.port().worldPoint());}
        if(!run.loadingChunks.equals(chunks)){run.loadingChunks=chunks;RailwayOperations.get(level.getServer()).setDirty();}
    }
    private static void add(Set<Long> chunks,Set<Long> centers,Vec3 point){
        int x=((int)Math.floor(point.x))>>4,z=((int)Math.floor(point.z))>>4;
        long center=ChunkPos.asLong(x,z);
        if(!centers.add(center))return;
        for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++)chunks.add(ChunkPos.asLong(x+dx,z+dz));
    }
    private static void addCenter(Set<Long> chunks,Set<Long> centers,Vec3 point){
        int x=((int)Math.floor(point.x))>>4,z=((int)Math.floor(point.z))>>4;
        long center=ChunkPos.asLong(x,z);
        if(centers.add(center))chunks.add(center);
    }

    // A Create curve is stored in block entities at its two ends. Either one can be
    // outside the train's normal ticking radius while an axle is still on the curve.
    private static void addCurveEnds(Set<Long> chunks,TrackEdge edge){
        if(edge==null || !edge.isTurn())return;
        var ends=edge.getTurn().bePositions;
        chunks.add(ChunkPos.asLong(ends.getFirst()));
        chunks.add(ChunkPos.asLong(ends.getSecond()));
    }

    static void approach(ServerLevel level,RailwayOperations.Run run,RailPosition position,List<TrackEdge> path,String train){
        var previous=APPROACHES.get(run);
        long now=level.getGameTime();
        if(previous!=null && now-previous.tick<10 && Objects.equals(previous.train,train))return;
        var chunks=new HashSet<Long>();
        var centers=new HashSet<Long>();
        double ahead=Math.clamp(Math.abs(position.speed())*3+32,96,256);
        double start=position.position();
        for(var edge:path){
            if(edge.isInterDimensional() || !level.dimension().equals(edge.node1.getLocation().getDimension()))break;
            double length=edge.getLength();
            if(!(length>0) || !Double.isFinite(length))break;
            addCurveEnds(chunks,edge);
            double end=Math.min(length,start+ahead);
            for(double at=start;at<end;at+=8){
                var point=edge.getPosition(position.graph(),at/length);
                addCenter(chunks,centers,point);
            }
            ahead-=end-start;
            if(ahead<=0)break;
            start=0;
        }
        APPROACHES.put(run,new Approach(now,train,chunks));
    }

    private static Set<Long> desiredChunks(ServerLevel level,RailwayOperations.Run run,RailSnapshotService snapshots,
                                           Map<String,PhysicalTrainView> trains){
        var chunks=new HashSet<>(run.loadingChunks);
        var approach=APPROACHES.get(run);
        // Manual control or loss of positioning stops refreshing the planned path.
        if(approach!=null && level.getGameTime()-approach.tick<=20)chunks.addAll(approach.chunks);
        if(snapshots==null)return chunks;
        var topology=snapshots.signalSections();
        if(approach==null){
            // Bootstrap saved runs before their first successful axle sample.
            for(int i=Math.max(0,run.step-1);i<=run.step && i<run.route.steps().size();i++)
                addCurveEnds(chunks,topology.trackForLoading(level,run.route.steps().get(i).edgeId()));
        }else if(approach.train!=null){
            var train=trains.get(approach.train);
            if(train!=null && train.dimension().equals(run.dimension)){
                var centers=new HashSet<Long>();
                for(var car:train.cars())add(chunks,centers,new Vec3(car.x(),car.y(),car.z()));
                for(var edge:train.occupiedEdges())addCurveEnds(chunks,topology.trackForLoading(level,edge));
            }
        }
        return chunks;
    }

    public static void tick(MinecraftServer server){
        var desired=new HashMap<Key,Set<Long>>();
        var snapshots=OmiyaEvents.snapshotsFor(server);
        var trains=new HashMap<String,PhysicalTrainView>();
        if(snapshots!=null)for(var train:snapshots.physicalTrains())trains.put(train.id(),train);
        for(var run:RailwayOperations.get(server).runs()){
            if(!shouldRetain(run)){
                APPROACHES.remove(run);
                continue;
            }
            for(var level:server.getAllLevels())if(level.dimension().location().toString().equals(run.dimension))
                if (!com.shanhaii.omiyadashpanels.operations.shadow.RemoteFleet.owns(level,run.id))
                    desired.put(new Key(level,run.id),desiredChunks(level,run,snapshots,trains));
        }
        for(var next:desired.entrySet())for(long chunk:next.getValue())if(!ACTIVE.getOrDefault(next.getKey(),Set.of()).contains(chunk))force(next.getKey(),chunk,true);
        for(var old:ACTIVE.entrySet())for(long chunk:old.getValue())if(!desired.getOrDefault(old.getKey(),Set.of()).contains(chunk))force(old.getKey(),chunk,false);
        ACTIVE.clear();ACTIVE.putAll(desired);
    }
    public static boolean shouldRetain(RailwayOperations.Run run){
        if ("PENDING".equals(run.removalState) && !run.loadingChunks.isEmpty()) return true;
        if(run.controller==null||run.loadingChunks.isEmpty())return false;
        boolean stopped=run.lastObserved>=0&&run.lastSpeed<.05;
        boolean endsSafe=run.operationStage.isEmpty()||run.endsSecured;
        return !(stopped&&endsSafe&&(run.paused||Set.of("COMPLETE","CANCELLED","MANUAL").contains(run.state)));
    }
    private static void force(Key key,long packed,boolean add){var p=new ChunkPos(packed);TICKETS.forceChunk(key.level,key.run,p.x,p.z,add,true);}
    public static void clear(){ACTIVE.forEach((k,v)->v.forEach(c->force(k,c,false)));ACTIVE.clear();APPROACHES.clear();}
}
