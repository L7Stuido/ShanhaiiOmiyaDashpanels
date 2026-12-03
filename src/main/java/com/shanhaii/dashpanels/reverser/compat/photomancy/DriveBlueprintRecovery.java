package com.shanhaii.dashpanels.reverser.compat.photomancy;

import cn.wanggong.railbrakes.compat.BlueprintReadiness;
import dev.rew1nd.sableschematicapi.api.blueprint.*;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import edn.lakeopossmc.drivebysable.cable.CableNetworkManager;
import edn.lakeopossmc.drivebysable.network.CableNetworkFullSyncPacket;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.*;

/** Verifies the native DBS sidecar after the new plots become visible to world lookups.
 *  1.0.27 restores before finalizePlacement; never trust that early attempt as completion. */
public final class DriveBlueprintRecovery {
    public static final String SIDECAR="sable_schematic_api:drivebysable/cables";
    private static final Logger LOG=LoggerFactory.getLogger(DriveBlueprintRecovery.class);
    private static final Map<ServerLevel,List<Job>> JOBS=new IdentityHashMap<>();
    private record Endpoint(BlockPos pos,UUID body,Block block) {}
    private record Cable(Endpoint source,Endpoint sink,Direction face,String channel,String sinkChannel) {
        boolean exists(ServerLevel level){return CableNetworkManager.hasConnection(level,source.pos,sink.pos,face,channel,sinkChannel);}
    }
    private static final class Job {
        final List<Cable> cables;
        final Set<UUID> bodies;
        int age,restored;
        boolean fault;
        Job(List<Cable> cables,Set<UUID> bodies){this.cables=cables;this.bodies=bodies;}
    }
    private DriveBlueprintRecovery(){}
    public static void register(){
        NeoForge.EVENT_BUS.addListener(DriveBlueprintRecovery::tick);
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload e)->{
            if(e.getLevel() instanceof ServerLevel level){var jobs=JOBS.remove(level);if(jobs!=null)jobs.forEach(DriveBlueprintRecovery::complete);}
        });
    }
    public static void enqueue(BlueprintPlaceSession session){
        var entries=session.globalExtraData().getCompound(SIDECAR).getList("connections",Tag.TAG_COMPOUND);
        if(entries.isEmpty())return;
        var placed=new HashMap<BlueprintBlockRef,Endpoint>();
        for(var block:session.placedBlocks().blocks()){
            var pos=session.mapBlock(block.ref());
            if(pos!=null)placed.put(block.ref(),new Endpoint(pos,block.placedSubLevelUuid(),block.state().getBlock()));
        }
        var cables=new LinkedHashSet<Cable>();int skipped=0;
        for(Tag entry:entries){
            var tag=(CompoundTag)entry;
            var source=placed.get(readRef(tag,"source_ref"));
            var sink=placed.get(readRef(tag,"sink_ref"));
            int face=tag.getByte("direction");
            if(source==null||sink==null||!tag.contains("direction",Tag.TAG_BYTE)||face<0||face>5||!tag.contains("channel",Tag.TAG_STRING)) {skipped++;continue;}
            cables.add(new Cable(source,sink,Direction.from3DDataValue(face),tag.getString("channel"),tag.getString("sink_channel")));
        }
        if(skipped>0)LOG.warn("DBS blueprint: {} links have missing/unplaced endpoints or invalid data; excluded from recovery",skipped);
        if(cables.isEmpty())return;
        var bodies=new HashSet<UUID>();cables.forEach(c->{bodies.add(c.source.body);bodies.add(c.sink.body);});
        var job=new Job(List.copyOf(cables),bodies);
        bodies.forEach(id->BlueprintReadiness.begin(job,id,BlueprintReadiness.Phase.DRIVE));
        JOBS.computeIfAbsent(session.level(),ignored->new ArrayList<>()).add(job);
    }
    private static boolean matches(ServerLevel level,Endpoint endpoint){
        var body=Sable.HELPER.getContaining(level,endpoint.pos);
        return body!=null&&body.getUniqueId().equals(endpoint.body)
                &&com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess.cableBlockState(level,endpoint.pos).is(endpoint.block);
    }
    private static void complete(Job job){
        BlueprintReadiness.complete(job,BlueprintReadiness.Phase.DRIVE);
        BlueprintReadiness.complete(job,BlueprintReadiness.Phase.DRIVE_FAILED);
    }
    private static void tick(LevelTickEvent.Post event){
        if(!(event.getLevel() instanceof ServerLevel level))return;
        var jobs=JOBS.get(level);if(jobs==null)return;
        var iterator=jobs.iterator();
        while(iterator.hasNext()){
            var job=iterator.next();job.age++;
            // The first tick is also allowed to finish block/entity registration and DBS backup processing.
            if(job.age<2||(job.age>10&&job.age%20!=0))continue;
            var container=SubLevelContainer.getContainer(level);
            if(container==null||job.bodies.stream().anyMatch(id->container.getSubLevel(id)==null)){complete(job);iterator.remove();continue;}
            int pending=0;var errors=new LinkedHashMap<String,Integer>();
            for(var cable:job.cables){
                if(!matches(level,cable.source)||!matches(level,cable.sink)){pending++;errors.merge("endpoint not ready/replaced",1,Integer::sum);continue;}
                if(cable.exists(level))continue;
                if(job.fault){pending++;continue;} // After timeout, only observe manual repairs; do not resurrect deleted cables.
                var result=CableNetworkManager.createBlueprintConnection(level,cable.source.pos,cable.sink.pos,cable.face,cable.channel,cable.sinkChannel);
                if(result.isSuccess()&&cable.exists(level))job.restored++;
                else {pending++;errors.merge(result.name(),1,Integer::sum);
                    if(job.age==2||job.age==100)LOG.warn("DBS blueprint link {} -> {} ({} -> {}, face {}): {}",cable.source.pos,cable.sink.pos,cable.channel,cable.sinkChannel,cable.face,result);
                }
            }
            if(pending==0){
                CableNetworkManager.get(level).flushPendingGraphRebuild(level);
                for(var player:level.players())CableNetworkFullSyncPacket.sendTo(player);
                LOG.info("DBS blueprint verified after placement: {} links, {} recovered, 0 unresolved",job.cables.size(),job.restored);
                complete(job);iterator.remove();
            }else if(job.age>=100&&!job.fault){
                job.fault=true;BlueprintReadiness.complete(job,BlueprintReadiness.Phase.DRIVE);
                job.bodies.forEach(id->BlueprintReadiness.begin(job,id,BlueprintReadiness.Phase.DRIVE_FAILED));
                LOG.warn("DBS blueprint recovery incomplete: {} of {} links unavailable: {}. Full simulation traction remains inhibited until these links are repaired.",pending,job.cables.size(),errors);
            }
        }
        if(jobs.isEmpty())JOBS.remove(level);
    }
    private static BlueprintBlockRef readRef(CompoundTag tag,String key){
        if(!tag.contains(key,Tag.TAG_COMPOUND))return null;
        var value=tag.getCompound(key);
        int body=value.contains("body",Tag.TAG_INT)?value.getInt("body"):value.getInt("sub_level_id");
        long pos=value.contains("pos",Tag.TAG_LONG)?value.getLong("pos"):value.getLong("local_pos");
        return new BlueprintBlockRef(body,BlockPos.of(pos));
    }
}
