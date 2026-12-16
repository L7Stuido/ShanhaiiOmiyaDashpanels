package com.shanhaii.omiyadashpanels.instrument;

import com.google.gson.*;
import com.shanhaii.omiyadashpanels.trainpack.VehiclePack;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Published versions are immutable. The hash covers the exact definition and embedded model. */
public record InstrumentPack(String hash, Instrument definition, Map<String,byte[]> files) {
    public static final String KEY="instrument_hash", ID="instrument_id", SPEC="definition.json", MODEL="model.bbmodel";
    public static final int LIMIT = VehiclePack.MAX_BBMODEL;
    public record Manifest(String format,int version,String name,List<String> versions) {}
    public byte[] model() { return files.get(MODEL); }
    public String spec() { return new String(files.get(SPEC),UTF_8); }

    public static InstrumentPack create(Instrument d,byte[] bytes) throws IOException {
        return read(null,Map.of(SPEC,Instrument.JSON.toJson(d).getBytes(UTF_8),MODEL,bytes));
    }
    public static InstrumentPack read(String expected,Map<String,byte[]> files) throws IOException {
        if(!files.keySet().equals(Set.of(SPEC,MODEL)) || files.get(SPEC).length>48000)
            throw new IOException("仪表资源布局或大小不正确");
        if (files.get(MODEL).length > LIMIT) throw new IOException("BB 模型超过 50 MiB");
        String hash=VehiclePack.hash((VehiclePack.hash(files.get(SPEC))+VehiclePack.hash(files.get(MODEL))).getBytes(UTF_8));
        if(expected!=null && !hash.equals(expected)) throw new IOException("元件内容校验失败");
        try {
            Instrument d=Instrument.JSON.fromJson(new String(files.get(SPEC),UTF_8),Instrument.class);
            d.validate();
            JsonObject root=JsonParser.parseString(new String(files.get(MODEL),UTF_8)).getAsJsonObject();
            checkModel(root);
            var clips=BbAnimation.read(root);
            for(var c:d.channels) if(!c.clip.isBlank()) {
                var clip=clips.stream().filter(a->a.id().equals(c.clip)||a.name().equals(c.clip)).findFirst()
                        .orElseThrow(()->new IOException("找不到动画 "+c.clip));
                if(!clip.unsupported().isEmpty())throw new IOException(c.clip+" · "+clip.unsupported());
            }
            return new InstrumentPack(hash,d,Map.copyOf(files));
        } catch(RuntimeException e) {throw new IOException("仪表定义无效 · "+e.getMessage(),e);}
    }
    private static void checkModel(JsonObject root) throws IOException {
        var elements=root.getAsJsonArray("elements");
        if(elements==null||elements.isEmpty()||elements.size()>4096) throw new IOException("BB 元素数量应为 1–4096");
        int faces=0;
        for(var element:elements) {
            var obj=element.getAsJsonObject();
            if(obj.has("faces"))faces+=obj.getAsJsonObject("faces").size();
        }
        if(faces>64000)throw new IOException("模型面数超过 64000");
        long pixels = 0;
        if(root.has("textures") && root.getAsJsonArray("textures").size() > 512) throw new IOException("贴图数量超限");
        if(root.has("textures"))for(var el:root.getAsJsonArray("textures")){
            var tex=el.getAsJsonObject();
            if(!tex.has("source") || !tex.get("source").getAsString().startsWith("data:image/png;base64,"))
                throw new IOException("请嵌入 PNG 贴图");
            var raw = Base64.getDecoder().decode(tex.get("source").getAsString().substring(22));
            var header = java.nio.ByteBuffer.wrap(raw);
            if (raw.length < 33 || header.getLong(0) != 0x89504e470d0a1a0aL || header.getInt(12) != 0x49484452)
                throw new IOException("PNG 文件头无效");
            int width = header.getInt(16), height = header.getInt(20);
            if (width < 1 || height < 1 || width > 8192 || height > 8192 || (pixels += (long)width * height) > 33554432)
                throw new IOException("PNG 尺寸超限");
        }
    }
    public static byte[] importModel(Path path) throws IOException {
        var root=JsonParser.parseString(new String(VehiclePack.readFile(path,LIMIT),UTF_8)).getAsJsonObject();
        long embeddedBytes = 0;
        if(root.has("textures"))for(var el:root.getAsJsonArray("textures")){
            var tex=el.getAsJsonObject();
            if(!tex.has("source")||!tex.get("source").getAsString().startsWith("data:")){
                String name=tex.get("name").getAsString();
                if(!name.toLowerCase(Locale.ROOT).endsWith(".png"))throw new IOException("需要 PNG 贴图");
                Path texture = VehiclePack.inside(path.toAbsolutePath().getParent(), name);
                byte[] png = VehiclePack.readFile(texture, (int) ((LIMIT - embeddedBytes) / 4 * 3));
                embeddedBytes += (png.length + 2L) / 3 * 4;
                tex.addProperty("source","data:image/png;base64,"+Base64.getEncoder().encodeToString(png));
            }
            tex.remove("path");
            tex.remove("relative_path");
        }
        byte[] data=root.toString().getBytes(UTF_8);
        if(data.length>LIMIT)throw new IOException("嵌入贴图后超过 50 MiB");
        checkModel(root);
        return data;
    }

