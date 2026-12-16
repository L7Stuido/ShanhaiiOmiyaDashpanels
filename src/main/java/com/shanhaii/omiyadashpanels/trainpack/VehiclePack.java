package com.shanhaii.omiyadashpanels.trainpack;

import com.shanhaii.omiyadashpanels.instrument.InstrumentPack;

import com.google.gson.*;
import net.minecraft.nbt.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** Portable, bounded data archive. Never interprets archive paths as installation destinations. */
public final class VehiclePack {
    public static final int MAX_BBMODEL = 50 * 1024 * 1024;
    public static final int MAX_FILE = 32 * 1024 * 1024, MAX_BLUEPRINT = 16 * 1024 * 1024;
    public static final int MAX_TOTAL = 128 * 1024 * 1024, MAX_ZIP = MAX_TOTAL;
    public static final int MAX_ASSETS = 256, MAX_FILES = 2048;
    public enum Kind { BOGEY, DOOR, SKIN, WHEEL, INSTRUMENT }
    public record Asset(Kind kind, String id, Map<String, byte[]> files) { }
    public record Contents(String name, byte[] blueprint, List<Asset> assets) {
        public String summary() {
            return "转向架 " + count(Kind.BOGEY) + " · 门资源 " + count(Kind.DOOR)
                    + " · 时装 " + count(Kind.SKIN) + " · 轮组 " + count(Kind.WHEEL) + " · 仪表 " + count(Kind.INSTRUMENT);
        }
        private long count(Kind kind) { return assets.stream().filter(a -> a.kind == kind).count(); }
    }
    public record References(Set<String> bogeys, Map<String, byte[]> doors, Set<String> skins, Set<String> wheels, Set<String> instruments) { }
    private VehiclePack() { }

    public static CompoundTag readBlueprint(byte[] bytes) throws IOException {
        if (bytes.length == 0 || bytes.length > MAX_BLUEPRINT) throw new IOException("蓝图超过 16 MiB 限制");
        var tag = NbtIo.readCompressed(new ByteArrayInputStream(bytes), NbtAccounter.create(MAX_TOTAL));
        if (!tag.contains("sub_levels", Tag.TAG_LIST) || !tag.contains("version", Tag.TAG_INT))
            throw new IOException("不是有效的 Sable 蓝图");
        return tag;
    }
    public static byte[] writeBlueprint(CompoundTag tag) throws IOException {
        var out = new ByteArrayOutputStream(); NbtIo.writeCompressed(tag, out);
        if (out.size() > MAX_BLUEPRINT) throw new IOException("处理后的蓝图超过 16 MiB 限制");
        return out.toByteArray();
    }
    public static References references(CompoundTag blueprint) throws IOException {
        var refs = new References(new TreeSet<>(), new TreeMap<>(), new TreeSet<>(), new TreeSet<>(), new TreeSet<>());
        scan(blueprint.get("sub_levels"), refs, false, false, 0);
        if (refs.bogeys.size()+refs.doors.size()+refs.skins.size()+refs.wheels.size()+refs.instruments.size()>MAX_ASSETS)
            throw new IOException("车包引用超过 256 项");
        return refs;
    }
    private static void scan(Tag tag, References refs, boolean door, boolean skin, int depth) throws IOException {
        if (depth > 64) throw new IOException("蓝图数据嵌套过深");
        if (tag instanceof CompoundTag c) {
            if (c.contains("instrument_hash", Tag.TAG_STRING)) {
                String hash = c.getString("instrument_hash");
                if (!hash.matches("[a-f0-9]{64}")) throw new IOException("仪表哈希无效");
                refs.instruments.add(hash);
            }
            if (c.contains("bbmodel_id", Tag.TAG_STRING) && !c.getString("bbmodel_id").isBlank()) {
                String id=c.getString("bbmodel_id"); checkId(id); refs.bogeys.add(id);
            }
            if (c.contains("NoHorizonCustomWheel")) {
                var wheel=c.getCompound("NoHorizonCustomWheel");
                if (wheel.hasUUID("Model")) refs.wheels.add(wheel.getUUID("Model").toString());
            }
            if (skin && c.contains("Identifier", Tag.TAG_STRING)) {
                String id=c.getString("Identifier");
                if (!id.isBlank()) { if(id.length()>512)throw new IOException("皮肤标识过长"); refs.skins.add(id); }
            }
            if (door) {
                doorRef(c,"ModelHash","ModelData",refs);
                doorRef(c,"AttachedHash","AttachedModel",refs);
                doorRef(c,"Hash","Data",refs);
            }
            for(String key:c.getAllKeys()) scan(c.get(key),refs,door||key.equals("DoorDefinition"),key.equals("Skin")||key.equals("armourers_workshop:skin"),depth+1);
        } else if(tag instanceof ListTag list) for(Tag child:list)scan(child,refs,door,skin,depth+1);
    }
    private static void doorRef(CompoundTag c,String hashKey,String dataKey,References refs)throws IOException {
        String hash=c.getString(hashKey);byte[] data=c.getByteArray(dataKey);
        if(data.length>0){String actual=hash(data);if(!hash.isEmpty()&&!actual.equals(hash))throw new IOException("车门内嵌资源哈希不一致");hash=actual;}
        if(hash.isEmpty())return;
        if(!hash.matches("[0-9a-f]{64}"))throw new IOException("车门资源哈希无效");
        if(data.length>0||!refs.doors.containsKey(hash))refs.doors.put(hash,data);
    }
    /** Only skin descriptors are rewritten; numeric transforms and unrelated strings are preserved. */
    public static void remapSkins(Tag tag,Map<String,String> mapping) { remapSkins(tag,mapping,false); }
    private static void remapSkins(Tag tag,Map<String,String> mapping,boolean skin) {
        if(tag instanceof CompoundTag c){
            if(skin&&c.contains("Identifier",Tag.TAG_STRING)&&mapping.containsKey(c.getString("Identifier")))
                c.putString("Identifier",mapping.get(c.getString("Identifier")));
            for(String key:c.getAllKeys())remapSkins(c.get(key),mapping,key.equals("Skin")||key.equals("armourers_workshop:skin"));
        }else if(tag instanceof ListTag l)for(Tag t:l)remapSkins(t,mapping,skin);
    }

