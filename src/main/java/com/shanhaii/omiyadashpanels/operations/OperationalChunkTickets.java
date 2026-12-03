package com.shanhaii.omiyadashpanels.operations;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.content.*;
import dev.ryanhcode.sable.Sable;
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
    public static void register(RegisterTicketControllersEvent event){event.register(TICKETS);}
    public static void observe(ServerLevel level,RailwayOperations.Run run,BlockPos controller){
        var chunks=new HashSet<Long>();add(chunks,Sable.HELPER.projectOutOfSubLevel(level,controller.getCenter()));
        // Walk the socket graph too: trailers need no total controller to stay in the loaded consist.
        var start=com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess.findBlockEntity(level,controller);
        Set<String> vehicles=new HashSet<>();if(start instanceof moth.boxxed.panels.api.panel.AbstractPanelBlockEntity panel)
            panel.getModules().values().stream().findFirst().ifPresent(m->vehicles.add(CouplingPanels.vehicle(m)));
        var links=CouplingNetworkSavedData.links(level);boolean added;
        do{added=false;for(var link:links){var a=CouplingNetworkSavedData.resolve(level.getServer(),link.first());var b=CouplingNetworkSavedData.resolve(level.getServer(),link.second());
            if(a!=null&&b!=null&&(vehicles.contains(CouplingPanels.vehicle(a))||vehicles.contains(CouplingPanels.vehicle(b)))){added|=vehicles.add(CouplingPanels.vehicle(a));added|=vehicles.add(CouplingPanels.vehicle(b));}
        }}while(added);
        for(var panel:CouplingPanels.loaded(level))for(var module:panel.getModules().values())if(vehicles.contains(CouplingPanels.vehicle(module)))add(chunks,CouplingPanels.worldPoint(module));
        var step=run.route.steps().get(run.step);for(UUID id:new UUID[]{step.vehicleEndId(),step.targetEndId()}){var end=VehicleEnds.resolve(level,id);if(end!=null)add(chunks,end.port().worldPoint());}
        if(!run.loadingChunks.equals(chunks)){run.loadingChunks=chunks;RailwayOperations.get(level.getServer()).setDirty();}
    }
    private static void add(Set<Long> chunks,Vec3 point){int x=((int)Math.floor(point.x))>>4,z=((int)Math.floor(point.z))>>4;for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++)chunks.add(ChunkPos.asLong(x+dx,z+dz));}
    public static void tick(MinecraftServer server){
        var desired=new HashMap<Key,Set<Long>>();
        for(var run:RailwayOperations.get(server).runs()){
            if(!shouldRetain(run))continue;
            for(var level:server.getAllLevels())if(level.dimension().location().toString().equals(run.dimension))desired.put(new Key(level,run.id),Set.copyOf(run.loadingChunks));
        }
        for(var old:ACTIVE.entrySet())for(long chunk:old.getValue())if(!desired.getOrDefault(old.getKey(),Set.of()).contains(chunk))force(old.getKey(),chunk,false);
        for(var next:desired.entrySet())for(long chunk:next.getValue())if(!ACTIVE.getOrDefault(next.getKey(),Set.of()).contains(chunk))force(next.getKey(),chunk,true);
        ACTIVE.clear();ACTIVE.putAll(desired);
    }
    public static boolean shouldRetain(RailwayOperations.Run run){
        if(run.controller==null||run.loadingChunks.isEmpty())return false;
        boolean stopped=run.lastObserved>=0&&run.lastSpeed<.05;
        boolean endsSafe=run.operationStage.isEmpty()||run.endsSecured;
        return !(stopped&&endsSafe&&(run.paused||Set.of("COMPLETE","CANCELLED","MANUAL").contains(run.state)));
    }
    private static void force(Key key,long packed,boolean add){var p=new ChunkPos(packed);TICKETS.forceChunk(key.level,key.run,p.x,p.z,add,true);}
    public static void clear(){ACTIVE.forEach((k,v)->v.forEach(c->force(k,c,false)));ACTIVE.clear();}
}