    public static byte[] encode(String name,Collection<InstrumentPack> packs) throws IOException {
        VehiclePack.checkName(name);
        var entries=new TreeMap<String,byte[]>();
        var hashes=new TreeSet<String>();
        for(var p:packs) {
            hashes.add(p.hash);
            p.files.forEach((file,bytes)->entries.put(p.hash+"/"+file,bytes));
        }
        if(hashes.isEmpty()||hashes.size()>256)throw new IOException("请选择 1–256 个元件");
        var manifest=new Manifest("omiya-instrument-pack",1,name,List.copyOf(hashes));
        entries.put("manifest.json",Instrument.JSON.toJson(manifest).getBytes(UTF_8));
        return VehiclePack.zip(entries);
    }
    public static List<InstrumentPack> decode(byte[] zip) throws IOException {
        var entries=VehiclePack.unzip(zip);
        try {
            Manifest m=Instrument.JSON.fromJson(new String(entries.remove("manifest.json"),UTF_8),Manifest.class);
            if(!"omiya-instrument-pack".equals(m.format)||m.version!=1||m.versions.isEmpty()||m.versions.size()>256)
                throw new IOException("不支持的仪表包版本或数量");
            VehiclePack.checkName(m.name);
            var result=new ArrayList<InstrumentPack>();
            for(String hash:m.versions)result.add(read(hash,Map.of(SPEC,entries.remove(hash+"/"+SPEC),MODEL,entries.remove(hash+"/"+MODEL))));
            if(!entries.isEmpty())throw new IOException("包含未声明资源");
            return List.copyOf(result);
        }catch(RuntimeException e){throw new IOException("仪表包清单损坏",e);}
    }
    public static Path directory(Path root,String hash) throws IOException {
        if(!hash.matches("[a-f0-9]{64}"))throw new IOException("元件哈希无效");
        return VehiclePack.inside(root,"omiya_instruments/objects/"+hash);
    }
    public static InstrumentPack load(Path root,String hash) throws IOException {
        Path dir=directory(root,hash);
        return read(hash,Map.of(SPEC,VehiclePack.readFile(dir.resolve(SPEC),48000),MODEL,VehiclePack.readFile(dir.resolve(MODEL),LIMIT)));
    }
    public static synchronized void install(Path root,List<InstrumentPack> packs) throws IOException {
        var added=new ArrayList<Path>();
        try {
            for(var p:packs) {
                Path dir=directory(root,p.hash);
                if(Files.exists(dir)){load(root,p.hash);continue;}
                Files.createDirectories(dir.getParent());
                Path tmp=Files.createTempDirectory(dir.getParent(),".pending-");
                try {
                    for(var file:p.files.entrySet()) Files.write(tmp.resolve(file.getKey()),file.getValue());
                    Files.move(tmp,dir);
                    added.add(dir);
                }finally { removeTemporary(tmp); }
            }
        } catch(IOException error) {
            for(Path path:added)removeTemporary(path);
            throw error;
        }
    }
    private static void removeTemporary(Path path)throws IOException {
        Files.deleteIfExists(path.resolve(MODEL));
        Files.deleteIfExists(path.resolve(SPEC));
        Files.deleteIfExists(path);
    }
}