    public static Contents collect(Path blueprint, Path game, Path preferredWorld) throws IOException {
        return collect(blueprint,game,preferredWorld,false);
    }
    public static Contents collect(Path blueprint,Path game,Path preferredWorld,boolean serverExport)throws IOException {
        byte[] bytes=readFile(blueprint,MAX_BLUEPRINT);var nbt=readBlueprint(bytes);var refs=references(nbt);
        List<Asset> assets=new ArrayList<>();
        for(String id:refs.bogeys){
            Path shared=game.resolve("config/omiya_simurail/shared").resolve(id),local=game.resolve("config/omiya_simurail/models").resolve(id);
            Map<String,byte[]> files;
            if(Files.isDirectory(shared))files=modelDirectory(shared);
            else if(Files.isDirectory(local))files=modelDirectory(local);
            else {
                byte[] embedded=findEmbeddedModel(nbt.getCompound("global_extra_data"),id);
                if(embedded==null)throw new IOException("缺少转向架模型包："+id);
                files=unzip(embedded);validateModelFiles(files);
            }
            assets.add(new Asset(Kind.BOGEY,id,files));
        }
        for(var e:refs.doors.entrySet()) {
            byte[] data=e.getValue().length>0?e.getValue():readFile(game.resolve("omiyadoors/cache").resolve(e.getKey()+".bin"),MAX_FILE);
            if(!hash(data).equals(e.getKey()))throw new IOException("车门缓存损坏："+e.getKey());
            assets.add(new Asset(Kind.DOOR,e.getKey(),Map.of("data.bin",data)));
        }
        for(String id:refs.skins)if(!serverExport || !id.startsWith("db:"))assets.add(new Asset(Kind.SKIN,id,Map.of("skin.armour",findSkin(id,game,preferredWorld))));
        if (!serverExport) for (String hash : refs.instruments) {
            Path root = preferredWorld != null && Files.isDirectory(InstrumentPack.directory(preferredWorld, hash)) ? preferredWorld : game;
            assets.add(new Asset(Kind.INSTRUMENT, hash, InstrumentPack.load(root, hash).files()));
        }
        for(String id:refs.wheels){
            Path file=game.resolve("no_horizon_custom_wheels/models").resolve(id+".bbmodel");
            if(!Files.isRegularFile(file)&&preferredWorld!=null)file=preferredWorld.resolve("no_horizon_custom_wheels/models").resolve(id+".bbmodel");
            assets.add(new Asset(Kind.WHEEL,id,Map.of("model.bbmodel",readFile(file,MAX_BBMODEL))));
        }
        String name=blueprint.getFileName().toString().replaceFirst("\\.nbt$","");checkName(name);
        var result=new Contents(name,bytes,List.copyOf(assets));validate(result,serverExport);return result;
    }

