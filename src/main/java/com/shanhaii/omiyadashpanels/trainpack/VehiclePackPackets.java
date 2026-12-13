package com.shanhaii.omiyadashpanels.trainpack;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Bounded chunk upload; server completion precedes publishing the local blueprint. */
public final class VehiclePackPackets {
    public static final int CHUNK=24*1024;
    private static final Map<UUID,Upload> UPLOADS=new HashMap<>();
    private static final Map<UUID,UUID> BUSY=new ConcurrentHashMap<>();
    private static final ScheduledExecutorService IO=Executors.newSingleThreadScheduledExecutor(r->{var t=new Thread(r,"vehicle-pack-server");t.setDaemon(true);return t;});
    private static final class Upload {
        final UUID id;final int size;final ByteArrayOutputStream data=new ByteArrayOutputStream();long touched=System.nanoTime();
        Upload(UUID id,int size){this.id=id;this.size=size;}
    }
    public static void register(RegisterPayloadHandlersEvent event){
        VehiclePackExport.register(event);
        var r=event.registrar("vehicle_pack_1").optional();
        r.playToServer(Chunk.TYPE,Chunk.CODEC,(p,c)->c.enqueueWork(()->receive((ServerPlayer)c.player(),p)));
        r.playToClient(Result.TYPE,Result.CODEC,(p,c)->c.enqueueWork(()->com.shanhaii.omiyadashpanels.trainpack.client.VehiclePackClient.reply(p)));
    }
    private static boolean allowed(ServerPlayer p){return p.isAlive()&&!p.isSpectator()&&p.mayBuild()&&(p.hasPermissions(2)||p.getServer().isSingleplayerOwner(p.getGameProfile()));}
    private static void receive(ServerPlayer player,Chunk p){
        UPLOADS.values().removeIf(u->System.nanoTime()-u.touched>120_000_000_000L);
        UUID user=player.getUUID();
        if(!allowed(player)){send(player,p.id,false,"导入车包需要单人存档所有者或服务器管理员权限",Map.of());return;}
        if(p.total<=0||p.total>VehiclePack.MAX_ZIP||p.offset<0||p.bytes.length==0||p.bytes.length>CHUNK){UPLOADS.remove(user);return;}
        if(p.offset==0){
            if(BUSY.containsKey(user)||BUSY.size()+UPLOADS.size()>=2){send(player,p.id,false,"已有车包正在处理，请稍后重试",Map.of());return;}
            UPLOADS.put(user,new Upload(p.id,p.total));
        }
        Upload u=UPLOADS.get(user);
        if(u==null||!u.id.equals(p.id)||u.size!=p.total||u.data.size()!=p.offset||(long)p.offset+p.bytes.length>u.size){
            UPLOADS.remove(user);send(player,p.id,false,"车包传输顺序无效，请重新导入",Map.of());return;
        }
        u.data.writeBytes(p.bytes);u.touched=System.nanoTime();if(u.data.size()!=u.size)return;
        UPLOADS.remove(user);BUSY.put(user,p.id);byte[] zip=u.data.toByteArray();var server=player.getServer();
        IO.execute(()->{
            try{
                var pack=VehiclePack.decode(zip);VehiclePackInstaller.checkDependencies(pack);
                server.execute(()->{
                    try{
                        if(!p.id.equals(BUSY.get(user))||server.getPlayerList().getPlayer(user)!=player||!allowed(player))return;
                        VehiclePackInstaller.installFiles(pack,net.neoforged.fml.loading.FMLPaths.GAMEDIR.get(),server.getWorldPath(LevelResource.ROOT));
                        com.shanhaii.omiyadashpanels.instrument.WorkshopNetwork.installed(server,pack);
                        Map<String,String> map=VehiclePackInstaller.installSkins(pack);
                        confirmStorage(player,p.id,pack,map,System.nanoTime()+15_000_000_000L);
                    }catch(Exception e){BUSY.remove(user,p.id);send(player,p.id,false,message(e),Map.of());}
                });
            }catch(Exception e){server.execute(()->{BUSY.remove(user,p.id);if(server.getPlayerList().getPlayer(user)==player)send(player,p.id,false,message(e),Map.of());});}
        });
    }
    private static void confirmStorage(ServerPlayer player,UUID job,VehiclePack.Contents pack,Map<String,String> mapping,long deadline){
        var server=player.getServer();UUID user=player.getUUID();
        IO.schedule(()->{
            if(!job.equals(BUSY.get(user)))return;
            try{VehiclePackInstaller.verifySkins(pack,mapping);}
            catch(Exception e){
                if(System.nanoTime()<deadline){confirmStorage(player,job,pack,mapping,deadline);return;}
                server.execute(()->{if(BUSY.remove(user,job)&&server.getPlayerList().getPlayer(user)==player)send(player,job,false,message(e),Map.of());});return;
            }
            server.execute(()->{if(BUSY.remove(user,job)&&server.getPlayerList().getPlayer(user)==player)send(player,job,true,"服务器资源已就绪",mapping);});
        },100,TimeUnit.MILLISECONDS);
    }
    public static void logout(UUID id){VehiclePackExport.logout(id);UPLOADS.remove(id);BUSY.remove(id);}
    public static void clear(){VehiclePackExport.clear();UPLOADS.clear();BUSY.clear();}
    private static String message(Exception e){String s=e.getMessage();return s==null?e.getClass().getSimpleName():s.substring(0,Math.min(s.length(),1000));}
    private static void send(ServerPlayer player,UUID id,boolean ok,String message,Map<String,String> map){PacketDistributor.sendToPlayer(player,new Result(id,ok,message,map));}
    public record Chunk(UUID id,int total,int offset,byte[] bytes)implements CustomPacketPayload {
        public static final Type<Chunk> TYPE=new Type<>(ReverserAddon.path("vehicle_pack_chunk"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Chunk> CODEC=StreamCodec.of((b,p)->{b.writeUUID(p.id);b.writeVarInt(p.total);b.writeVarInt(p.offset);b.writeByteArray(p.bytes);},b->new Chunk(b.readUUID(),b.readVarInt(),b.readVarInt(),b.readByteArray(CHUNK)));
        @Override public Type<Chunk> type(){return TYPE;}
    }
    public record Result(UUID id,boolean ok,String message,Map<String,String> skins)implements CustomPacketPayload {
        public static final Type<Result> TYPE=new Type<>(ReverserAddon.path("vehicle_pack_result"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Result> CODEC=StreamCodec.of((b,p)->{
            b.writeUUID(p.id);b.writeBoolean(p.ok);b.writeUtf(p.message,1024);b.writeVarInt(p.skins.size());p.skins.forEach((k,v)->{b.writeUtf(k,512);b.writeUtf(v,512);});
        },b->{UUID id=b.readUUID();boolean ok=b.readBoolean();String message=b.readUtf(1024);int count=b.readVarInt();if(count<0||count>VehiclePack.MAX_ASSETS)throw new IllegalArgumentException("skin mapping count");
            Map<String,String> map=new LinkedHashMap<>();for(int i=0;i<count;i++)map.put(b.readUtf(512),b.readUtf(512));return new Result(id,ok,message,map);});
        @Override public Type<Result> type(){return TYPE;}
    }
}
