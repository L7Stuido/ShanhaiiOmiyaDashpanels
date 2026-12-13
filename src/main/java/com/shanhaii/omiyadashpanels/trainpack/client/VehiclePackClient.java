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
    private static boolean exporting;
    private static String exportName;
    private static byte[] download,lockedArchive;
    private static int received;
    private static UUID lockedId;
    public static boolean needsPassword(){return lockedArchive!=null;}
    private static UUID job;
    private static net.minecraft.client.multiplayer.ClientPacketListener connection;
    private static long activity;
    private static int session;
    private static Minecraft mc(){return Minecraft.getInstance();}
    public static Path game(){return mc().gameDirectory.toPath();}
    public static void inspect(Path file){
        if(busy)return;busy=true;incoming=null;incomingPath=null;lockedArchive=null;lockedId=null;status="正在检查车包…";
        int expected=session;
        IO.execute(()->{try{byte[] bytes=VehiclePack.readFile(file,LockedVehiclePack.MAX_ARCHIVE);UUID id=LockedVehiclePack.id(bytes);
            if(id!=null){
                mc().execute(()->{
                    if(expected!=session)return;
                    busy=false;lockedArchive=bytes;lockedId=id;incomingPath=file;status="此车包需要密码，编号 "+id;
                    if(BlueprintPackSidebar.supports(mc().screen))promptPassword();
                });return;
            }
            var pack=VehiclePack.decode(bytes);VehiclePackInstaller.checkDependencies(pack);
            mc().execute(()->{if(expected!=session)return;incoming=pack;incomingPath=file;busy=false;status=pack.name()+"\n"+pack.summary()+"\n检查通过，点击“导入此车包”。";});
        }catch(Exception e){fail(expected,e);}});
    }
    public static void promptPassword(){
        if(needsPassword()&&!busy)mc().pushGuiLayer(new VehiclePackPasswordScreen(lockedId));
    }
    static void unlock(char[] password){
        if(!needsPassword() || busy){Arrays.fill(password,'\0');return;}
        busy=true;int expected=session;byte[] bytes=lockedArchive;status="正在验证车包密码…";
        IO.execute(()->{
            try{
                var pack=VehiclePack.decode(LockedVehiclePack.unlock(bytes,password));VehiclePackInstaller.checkDependencies(pack);
                mc().execute(()->{if(expected!=session)return;incoming=pack;lockedArchive=null;lockedId=null;busy=false;status=pack.name()+"\n"+pack.summary()+"\n已解锁，点击“导入此车包”。";});
            }catch(Exception e){mc().execute(()->{if(expected!=session)return;busy=false;status=Objects.toString(e.getMessage(),"解锁失败")+"\n车包编号 "+lockedId+"，可重新输入密码。";});}
            finally{Arrays.fill(password,'\0');}
        });
    }
    public static void exportSelected(Path selected){
        if(busy)return;if(selected==null){status="请先在右侧蓝图库中选中一份已保存蓝图。";return;}
        busy=true;status="正在读取蓝图并收集模型…";
        Path game=game();var server=mc().getSingleplayerServer();Path world=server==null?null:server.getWorldPath(LevelResource.ROOT);
        if(server==null || server.isPublished()){
            var conn=mc().getConnection();
            if(conn==null || !conn.hasChannel(VehiclePackExport.Part.TYPE)){
                busy=false;status="请将来源服务器更新到支持加密导出的版本（1.1.154 或以上）";return;
            }
            connection=conn;job=UUID.randomUUID();UUID expected=job;exporting=true;activity=System.nanoTime();
            IO.execute(()->{try{
                var draft=VehiclePack.collect(selected,game,null,true);var bytes=VehiclePack.encode(draft,true);
                mc().execute(()->{if(expected.equals(job)){exportName=draft.name();upload=bytes;offset=0;activity=System.nanoTime();}});
            }catch(Exception e){fail(expected,e);}});
            return;
        }
        int expected=session;
        IO.execute(()->{try{
            var pack=VehiclePack.collect(selected,game,world);Path result=writeExport(pack.name(),VehiclePack.encode(pack));
            mc().execute(()->{if(expected!=session)return;lastExport=result;busy=false;status="已导出："+result.getFileName()+"\n"+pack.summary();});
        }catch(Exception e){fail(expected,e);}});
    }
    private static Path writeExport(String name,byte[] bytes)throws java.io.IOException{
        Path folder=VehiclePack.inside(game(),"Vehicle-Packs");
        Files.createDirectories(folder);
        Path temp=Files.createTempFile(folder,".vehicle-pack-",".tmp");
        try{Files.write(temp,bytes);return publishExport(name,temp);}finally{Files.deleteIfExists(temp);}
    }
    private static Path publishExport(String name,Path temp)throws java.io.IOException{
        for(int i=1;;i++){
            var file=VehiclePack.inside(game(),"Vehicle-Packs/"+name+(i==1?"":"-"+i)+".zip");
            try{return Files.move(temp,file);}catch(FileAlreadyExistsException collision){/* try next filename */}
        }
    }
    public static void receiveExport(VehiclePackExport.Part p){
        if(!exporting || !p.id().equals(job) || mc().getConnection()!=connection)return;
        if(!p.valid(LockedVehiclePack.MAX_ARCHIVE) || p.offset()!=received || (download!=null && download.length!=p.size())){
            cancel();status="导出返回的数据不完整，请重试";return;
        }
        if(download==null)download=new byte[p.size()];
        System.arraycopy(p.bytes(),0,download,received,p.bytes().length);received+=p.bytes().length;activity=System.nanoTime();
        status="接收车包 "+(100L*received/download.length)+"%";
        if(received!=download.length)return;
        byte[] data=download;download=null;String name=exportName;UUID expected=job;
        IO.execute(()->{try{
            UUID id=LockedVehiclePack.id(data);if(id==null)VehiclePack.decode(data);
            Path folder=VehiclePack.inside(game(),"Vehicle-Packs");
            Files.createDirectories(folder);
            Path temp=Files.createTempFile(folder,".vehicle-pack-",".tmp");
            try{Files.write(temp,data);}catch(Exception failure){Files.deleteIfExists(temp);throw failure;}
            mc().execute(()->{
                try{
                    if(!expected.equals(job) || mc().getConnection()!=connection)return;
                    Path result=publishExport(name,temp);
                    cancel();lastExport=result;status="已导出："+result.getFileName()+
                            (id==null?"\n已按授权导出无密码车包":"\n已加密，请向服主查询密码。车包编号 "+id);
                }catch(Exception e){fail(expected,e);}
                finally{try{Files.deleteIfExists(temp);}catch(java.io.IOException ignored){}}
            });
        }catch(Exception e){fail(expected,e);}});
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
                byte[] part=Arrays.copyOfRange(upload,offset,end);
                if(exporting)PacketDistributor.sendToServer(new VehiclePackExport.Part(job,upload.length,offset,part));
                else PacketDistributor.sendToServer(new VehiclePackPackets.Chunk(job,upload.length,offset,part));
                offset=end;
            }
            activity=System.nanoTime();status="传输资源："+(offset*100L/upload.length)+"%";
            if(offset==upload.length){upload=null;status=exporting?"来源服务器正在打包…":"正在导入目标世界资源…";}
        }else if(activity!=0&&System.nanoTime()-activity>180_000_000_000L){cancel();status="车包处理超时，请重试。";}
    }
    public static void reply(VehiclePackPackets.Result result){
        if(job==null||!job.equals(result.id())||mc().getConnection()!=connection)return;
        if(!result.ok()){cancel();status=result.message();return;}
        if(exporting)return;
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
                    com.shanhaii.omiyadashpanels.instrument.client.InstrumentClient.refresh();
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
    private static void fail(UUID expected,Exception e){mc().execute(()->{if(expected.equals(job)){cancel();status="未完成："+e.getMessage();}});}
    private static void cancel(){job=null;upload=null;download=null;received=0;exporting=false;exportName=null;connection=null;activity=0;busy=false;}
    static void disconnected(){
        ++session;cancel();incoming=null;incomingPath=null;lockedArchive=null;lockedId=null;
        status="选择已有蓝图导出，或拖入 ZIP 查看车包。";
    }
    private static void fail(int expected,Exception e){mc().execute(()->{if(expected!=session)return;cancel();status="未完成："+VehiclePackInstaller.io("处理失败",e).getMessage();});}
}