    static Contents completeExport(Contents draft,Path world)throws IOException {
        var assets=new ArrayList<>(draft.assets());
        long used=draft.blueprint().length;
        for(var a:assets)for(var bytes:a.files().values())used+=bytes.length;
        var refs = references(readBlueprint(draft.blueprint()));
        for (String hash : refs.instruments()) {
            var instrument = InstrumentPack.load(world, hash);
            used += instrument.model().length + instrument.files().get(InstrumentPack.SPEC).length;
            if (used > MAX_TOTAL) throw new IOException("车包过大");
            assets.add(new Asset(Kind.INSTRUMENT, hash, instrument.files()));
        }
        for(String id:refs.skins()){
            if(!id.startsWith("db:"))continue;
            String key=id.substring(3);checkId(key);
            Path file=inside(world.normalize(),"skin-database/objects/"+key+"/1");
            if(!Files.isRegularFile(file))throw new IOException("来源服务器存档缺少皮肤 "+id);
            byte[] skin=readFile(file,(int)Math.min(MAX_FILE,MAX_TOTAL-used));used+=skin.length;
            assets.add(new Asset(Kind.SKIN,id,Map.of("skin.armour",skin)));
        }
        return new Contents(draft.name(),draft.blueprint(),List.copyOf(assets));
    }
    private static byte[] findEmbeddedModel(Tag tag,String id){
        if(tag instanceof CompoundTag c){if(c.contains("models",Tag.TAG_COMPOUND)&&c.getCompound("models").contains(id,Tag.TAG_BYTE_ARRAY))return c.getCompound("models").getByteArray(id);
            for(String key:c.getAllKeys()){byte[] b=findEmbeddedModel(c.get(key),id);if(b!=null)return b;}}
        return null;
    }
    private static byte[] findSkin(String id,Path game,Path preferredWorld)throws IOException {
        if(id.startsWith("db:")){
            String key=id.substring(3);checkId(key);
            if(preferredWorld!=null){Path p=preferredWorld.resolve("skin-database/objects").resolve(key).resolve("1");if(Files.isRegularFile(p))return readFile(p,MAX_FILE);}
            byte[] found=null;String digest=null;
            Path saves=game.resolve("saves");
            if(Files.isDirectory(saves))try(var worlds=Files.list(saves)){
                for(Path world:worlds.filter(Files::isDirectory).toList()){
                    Path p=world.resolve("skin-database/objects").resolve(key).resolve("1");if(!Files.isRegularFile(p))continue;
                    byte[] candidate=readFile(p,MAX_FILE);String h=hash(candidate);
                    if(digest!=null&&!digest.equals(h))throw new IOException("多个存档包含不同的同 ID 皮肤："+id+"；请进入来源存档导出");
                    digest=h;found=candidate;
                }
            }
            if(found!=null)return found;
            throw new IOException("缺少皮肤数据库对象："+id+"；请在来源存档导出（客户端缓存不能直接代替）");
        }
        if(id.startsWith("fs:")||id.startsWith("ws:")||!id.contains(":")){
            String relative=id.contains(":")?id.substring(3):id;
            while(relative.startsWith("/"))relative=relative.substring(1);
            Path path=inside(game.resolve("armourers_workshop/skin-library"),relative);
            if(!Files.isRegularFile(path))path=inside(game.resolve("armourers_workshop/skin-library"),relative+".armour");
            return readFile(path,MAX_FILE);
        }
        throw new IOException("皮肤引用暂不能离线解析："+id+"；请先将其保存到本地皮肤库/数据库");
    }
    private static Map<String,byte[]> modelDirectory(Path directory)throws IOException {
        Map<String,byte[]> files=new TreeMap<>();long total=0;
        try(var stream=Files.walk(directory)){
            for(Path p:stream.filter(Files::isRegularFile).toList()){
                String name=directory.relativize(p).toString().replace('\\','/');
                if(!modelFile(name))continue;
                byte[] bytes=readFile(p,fileLimit(name));total+=bytes.length;
                if(total>MAX_TOTAL||files.size()>=MAX_FILES)throw new IOException("模型包过大");
                files.put(name,bytes);
            }
        }
        validateModelFiles(files);return files;
    }
    static int fileLimit(String name) {
        return name.toLowerCase(Locale.ROOT).endsWith(".bbmodel") ? MAX_BBMODEL : MAX_FILE;
    }
    private static boolean modelFile(String name){String n=name.toLowerCase(Locale.ROOT);return n.endsWith(".bbmodel")||n.endsWith(".png")||n.endsWith(".jpg")||n.endsWith(".jpeg");}
    private static void validateModelFiles(Map<String,byte[]> files)throws IOException {
        if(files.keySet().stream().noneMatch(p->p.toLowerCase(Locale.ROOT).endsWith(".bbmodel")))throw new IOException("转向架资源缺少 .bbmodel");
        for(String p:files.keySet()){checkPath(p);if(!modelFile(p))throw new IOException("模型包包含不支持的文件："+p);}
        for(var file:files.entrySet())if(file.getKey().toLowerCase(Locale.ROOT).endsWith(".bbmodel")){
            try{
                var root=JsonParser.parseString(new String(file.getValue(),StandardCharsets.UTF_8)).getAsJsonObject();
                if(!root.has("textures"))continue;
                for(var element:root.getAsJsonArray("textures")){
                    if(!element.isJsonObject())continue;var texture=element.getAsJsonObject();
                    if(texture.has("source")&&texture.get("source").isJsonPrimitive()&&texture.get("source").getAsString().toLowerCase(Locale.ROOT).startsWith("data:image/"))continue;
                    String ref="";for(String key:List.of("relative_path","name","path","source"))
                        if(texture.has(key)&&texture.get(key).isJsonPrimitive()&&!texture.get(key).getAsString().isBlank()){ref=texture.get(key).getAsString();break;}
                    if(ref.isBlank())continue;
                    String relative=Path.of(ref.replace('\\','/')).normalize().toString().replace('\\','/');checkPath(relative);
                    Path parent=Path.of(file.getKey()).getParent();String resolved=(parent==null?Path.of(relative):parent.resolve(relative)).toString().replace('\\','/');
                    if(!files.containsKey(resolved))throw new IOException("转向架缺少外置贴图："+resolved);
                }
            }catch(RuntimeException e){throw new IOException("无效的转向架模型："+file.getKey(),e);}
        }
    }

