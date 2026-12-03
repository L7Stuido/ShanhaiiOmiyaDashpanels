package com.shanhaii.omiyadashpanels.trainpack.client;

import com.shanhaii.omiyadashpanels.trainpack.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.network.PacketDistributor;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Client job state survives drawer closure, but never survives a server connection change. */
public final class VehiclePackClient {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"vehicle-pack-client");t.setDaemon(true);return t;});
    public static String status="选择已有蓝图导出，或拖入 ZIP 查看车包。";
    public static boolean busy;
    public static VehiclePack.Contents incoming;
    public static Path incomingPath,lastExport,lastImported;
    private static byte[] upload;
    private static int offset;
    private static UUID job;
    private static net.minecraft.client.multiplayer.ClientPacketListener connection;
    private static long activity;
    private static Minecraft mc(){return Minecraft.getInstance();}
    public static Path game(){return mc().gameDirectory.toPath();}
    public static void inspect(Path file){
        if(busy)return;busy=true;incoming=null;incomingPath=null;status="正在检查车包…";
        IO.execute(()->{try{var pack=VehiclePack.decode(VehiclePack.readFile(file,VehiclePack.MAX_ZIP));VehiclePackInstaller.checkDependencies(pack);
            mc().execute(()->{incoming=pack;incomingPath=file;busy=false;status=pack.name()+"\n"+pack.summary()+"\n检查通过，点击“导入此车包”。";});
        }catch(Exception e){fail(e);}});
    }
    public static void exportSelected(Path selected){
        if(busy)return;if(selected==null){status="请先在右侧蓝图库中选中一份已保存蓝图。";return;}
        busy=true;status="正在读取蓝图并收集模型…";
        Path game=game();var server=mc().getSingleplayerServer();Path world=server==null?null:server.getWorldPath(LevelResource.ROOT);
        IO.execute(()->{try{
            var pack=VehiclePack.collect(selected,game,world);byte[] bytes=VehiclePack.encode(pack);
            Path output=VehiclePack.inside(game,"Vehicle-Packs/"+pack.name()+".zip");
            for(int i=2;Files.exists(output);i++)output=VehiclePack.inside(game,"Vehicle-Packs/"+pack.name()+"-"+i+".zip");
            VehiclePackInstaller.writeNew(output,bytes);Path result=output;
            mc().execute(()->{lastExport=result;busy=false;status="已导出："+result.getFileName()+"\n"+pack.summary()+"\n可直接分享此 ZIP。";});
        }catch(Exception e){fail(e);}});
    }
    public static void startImport(){
        if(busy||incoming==null)return;
        var conn=mc().getConnection();
        if(conn==null||!conn.hasChannel(VehiclePackPackets.Chunk.TYPE)){status="当前服务器未安装支持车包导入的附属版本。";return;}
        busy=true;status="正在准备导入…";connection=conn;job=UUID.randomUUID();UUID expected=job;var pack=incoming;
        IO.execute(()->{try{
            byte[] bytes=VehiclePack.encode(pack);
            mc().execute(()->{if(!expected.equals(job))return;if(mc().getConnection()!=connection){cancel();return;}upload=bytes;offset=0;activity=System.nanoTime();});
        }catch(Exception e){fail(expected,e);}});
    }
    public static void tick(){
        if(job==null)return;
        if(mc().getConnection()!=connection){cancel();return;}
        if(upload!=null){
            for(int i=0;i<4&&offset<upload.length;i++){
                int end=Math.min(offset+VehiclePackPackets.CHUNK,upload.length);
                PacketDistributor.sendToServer(new VehiclePackPackets.Chunk(job,upload.length,offset,Arrays.copyOfRange(upload,offset,end)));offset=end;
            }
            activity=System.nanoTime();status="传输资源："+(offset*100L/upload.length)+"%";
            if(offset==upload.length){upload=null;status="正在导入目标世界资源…";}
        }else if(activity!=0&&System.nanoTime()-activity>180_000_000_000L){cancel();status="导入等待超时，请检查服务器消息后重试。";}
    }
    public static void reply(VehiclePackPackets.Result result){
        if(job==null||!job.equals(result.id())||mc().getConnection()!=connection)return;
        if(!result.ok()){cancel();status=result.message();return;}
        var pack=incoming;UUID expected=job;Path game=game();status="资源已就绪，正在写入蓝图库…";activity=System.nanoTime();
        IO.execute(()->{try{
            // Validate the reply is a complete mapping for this archive before touching the blueprint.
            Set<String> wanted=new HashSet<>();for(var a:pack.assets())if(a.kind()==VehiclePack.Kind.SKIN)wanted.add(a.id());
            if(!result.skins().keySet().equals(wanted)||result.skins().values().stream().anyMatch(s->!s.matches("db:[A-Za-z0-9_-]{1,160}")))throw new java.io.IOException("服务器返回的皮肤映射不完整");
            VehiclePackInstaller.installFiles(pack,game,null);
            mc().execute(()->{
                if(!expected.equals(job))return;if(mc().getConnection()!=connection){cancel();return;}
                try{
                    refresh(pack,result.skins());
                    Path path=VehiclePackInstaller.saveBlueprint(pack,result.skins(),game);lastImported=path;BlueprintPackSidebar.selectImported(path);
                    cancel();status="导入完成："+path.getFileName()+"\n已选中蓝图，可关闭侧栏按原方式放置。";
                }catch(Exception e){fail(expected,e);}
            });
        }catch(Exception e){fail(expected,e);}});
    }
    private static void refresh(VehiclePack.Contents pack,Map<String,String> skins)throws Exception {
        for(String id:skins.values())VehiclePackInstaller.invalidateSkin(id);
        if(pack.assets().stream().anyMatch(a->a.kind()==VehiclePack.Kind.BOGEY)){
            Class<?> c=Class.forName("com.crystaelix.simurail.addon.client.bbmodel.BbModelLibrary");c.getMethod("reloadConfiguredModels").invoke(null);
        }
        if(pack.assets().stream().anyMatch(a->a.kind()==VehiclePack.Kind.DOOR)){
            Class<?> c=Class.forName("jp.omiyalab.omiyadoors.asset.DoorAssetStore");
            for(var a:pack.assets())if(a.kind()==VehiclePack.Kind.DOOR)c.getMethod("put",String.class,byte[].class).invoke(null,a.id(),a.files().get("data.bin"));
        }
    }
    private static void fail(UUID expected,Exception e){mc().execute(()->{if(expected.equals(job))fail(e);});}
    private static void cancel(){job=null;upload=null;connection=null;activity=0;busy=false;}
    private static void fail(Exception e){mc().execute(()->{cancel();status="未完成："+VehiclePackInstaller.io("处理失败",e).getMessage();});}
}
