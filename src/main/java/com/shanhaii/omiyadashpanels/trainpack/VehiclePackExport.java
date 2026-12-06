package com.shanhaii.omiyadashpanels.trainpack;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public final class VehiclePackExport {
    private static final Map<UUID,Job> jobs=new HashMap<>();
    private static final ExecutorService io=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"vehicle-pack-export");t.setDaemon(true);return t;});
    private static final long TIMEOUT=180_000_000_000L;
    private static final class Job {
        final UUID id;final int size;
        ByteArrayOutputStream upload=new ByteArrayOutputStream();
        byte[] download;int offset;
        long activity=System.nanoTime();
        Job(UUID id,int size){this.id=id;this.size=size;}
    }
    public record Part(UUID id,int size,int offset,byte[] bytes) implements CustomPacketPayload {
        public static final Type<Part> TYPE=new Type<>(ReverserAddon.path("vehicle_pack_export"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Part> CODEC=StreamCodec.of((b,p)->{
            b.writeUUID(p.id);b.writeVarInt(p.size);b.writeVarInt(p.offset);b.writeByteArray(p.bytes);
        },b->new Part(b.readUUID(),b.readVarInt(),b.readVarInt(),b.readByteArray(VehiclePackPackets.CHUNK)));
        public boolean valid(int limit){
            return size>0 && size<=limit && offset>=0 && bytes.length>0 && bytes.length<=VehiclePackPackets.CHUNK && offset<=size-bytes.length;
        }
        @Override public Type<Part> type(){return TYPE;}
    }
    public static void register(RegisterPayloadHandlersEvent event){
        event.registrar("vehicle_pack_export_1").optional().playBidirectional(Part.TYPE,Part.CODEC,(p,c)->c.enqueueWork(()->{
            if(c.flow().isServerbound())receive((ServerPlayer)c.player(),p);
            else com.shanhaii.omiyadashpanels.trainpack.client.VehiclePackClient.receiveExport(p);
        }));
    }
    private static void receive(ServerPlayer player,Part part){
        var user=player.getUUID();var job=jobs.get(user);
        if(!part.valid(VehiclePack.MAX_ZIP)){error(player,part.id,"导出数据长度无效");return;}
        if(part.offset==0){
            if(job!=null || jobs.size()>=2){error(player,part.id,"已有车包正在处理，请稍后重试");return;}
            job=new Job(part.id,part.size);jobs.put(user,job);
        }
        if(job==null || !job.id.equals(part.id))return;
        if(job.upload==null || job.size!=part.size || job.upload.size()!=part.offset){
            fail(player,job,"导出数据顺序无效");return;
        }
        job.upload.writeBytes(part.bytes);job.activity=System.nanoTime();
        if(job.upload.size()==job.size){
            byte[] bytes=job.upload.toByteArray();job.upload=null;
            prepare(player,job,bytes);
        }
    }
    private static void prepare(ServerPlayer player,Job job,byte[] bytes){
        var server=player.getServer();UUID user=player.getUUID();
        io.execute(()->{
            try{
                var draft=VehiclePack.decode(bytes,true);
                var refs=VehiclePack.references(VehiclePack.readBlueprint(draft.blueprint()));
                server.execute(()->{
                    if(jobs.get(user)!=job)return;
                    try{
                        if(refs.skins().stream().anyMatch(id->id.startsWith("db:")) && !canDownloadSkin(player))
                            throw new IOException("来源服务器的时装工坊未允许该玩家下载皮肤");
                        var world=server.getWorldPath(LevelResource.ROOT);
                        String name=player.getGameProfile().getName();
                        io.execute(()->{
                            try{
                                byte[] zip=VehiclePack.encode(VehiclePack.completeExport(draft,world));
                                byte[] result=VehiclePackPolicy.server().protect(zip,user,name,draft.name());
                                server.execute(()->{if(jobs.get(user)==job){job.download=result;job.activity=System.nanoTime();}});
                            }catch(Exception e){server.execute(()->fail(player,job,e.getMessage()));}
                        });
                    }catch(Exception e){fail(player,job,e.getMessage());}
                });
            }catch(Exception e){server.execute(()->fail(player,job,e.getMessage()));}
        });
    }
    private static boolean canDownloadSkin(ServerPlayer player)throws IOException {
        try{
            var lib=Class.forName("moe.plushie.armourers_workshop.library.data.SkinLibraryManager");
            var manager=lib.getMethod("getServer").invoke(null);
            return Boolean.TRUE.equals(manager.getClass().getMethod("shouldDownloadFile",net.minecraft.world.entity.player.Player.class).invoke(manager,player));
        }catch(ReflectiveOperationException | LinkageError e){throw new IOException("来源服务器时装工坊下载权限不可用",e);}
    }
    private static void fail(ServerPlayer player,Job job,String message){
        if(jobs.remove(player.getUUID(),job))error(player,job.id,message);
    }
    private static void error(ServerPlayer player,UUID id,String message){
        String s=Objects.toString(message,"导出失败");
        PacketDistributor.sendToPlayer(player,new VehiclePackPackets.Result(id,false,s.substring(0,Math.min(1000,s.length())),Map.of()));
    }
    public static void tick(ServerTickEvent.Post event){
        var it=jobs.entrySet().iterator();
        while(it.hasNext()){
            var entry=it.next();var job=entry.getValue();var player=event.getServer().getPlayerList().getPlayer(entry.getKey());
            if(player==null){it.remove();continue;}
            if(System.nanoTime()-job.activity>TIMEOUT){it.remove();error(player,job.id,"导出等待超时，请重试");continue;}
            if(job.download==null)continue;
            for(int i=0;i<4 && job.offset<job.download.length;i++){
                int end=Math.min(job.offset+VehiclePackPackets.CHUNK,job.download.length);
                PacketDistributor.sendToPlayer(player,new Part(job.id,job.download.length,job.offset,Arrays.copyOfRange(job.download,job.offset,end)));
                job.offset=end;
            }
            job.activity=System.nanoTime();
            if(job.offset==job.download.length)it.remove();
        }
    }
    static void logout(UUID player){jobs.remove(player);}
    static void clear(){jobs.clear();}
}