    public static byte[] encode(Contents pack)throws IOException {
        return encode(pack,false);
    }
    public static byte[] encode(Contents pack,boolean draft)throws IOException {
        validate(pack,draft);Map<String,byte[]> entries=new LinkedHashMap<>();entries.put("blueprint/vehicle.nbt",pack.blueprint);
        JsonObject manifest=new JsonObject();manifest.addProperty("format",draft?"omiya-export-draft":"omiya-vehicle-pack");manifest.addProperty("version",pack.assets.stream().anyMatch(a -> a.kind == Kind.INSTRUMENT) ? 2 : 1);
        manifest.addProperty("name",pack.name);manifest.addProperty("minecraft","1.21.1");manifest.addProperty("blueprint_sha256",hash(pack.blueprint));
        JsonArray assets=new JsonArray();int index=0;
        for(Asset a:pack.assets){JsonObject object=new JsonObject();object.addProperty("kind",a.kind.name());object.addProperty("id",a.id);
            JsonArray files=new JsonArray();for(var f:new TreeMap<>(a.files).entrySet()){
                String entry="assets/"+index+"/"+f.getKey();JsonObject info=new JsonObject();info.addProperty("name",f.getKey());info.addProperty("entry",entry);
                info.addProperty("size",f.getValue().length);info.addProperty("sha256",hash(f.getValue()));files.add(info);entries.put(entry,f.getValue());
            }object.add("files",files);assets.add(object);index++;
        }
        manifest.add("assets",assets);entries.put("manifest.json",new GsonBuilder().setPrettyPrinting().create().toJson(manifest).getBytes(StandardCharsets.UTF_8));
        return zip(entries);
    }
    public static Contents decode(byte[] bytes)throws IOException {return decode(bytes,false);}
    static Contents decode(byte[] bytes,boolean draft)throws IOException {
        try{
            Map<String,byte[]> entries=unzip(bytes);byte[] manifestBytes=entries.remove("manifest.json");
            if(manifestBytes==null||manifestBytes.length>1024*1024)throw new IOException("缺少或过大的车包清单");
            JsonObject m=JsonParser.parseString(new String(manifestBytes,StandardCharsets.UTF_8)).getAsJsonObject();
            if(!m.get("format").getAsString().equals(draft?"omiya-export-draft":"omiya-vehicle-pack")||!Set.of(1,2).contains(m.get("version").getAsInt()))throw new IOException("不支持的车包格式版本");
            if(!m.get("minecraft").getAsString().equals("1.21.1"))throw new IOException("车包游戏版本不匹配");
            byte[] blueprint=entries.remove("blueprint/vehicle.nbt");
            if(blueprint==null||!hash(blueprint).equals(m.get("blueprint_sha256").getAsString()))throw new IOException("蓝图校验失败");
            List<Asset> assets=new ArrayList<>();
            for(JsonElement element:m.getAsJsonArray("assets")){
                if(assets.size()>=MAX_ASSETS)throw new IOException("资源数量超限");
                var o=element.getAsJsonObject();Map<String,byte[]> files=new TreeMap<>();
                for(JsonElement f:o.getAsJsonArray("files")){
                    var info=f.getAsJsonObject();String name=info.get("name").getAsString();checkPath(name);
                    byte[] data=entries.remove(info.get("entry").getAsString());
                    if(data==null||data.length!=info.get("size").getAsInt()||!hash(data).equals(info.get("sha256").getAsString())||files.put(name,data)!=null)
                        throw new IOException("资源校验失败："+name);
                }
                assets.add(new Asset(Kind.valueOf(o.get("kind").getAsString()),o.get("id").getAsString(),files));
            }
            if(!entries.isEmpty())throw new IOException("车包含有清单之外的文件");
            var result=new Contents(m.get("name").getAsString(),blueprint,List.copyOf(assets));validate(result,draft);return result;
        }catch(RuntimeException e){throw new IOException("车包清单无效："+e.getMessage(),e);}
    }
    public static void validate(Contents pack)throws IOException {validate(pack,false);}
    private static void validate(Contents pack,boolean draft)throws IOException {
        checkName(pack.name);var refs=references(readBlueprint(pack.blueprint));
        if(pack.assets.size()>MAX_ASSETS)throw new IOException("资源数量超限");
        Set<String> seen=new HashSet<>();long total=pack.blueprint.length;int count=0;
        for(Asset a:pack.assets){
            if(a.id.length()>512||!seen.add(a.kind+":"+a.id))throw new IOException("重复或无效资源 ID");
            if(a.kind!=Kind.SKIN)checkId(a.id);
            String single=switch(a.kind){case DOOR->"data.bin";case SKIN->"skin.armour";case WHEEL->"model.bbmodel";default->null;};
            if(single!=null&&(a.files.size()!=1||!a.files.containsKey(single)))throw new IOException("资源文件布局无效");
            for(var f:a.files.entrySet()){
                checkPath(f.getKey());total+=f.getValue().length;count++;
                if(f.getValue().length==0||f.getValue().length>fileLimit(f.getKey())||total>MAX_TOTAL||count>MAX_FILES-2)throw new IOException("资源大小/数量超过限制");
            }
            if(a.kind==Kind.BOGEY)validateModelFiles(a.files);
            if(a.kind==Kind.INSTRUMENT)InstrumentPack.read(a.id,a.files);
            if(a.kind==Kind.DOOR&&!hash(a.files.get("data.bin")).equals(a.id))throw new IOException("车门哈希与文件不符");
            if(a.kind==Kind.WHEEL){byte[] digest=digest(a.files.get("model.bbmodel"));digest[6]=(byte)((digest[6]&15)|128);digest[8]=(byte)((digest[8]&63)|128);
                var b=java.nio.ByteBuffer.wrap(digest);if(!new UUID(b.getLong(),b.getLong()).toString().equals(a.id))throw new IOException("轮组 UUID 与内容不符");}
        }
        Set<String> needed=new HashSet<>();refs.bogeys.forEach(id->needed.add(Kind.BOGEY+":"+id));refs.skins.stream().filter(id->!draft || !id.startsWith("db:")).forEach(id->needed.add(Kind.SKIN+":"+id));
        if(!draft)refs.instruments.forEach(id->needed.add(Kind.INSTRUMENT+":"+id));
        refs.doors.keySet().forEach(id->needed.add(Kind.DOOR+":"+id));refs.wheels.forEach(id->needed.add(Kind.WHEEL+":"+id));
        if(!seen.equals(needed))throw new IOException("车包资源与蓝图引用不匹配，存在缺失或多余资源");
    }
    public static byte[] zip(Map<String,byte[]> entries) throws IOException {
        if (entries.size() > MAX_FILES) throw new IOException("ZIP 文件数量超限");
        long total = 0;
        for (var entry : entries.entrySet()) {
            checkPath(entry.getKey());
            int size = entry.getValue().length;
            total += size;
            if (size > fileLimit(entry.getKey()) || total > MAX_TOTAL)
                throw new IOException("ZIP 文件或解压总大小超限：" + entry.getKey());
        }
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out)) {
            for (var entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
                if (out.size() > MAX_ZIP) throw new IOException("ZIP 超过 128 MiB");
            }
        }
        if (out.size() > MAX_ZIP) throw new IOException("ZIP 超过 128 MiB");
        return out.toByteArray();
    }
    public static Map<String,byte[]> unzip(byte[] bytes) throws IOException {
        if (bytes.length == 0 || bytes.length > MAX_ZIP) throw new IOException("ZIP 大小超过限制");
        Map<String,byte[]> result = new LinkedHashMap<>();
        int remaining = MAX_TOTAL;
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                checkPath(name);
                if (entry.isDirectory()) continue;
                if (result.size() >= MAX_FILES) throw new IOException("ZIP 文件数量超限");
                int limit = Math.min(fileLimit(name), remaining);
                byte[] data = zip.readNBytes(limit + 1);
                if (data.length > limit) throw new IOException("ZIP 文件或解压总大小超限：" + name);
                remaining -= data.length;
                if (result.put(name, data) != null) throw new IOException("ZIP 含重复路径");
            }
        }
        return result;
    }
    public static byte[] readFile(Path file,int limit)throws IOException {
        if(Files.isSymbolicLink(file))throw new IOException("资源不能是符号链接："+file);
        try(var in=Files.newInputStream(file)){byte[] data=in.readNBytes(limit+1);if(data.length>limit)throw new IOException("文件过大："+file);return data;}
        catch(NoSuchFileException e){throw new IOException("缺少资源："+file,e);}
    }
    public static Path inside(Path root,String relative)throws IOException {
        checkPath(relative);root=root.toAbsolutePath().normalize();Path p=root.resolve(relative).normalize();
        if(!p.startsWith(root))throw new IOException("资源路径越界");
        for(Path at=p;at!=null;at=at.getParent())if(Files.isSymbolicLink(at))throw new IOException("资源路径含符号链接");return p;
    }
    public static void checkPath(String path)throws IOException {
        if(path.chars().anyMatch(c->c<32||"<>\"|?*".indexOf(c)>=0))throw new IOException("资源路径含非法字符");
        if(path.isEmpty()||path.length()>512||path.startsWith("/")||path.contains("\\")||path.contains(":")||path.contains("\u0000"))throw new IOException("无效的资源路径");
        for(String part:path.split("/"))if(part.equals(".")||part.equals("..")||part.isEmpty()||part.endsWith(".")||part.endsWith(" ")||part.matches("(?i)(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(\\..*)?"))throw new IOException("无效的资源路径");
    }
    public static void checkId(String id)throws IOException {if(!id.matches("[A-Za-z0-9_-]{1,160}"))throw new IOException("不支持的资源 ID："+id);}
    public static void checkName(String name)throws IOException {if(name.isBlank()||name.length()>100||name.contains("..")||name.matches(".*[\\\\/:*?\"<>|\\p{Cntrl}].*"))throw new IOException("无效的车包名称");checkPath(name);}
    public static String hash(byte[] bytes){return HexFormat.of().formatHex(digest(bytes));}
    private static byte[] digest(byte[] bytes){try{return MessageDigest.getInstance("SHA-256").digest(bytes);}catch(Exception e){throw new IllegalStateException(e);}}
}
