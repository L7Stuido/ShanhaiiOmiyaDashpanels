package com.shanhaii.omiyadashpanels.trainpack;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Installs validated resources, without overwriting files belonging to another vehicle. */
public final class VehiclePackInstaller {
    private VehiclePackInstaller() { }
    public static void checkDependencies(VehiclePack.Contents pack)throws IOException {
        for(var asset:pack.assets())require(switch(asset.kind()){
            case INSTRUMENT->"com.shanhaii.omiyadashpanels.instrument.InstrumentPack";
            case BOGEY->"com.crystaelix.simurail.addon.bbmodel.BbModelServerStore";
            case DOOR->"jp.omiyalab.omiyadoors.asset.DoorAssetStore";
            case SKIN->"moe.plushie.armourers_workshop.core.data.DataManager";
            case WHEEL->"org.omiyalab.nohorizon.model.ModelStore";
        },asset.kind().name());
    }
    private static void require(String name,String label)throws IOException {
        try{Class.forName(name,false,VehiclePackInstaller.class.getClassLoader());}
        catch(LinkageError|ClassNotFoundException e){throw new IOException("缺少或不兼容的资源模组："+label,e);}
    }
    /** All destinations and conflicts are checked before creating any files. */
    public static void installFiles(VehiclePack.Contents pack,Path game,Path world)throws IOException {
        Map<Path,byte[]> plan=new LinkedHashMap<>();
        for(var asset:pack.assets())switch(asset.kind()){
            case INSTRUMENT -> {
                var dir = com.shanhaii.omiyadashpanels.instrument.InstrumentPack.directory(world == null ? game : world, asset.id());
                for (var file : asset.files().entrySet()) plan.put(VehiclePack.inside(dir,file.getKey()),file.getValue());
            }
            case BOGEY->{for(var f:asset.files().entrySet()){
                plan.put(VehiclePack.inside(game,"config/omiya_simurail/models/"+asset.id()+"/"+f.getKey()),f.getValue());
                plan.put(VehiclePack.inside(game,"config/omiya_simurail/shared/"+asset.id()+"/"+f.getKey()),f.getValue());
            }}
            case DOOR->plan.put(VehiclePack.inside(game,"omiyadoors/cache/"+asset.id()+".bin"),asset.files().get("data.bin"));
            case WHEEL->{
                plan.put(VehiclePack.inside(game,"no_horizon_custom_wheels/models/"+asset.id()+".bbmodel"),asset.files().get("model.bbmodel"));
                if(world!=null)plan.put(VehiclePack.inside(world,"no_horizon_custom_wheels/models/"+asset.id()+".bbmodel"),asset.files().get("model.bbmodel"));
            }
            case SKIN->{ /* Installed by AW's database API, never by copying an old cache. */ }
        }
        for (var entry : plan.entrySet()) {
            Path path = entry.getKey();
            if (!Files.exists(path)) continue;
            int limit = VehiclePack.fileLimit(path.getFileName().toString());
            if (!Files.isRegularFile(path) || !Arrays.equals(VehiclePack.readFile(path, limit), entry.getValue()))
                throw new IOException("同 ID 资源内容冲突，未覆盖：" + path);
        }
        List<Path> created=new ArrayList<>();
        try{
            for(var e:plan.entrySet())if(!Files.exists(e.getKey())){writeNew(e.getKey(),e.getValue());created.add(e.getKey());}
        }catch(IOException e){for(Path p:created)try{Files.deleteIfExists(p);}catch(IOException cleanup){e.addSuppressed(cleanup);}throw e;}
    }
    public static void writeNew(Path file,byte[] bytes)throws IOException {
        Files.createDirectories(file.getParent());Path temp=Files.createTempFile(file.getParent(),".vehicle-pack-",".tmp");
        try{Files.write(temp,bytes);Files.move(temp,file);}finally{Files.deleteIfExists(temp);}
    }
    /** A null requested ID makes AW deduplicate or allocate; its explicit-ID API would overwrite. */
    public static Map<String,String> installSkins(VehiclePack.Contents pack)throws IOException {
        Map<String,String> mapping=new LinkedHashMap<>();
        if(pack.assets().stream().noneMatch(a->a.kind()==VehiclePack.Kind.SKIN))return mapping;
        try{
            Class<?> type=Class.forName("moe.plushie.armourers_workshop.core.data.DataManager");Object manager=type.getMethod("getInstance").invoke(null);
            if(!Boolean.TRUE.equals(type.getMethod("isConnected").invoke(manager)))throw new IOException("时装数据库尚未就绪，请进入世界后重试");
            // Validate every skin before saving the first, so malformed files cannot leave half an import.
            Class<?> serializer=Class.forName("moe.plushie.armourers_workshop.core.skin.serializer.SkinSerializer");
            var read=Arrays.stream(serializer.getMethods()).filter(m->m.getName().equals("readFromStream")&&m.getParameterCount()==2&&m.getParameterTypes()[1]==InputStream.class).findFirst().orElseThrow();
            for(var a:pack.assets())if(a.kind()==VehiclePack.Kind.SKIN)
                if(read.invoke(null,null,new ByteArrayInputStream(a.files().get("skin.armour")))==null)throw new IOException("无效的时装模型："+a.id());
            for(var a:pack.assets())if(a.kind()==VehiclePack.Kind.SKIN){
                String id=(String)type.getMethod("saveSkinData",String.class,InputStream.class).invoke(manager,null,new ByteArrayInputStream(a.files().get("skin.armour")));
                if(id==null||id.isBlank())throw new IOException("时装数据库未返回模型 ID");
                mapping.put(a.id(),"db:"+id);
                invalidateSkin("db:"+id);
            }
            return mapping;
        }catch(Exception e){throw io("时装导入失败",e);}
    }
    public static void invalidateSkin(String id){
        try{Class<?> c=Class.forName("moe.plushie.armourers_workshop.core.skin.SkinLoader");c.getMethod("removeSkin",String.class).invoke(c.getMethod("getInstance").invoke(null),id);}catch(ReflectiveOperationException ignored){ }
    }
    /** AW queues local disk writes; a returned ID alone does not mean the skin is readable yet. */
    public static void verifySkins(VehiclePack.Contents pack,Map<String,String> mapping)throws Exception {
        if(mapping.isEmpty())return;
        Class<?> type=Class.forName("moe.plushie.armourers_workshop.core.data.DataManager");Object manager=type.getMethod("getInstance").invoke(null);
        for(var a:pack.assets())if(a.kind()==VehiclePack.Kind.SKIN){
            try(var in=(InputStream)type.getMethod("loadSkinData",String.class).invoke(manager,mapping.get(a.id()).substring(3))){
                if(!Arrays.equals(a.files().get("skin.armour"),in.readNBytes(VehiclePack.MAX_FILE+1)))throw new IOException("时装数据库写入尚未完成："+a.id());
            }
        }
    }
    public static Path saveBlueprint(VehiclePack.Contents pack,Map<String,String> skins,Path game)throws IOException {
        var tag=VehiclePack.readBlueprint(pack.blueprint());VehiclePack.remapSkins(tag.get("sub_levels"),skins);
        byte[] bytes=VehiclePack.writeBlueprint(tag);String name=pack.name()+"-车包";
        Path path=VehiclePack.inside(game,"Sable-Schematics/"+name+".nbt");
        for(int i=2;Files.exists(path);i++){
            if(Arrays.equals(VehiclePack.readFile(path,VehiclePack.MAX_BLUEPRINT),bytes))return path;
            path=VehiclePack.inside(game,"Sable-Schematics/"+name+"-"+i+".nbt");
        }
        writeNew(path,bytes);return path;
    }
    public static IOException io(String prefix,Throwable error){
        while(error.getCause()!=null)error=error.getCause();return new IOException(prefix+"："+String.valueOf(error.getMessage()),error);
    }
}
