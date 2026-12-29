package com.shanhaii.omiyadashpanels.consist;

import com.google.gson.*;
import com.shanhaii.omiyadashpanels.trainpack.VehiclePack;
import dev.rew1nd.sableschematicapi.blueprint.SableBlueprint;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardCopyOption.*;

/** One library per save. Only the server thread publishes complete placements. */
final class ConsistLibrary {
    private final Path root;
    private JsonObject index;
    private final Map<String, JsonObject> legacyGeometry = new HashMap<>();
    private final Map<String, DeskPermissions> unattendedDesks = new HashMap<>();
    private static final int MAX_CARS = 64;
    private static final int MAX_SIDE = 128 * 1024;
    private static final List<String> CONNECTIONS = List.of("mu", "bp", "inside", "outside");
    private static final List<String> SWITCHES = List.of("ats", "pant", "lights", "salon", "desk", "unattended");

    ConsistLibrary(Path root) throws IOException {
        this.root = root;
        Files.createDirectories(root.resolve("blueprints"));
        Files.createDirectories(root.resolve("jobs"));
        Path path = root.resolve("catalog.json");
        if (Files.exists(path)) {
            index = load(path);
        } else {
            index = new JsonObject();
            index.add("entries", new JsonObject());
            index.add("points", new JsonObject());
        }
    }

    private static JsonObject load(Path path) throws IOException {
        try (var reader = Files.newBufferedReader(path, UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    static String digest(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String key(String value) {
        return digest(value.getBytes(UTF_8));
    }

    private static void replace(Path destination, byte[] content) throws IOException {
        Path temp = Files.createTempFile(destination.getParent(), "publish-", ".tmp");
        try {
            Files.write(temp, content);
            try {
                Files.move(temp, destination, ATOMIC_MOVE, REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp, destination, REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private Path objectPath(String hash) {
        if (!hash.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("无效的蓝图摘要");
        return root.resolve("blueprints").resolve(hash + ".nbt");
    }

    private Path jobPath(String job) {
        return root.resolve("jobs").resolve(key(job) + ".json");
    }

    JsonObject job(String job) throws IOException {
        Path file = jobPath(job);
        return Files.exists(file) ? load(file) : null;
    }

    void saveJob(String job, JsonObject record) throws IOException {
        replace(jobPath(job), record.toString().getBytes(UTF_8));
    }

    private void publish(JsonObject updated) throws IOException {
        replace(root.resolve("catalog.json"), updated.toString().getBytes(UTF_8));
        index = updated;
    }

    boolean exists(String hash) {
        return hash != null && hash.matches("[0-9a-f]{64}")
                && index.getAsJsonObject("entries").has(hash) && Files.isRegularFile(objectPath(hash));
    }

    byte[] read(String hash) throws IOException {
        byte[] bytes = storedBytes(hash);
        if (!digest(bytes).equals(hash)) throw new IOException("蓝图摘要不匹配 " + hash);
        return bytes;
    }

    private byte[] storedBytes(String hash) throws IOException {
        if (!exists(hash)) throw new IOException("找不到单节蓝图 " + hash);
        Path file = objectPath(hash);
        if (Files.size(file) > VehiclePack.MAX_BLUEPRINT) throw new IOException("单节蓝图超出限制");
        return Files.readAllBytes(file);
    }

    // Old modules always wrote allow_unattended=false because the field defaulted to false.
    // A configured marker distinguishes a new explicit denial from that legacy default.
    record DeskPermissions(Set<String> allowed, Set<String> denied, Set<String> ambiguous) {}
    static DeskPermissions deskPermissions(Iterable<net.minecraft.nbt.CompoundTag> panels) {
        var desks = new HashMap<String,List<net.minecraft.nbt.CompoundTag>>();
        for (var panel : panels) {
            var modules = panel.getList("modules", net.minecraft.nbt.Tag.TAG_COMPOUND);
            for (int i = 0; i < modules.size(); i++) {
                var desk = modules.getCompound(i);
                if (!"reverser_addon:train_control".equals(desk.getString("type"))) continue;
                String name = desk.getString("name");
                if (!name.isBlank()) desks.computeIfAbsent(name,key->new ArrayList<>()).add(desk);
            }
        }
        var allowed=new HashSet<String>();
        var denied=new HashSet<String>();
        var ambiguous=new HashSet<String>();
        desks.forEach((name,entries)->{
            if(entries.size()!=1){ambiguous.add(name);return;}
            var desk=entries.getFirst();
            if(com.shanhaii.dashpanels.reverser.content.TrainControlModule.loadUnattendedPermission(desk))allowed.add(name);
            else denied.add(name);
        });
        return new DeskPermissions(Set.copyOf(allowed),Set.copyOf(denied),Set.copyOf(ambiguous));
    }

    private static DeskPermissions deskPermissions(SableBlueprint blueprint) {
        return deskPermissions(blueprint.subLevels().stream().flatMap(body -> body.blockEntities().stream()).toList());
    }

    private DeskPermissions permissions(String id, int count, int indexInTrain) {
        var stock = index.getAsJsonObject("entries").getAsJsonObject(id);
        if (stock == null || indexInTrain < 0 || indexInTrain >= count) return new DeskPermissions(Set.of(),Set.of(),Set.of());
        var cars = stock.getAsJsonArray("cars");
        if (cars == null || cars.size() != count) return new DeskPermissions(Set.of(),Set.of(),Set.of());
        String hash = text(cars.get(indexInTrain).getAsJsonObject(), "id", "");
        return unattendedDesks.computeIfAbsent(hash, key -> {
            try {
                return deskPermissions(decode(read(key)));
            } catch (IOException | RuntimeException e) {
                com.mojang.logging.LogUtils.getLogger().warn("Cannot verify cab permission for {}", key, e);
                return new DeskPermissions(Set.of(),Set.of(),Set.of());
            }
        });
    }

    boolean permitsDesk(String id, int count, int indexInTrain, String name) {
        return permissions(id,count,indexInTrain).allowed().contains(name);
    }

    String deskDenial(String id,int count,int indexInTrain,String name) {
        var permissions=permissions(id,count,indexInTrain);
        if(permissions.denied().contains(name))return "原蓝图明确关闭了无人值守许可。请用扳手打开本务总控模块设置中的“允许无人值守自动驾驶”，重新发布蓝图版本，或安排司机入座";
        if(permissions.ambiguous().contains(name))return "原蓝图中本务总控名称重复，无法安全核验无人值守许可。请在列车控制器配置页为本务总控设置唯一名称后重新发布蓝图版本";
        return "无法在服务器蓝图库原始蓝图中唯一核验该总控许可。请重新导入并发布包含本务总控的正确蓝图版本，或安排司机入座";
    }

    JsonObject preview(String id) throws IOException {
        var entries = index.getAsJsonObject("entries");
        if (!entries.has(id)) throw new IllegalArgumentException("请选择服务器车辆库中的版本");
        var stock = entries.getAsJsonObject(id).deepCopy();
        var cars = stock.getAsJsonArray("cars");
        int lead = stock.getAsJsonObject("cab").get("lead").getAsInt();
        for (int i = 0; i < cars.size(); i++) {
            var car = cars.get(i).getAsJsonObject();
            String hash = car.get("id").getAsString();
            var blueprint = entries.getAsJsonObject(hash);
            if (blueprint == null || !exists(hash)) throw new IOException("第 " + (i+1) + " 车蓝图缺失");
            boolean cab = i == 0 || i == lead || i == cars.size() - 1;
            // Earlier catalogs only stored length. Resolve the missing geometry once per blueprint.
            if (!blueprint.has("frontOverhang") || !blueprint.has("rearOverhang")
                    || !blueprint.has("bogeySpan") || (cab && !blueprint.has("desks"))) {
                blueprint = legacyGeometry.get(hash);
                if (blueprint == null) {
                    blueprint = ConsistGeometry.describe(decode(read(hash)));
                    legacyGeometry.put(hash, blueprint);
                }
            }
            for (String key : List.of("length", "frontOverhang", "rearOverhang", "bogeySpan"))
                car.add(key, blueprint.get(key));
            if (cab) car.add("desks", blueprint.getAsJsonArray("desks").deepCopy());
        }
        return stock;
    }

    JsonArray list(String section) {
        JsonArray result = new JsonArray();
        index.getAsJsonObject(section).entrySet().forEach(e -> result.add(e.getValue().deepCopy()));
        return result;
    }

    static boolean references(JsonObject spec,String id) {
        if (id.equals(text(spec,"id",""))) return true;
        for (var car:spec.getAsJsonArray("cars"))
            if (id.equals(text(car.getAsJsonObject(),"id",""))) return true;
        return false;
    }

    String delete(String id,int version) throws IOException {
        var entries=index.getAsJsonObject("entries");
        if (!id.matches("[0-9a-f]{64}") || !entries.has(id))
            throw new IllegalArgumentException("该版本已不存在，请刷新服务器库");
        var item=entries.getAsJsonObject(id);
        if (item.get("version").getAsInt()!=version)
            throw new IllegalArgumentException("车辆库版本已变更，请刷新");
        boolean single="blueprint".equals(text(item,"kind",""));
        if (single) for (var entry:entries.entrySet()) {
            var other=entry.getValue().getAsJsonObject();
            if (!entry.getKey().equals(id) && references(other,id))
                throw new IllegalArgumentException("编组「"+other.get("name").getAsString()+"」v"+other.get("version").getAsInt()+" 仍引用此单节");
        }
        var updated=index.deepCopy();
        updated.getAsJsonObject("entries").remove(id);
        publish(updated);
        String message="已删除 "+item.get("name").getAsString()+" · v"+version;
        if (single) {
            legacyGeometry.remove(id);
            unattendedDesks.remove(id);
            try {
                Files.deleteIfExists(objectPath(id));
                for (String suffix:List.of("-a.png","-b.png")) Files.deleteIfExists(root.resolve("sides").resolve(id+suffix));
            } catch (IOException e) {
                message+=" · 库外残留文件清理失败";
            }
        }
        return message;
    }

    JsonObject side(JsonObject request, boolean canPublish) throws IOException {
        String id = text(request, "id", "");
        boolean reverse = flag(request, "reverse", false);
        if (!exists(id)) throw new IllegalArgumentException("侧视图对应的单节蓝图尚未入库");
        Path path = root.resolve("sides").resolve(id + (reverse ? "-b.png" : "-a.png"));
        JsonObject reply = new JsonObject();
        reply.addProperty("id", id);
        reply.addProperty("reverse", reverse);
        reply.addProperty("state", "ready");
        if (request.has("png")) {
            if (!canPublish) throw new IllegalArgumentException("发布侧视图需要调度权限");
            String encoded = request.get("png").getAsString();
            if (encoded.length() > (MAX_SIDE + 2) / 3 * 4) throw new IOException("侧视图超出 128 KiB");
            byte[] bytes = Base64.getDecoder().decode(encoded);
            verifySide(bytes);
            Files.createDirectories(path.getParent());
            replace(path, bytes);
            reply.addProperty("message", "已保存侧视图");
        } else if (Files.isRegularFile(path)) {
            if (Files.size(path) > MAX_SIDE) throw new IOException("侧视图文件超出限制");
            reply.addProperty("png", Base64.getEncoder().encodeToString(Files.readAllBytes(path)));
            reply.addProperty("message", "已读取侧视图");
        } else {
            reply.addProperty("message", "该方向暂无侧视图");
        }
        return reply;
    }

    private static void verifySide(byte[] bytes) throws IOException {
        if (bytes.length == 0 || bytes.length > MAX_SIDE) throw new IOException("侧视图大小无效");
        var reader = ImageIO.getImageReadersByFormatName("png").next();
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            reader.setInput(input, true, true);
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            if (width < 1 || height < 1 || width > 512 || height > 128)
                throw new IOException("侧视图尺寸须在 512 × 128 以内");
            reader.read(0);
        } finally {
            reader.dispose();
        }
    }

    void savePoint(JsonObject point) throws IOException {
        JsonObject updated = index.deepCopy();
        String id = key(point.get("dimension").getAsString() + "/" + point.get("name").getAsString());
        updated.getAsJsonObject("points").add(id, point);
        publish(updated);
    }

    static String text(JsonObject input, String field, String fallback) {
        if (!input.has(field)) return fallback;
        String value = input.get(field).getAsString().strip();
        if (value.length() > 128 || value.codePoints().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("无效字段 " + field);
        return value.isEmpty() ? fallback : value;
    }

    private static boolean flag(JsonObject object, String key, boolean fallback) {
        return object.has(key) ? object.get(key).getAsBoolean() : fallback;
    }

    private static JsonObject cab(JsonObject source, JsonObject override, int count) {
        JsonObject cab = source == null ? new JsonObject() : source.deepCopy();
        if (override != null) {
            for (String field : SWITCHES)
                if (override.has(field)) cab.addProperty(field, override.get(field).getAsBoolean());
            for (String field : List.of("mode", "trainNumber"))
                if (override.has(field)) cab.addProperty(field, text(override, field, ""));
            if (override.has("lead")) cab.addProperty("lead", override.get("lead").getAsInt());
        }
        int lead = cab.has("lead") ? cab.get("lead").getAsInt() : 0;
        if (lead < 0 || lead >= count) throw new IllegalArgumentException("本务车位超出编组");
        String mode = text(cab, "mode", "standby");
        if (!Set.of("auto", "standby", "manual").contains(mode))
            throw new IllegalArgumentException("未知驾驶模式");
        cab.addProperty("lead", lead);
        cab.addProperty("mode", mode);
        return cab;
    }

    static SableBlueprint decode(byte[] bytes) throws IOException {
        var root = VehiclePack.readBlueprint(bytes);
        var bp = SableBlueprint.load(root);
        if (bp == null || bp.isEmpty() || bp.subLevels().stream().anyMatch(s -> !s.unavailablePaletteIds().isEmpty()))
            throw new IOException("蓝图为空或所需模组缺失");
        return bp;
    }

    private static JsonObject blueprint(String id, String name, SableBlueprint bp) {
        JsonObject item = ConsistGeometry.describe(bp);
        double length = item.get("length").getAsDouble();
        if (!Double.isFinite(length) || length <= 0) throw new IllegalArgumentException("车辆长度无效");
        item.addProperty("id", id);
        item.addProperty("name", name);
        item.addProperty("kind", "blueprint");
        item.addProperty("carCount", 1);
        JsonObject car = new JsonObject();
        car.addProperty("id", id);
        car.addProperty("name", name);
        car.addProperty("length", length);
        car.addProperty("reverse", false);
        JsonArray cars = new JsonArray();
        cars.add(car);
        item.add("cars", cars);
        item.add("cab", cab(null, null, 1));
        return item;
    }

    record Draft(JsonObject spec, List<SableBlueprint> vehicles, Map<String, byte[]> files,
                 Map<String, JsonObject> entries, Map<String, byte[]> verified) {}

    void revalidate(Draft draft) throws IOException {
        for (var entry : draft.verified.entrySet()) {
            if (!Arrays.equals(entry.getValue(), storedBytes(entry.getKey())))
                throw new IOException("蓝图摘要不匹配 " + entry.getKey());
        }
    }

    // Keep the legacy identity when no pair has an override. Field order is part of the version hash.
    static void copyLinks(JsonObject source, JsonObject spec, int count) {
        if (!source.has("links")) return;
        if (!source.get("links").isJsonArray() || source.getAsJsonArray("links").size() != count - 1)
            throw new IllegalArgumentException("车间连接设置须按车序提供 " + (count - 1) + " 组");
        JsonArray links = new JsonArray();
        boolean customized = false;
        for (JsonElement value : source.getAsJsonArray("links")) {
            String label = "第 " + (links.size() + 1) + "–" + (links.size() + 2) + " 车";
            if (!value.isJsonObject() || !CONNECTIONS.containsAll(value.getAsJsonObject().keySet()))
                throw new IllegalArgumentException(label + " 的车间连接设置无效");
            JsonObject link = new JsonObject();
            for (String key : CONNECTIONS) {
                JsonElement mode = value.getAsJsonObject().get(key);
                if (mode == null) continue;
                if (!mode.isJsonPrimitive() || !Set.of("auto", "required", "off").contains(mode.getAsString()))
                    throw new IllegalArgumentException(label + " 的 " + key + " 连接方式无效");
                link.addProperty(key, mode.getAsString());
                customized = true;
            }
            links.add(link);
        }
        if (customized) spec.add("links", links);
    }

    Draft prepare(JsonObject request, Map<String, byte[]> uploads, boolean scheduled) throws IOException {
        JsonObject entries = index.getAsJsonObject("entries");
        String requested = text(request, "id", "");
        boolean useSaved = scheduled || !request.has("cars") || request.getAsJsonArray("cars").isEmpty();
        JsonObject source = useSaved ? entries.getAsJsonObject(requested) : request;
        if (source == null) throw new IllegalArgumentException("找不到指定的蓝图或编组版本");
        JsonArray input = source.getAsJsonArray("cars");
        if (input.isEmpty() || input.size() > MAX_CARS) throw new IllegalArgumentException("编组需有 1 至 64 节");
        JsonObject spec = new JsonObject();
        copyLinks(source, spec, input.size());
        Map<String, byte[]> files = new LinkedHashMap<>();
        Map<String, JsonObject> pending = new LinkedHashMap<>();
        Map<String, SableBlueprint> decoded = new HashMap<>();
        Map<String, byte[]> verified = new HashMap<>();
        List<SableBlueprint> vehicles = new ArrayList<>();
        JsonArray cars = new JsonArray();
        double total = 0;
        long bytesUsed = 0;
        for (JsonElement raw : input) {
            JsonObject car = raw.getAsJsonObject();
            String ref = text(car, "id", "");
            byte[] bytes = uploads.get(ref);
            String hash = bytes != null ? digest(bytes) : ref;
            SableBlueprint bp = decoded.get(hash);
            if (bp == null) {
                if (bytes == null) bytes = read(hash);
                bytesUsed += bytes.length;
                if (bytesUsed > VehiclePack.MAX_TOTAL) throw new IOException("编组资源过大");
                bp = decode(bytes);
                decoded.put(hash, bp);
                if (scheduled) {
                    verified.put(hash, bytes);
                    unattendedDesks.put(hash, deskPermissions(bp));
                }
                if (!exists(hash)) files.put(hash, bytes);
            }
            JsonObject meta = entries.getAsJsonObject(hash);
            if (meta == null) {
                meta = pending.get(hash);
                if (meta == null) {
                    meta = blueprint(hash, text(car, "name", "车辆 " + hash.substring(0, 8)), bp);
                    pending.put(hash, meta);
                }
            }
            JsonObject descriptor = meta.getAsJsonArray("cars").get(0).getAsJsonObject().deepCopy();
            descriptor.addProperty("reverse", flag(car, "reverse", false));
            cars.add(descriptor);
            total += descriptor.get("length").getAsDouble();
            vehicles.add(bp);
        }
        spec.addProperty("name", text(source, "name", "编组 " + cars.size() + " 节"));
        spec.addProperty("kind", "consist");
        spec.addProperty("carCount", cars.size());
        spec.addProperty("length", total);
        spec.add("cars", cars);
        for (String key : CONNECTIONS) spec.addProperty(key, flag(source, key, true));
        spec.add("cab", cab(source.getAsJsonObject("cab"), request.getAsJsonObject("cab"), cars.size()));
        String id = useSaved ? requested : key(spec.toString());
        spec.addProperty("id", id);
        if (!useSaved && !entries.has(id)) pending.put(id, spec.deepCopy());
        return new Draft(spec, vehicles, files, pending, verified);
    }

    JsonObject upload(String author, JsonObject request, Map<String, byte[]> files) throws IOException {
        var cars = request.getAsJsonArray("cars");
        if (cars == null || cars.isEmpty()) throw new IllegalArgumentException("请选择本地单节或编组");
        String id;
        switch (text(request, "kind", "")) {
            case "blueprint" -> {
                if (cars.size() != 1 || files.size() != 1) throw new IllegalArgumentException("单节入库需要一份蓝图");
                var car = cars.get(0).getAsJsonObject();
                byte[] bytes = files.get(text(car, "id", ""));
                if (bytes == null) throw new IllegalArgumentException("单节蓝图与清单不符");
                record(text(car, "name", "单节蓝图"), author, bytes);
                id = digest(bytes);
            }
            case "consist" -> {
                Draft draft = prepare(request, files, false);
                commit(author, draft.files(), draft.entries());
                id = draft.spec().get("id").getAsString();
            }
            default -> throw new IllegalArgumentException("未知的车辆库类型");
        }
        return index.getAsJsonObject("entries").getAsJsonObject(id);
    }

    void record(String name, String author, byte[] bytes) throws IOException {
        String id = digest(bytes);
        if (exists(id)) return;
        JsonObject meta = blueprint(id, name, decode(bytes));
        commit(author, Map.of(id, bytes), Map.of(id, meta));
    }

    void commit(String author, Map<String, byte[]> files, Map<String, JsonObject> pending) throws IOException {
        if (pending.isEmpty() && files.isEmpty()) return;
        JsonObject updated = index.deepCopy();
        JsonObject entries = updated.getAsJsonObject("entries");
        List<Path> written = new ArrayList<>();
        try {
            for (var file : files.entrySet()) {
                Path path = objectPath(file.getKey());
                if (exists(file.getKey())) continue;
                if (!file.getKey().equals(digest(file.getValue()))) throw new IOException("蓝图摘要不匹配");
                replace(path, file.getValue());
                written.add(path);
            }
            for (var row : pending.entrySet()) {
                if (entries.has(row.getKey())) continue;
                JsonObject item = row.getValue().deepCopy();
                int revision = 1;
                for (var prior : entries.entrySet()) {
                    var other = prior.getValue().getAsJsonObject();
                    if (item.get("kind").equals(other.get("kind")) && item.get("name").equals(other.get("name")))
                        revision = Math.max(revision, other.get("version").getAsInt() + 1);
                }
                item.addProperty("author", author);
                item.addProperty("version", revision);
                entries.add(row.getKey(), item);
            }
            publish(updated);
        } catch (IOException failure) {
            for (Path path : written) Files.deleteIfExists(path);
            throw failure;
        }
    }
}
