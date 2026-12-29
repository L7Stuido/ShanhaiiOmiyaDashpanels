package com.shanhaii.omiyadashpanels.consist;

import com.google.gson.*;
import com.mojang.logging.LogUtils;
import com.shanhaii.omiyadashpanels.audio.AudioServer;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import dev.rew1nd.sableschematicapi.blueprint.SableBlueprintPlacer;
import dev.rew1nd.sableschematicapi.survival.BlueprintPlacementPlan;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.io.*;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.*;
import java.util.function.BooleanSupplier;

import static com.shanhaii.omiyadashpanels.consist.ConsistLibrary.text;

/** Entry point shared by Photomancy, multiplayer uploads and OmiyaSignals. */
@EventBusSubscriber(modid = ReverserAddon.MOD_ID)
public final class ConsistService {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final Map<MinecraftServer, ConsistService> SERVERS = new IdentityHashMap<>();
    private final ConsistLibrary library;
    private final Map<String, Placement> active = new LinkedHashMap<>();
    private final Map<UUID, String> lastManual = new HashMap<>();
    private final Deque<String> order = new ArrayDeque<>();
    // Only a scheduled job that has not yet reserved its track can reuse decoded NBT.
    // Pop before reserving so a placer never shares mutable block data with another job.
    private record Retry(JsonObject request, ConsistLibrary.Draft draft) {}
    private final LinkedHashMap<String, WeakReference<Retry>> waiting = new LinkedHashMap<>();

    private ConsistService(MinecraftServer server) {
        try {
            library = new ConsistLibrary(server.getWorldPath(LevelResource.ROOT).resolve("omiya/consists"));
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static synchronized ConsistService get(MinecraftServer server) {
        return SERVERS.computeIfAbsent(server, ConsistService::new);
    }

    public static JsonArray catalog(MinecraftServer server) {
        return get(server).library.list("entries");
    }

    public static JsonObject preview(MinecraftServer server, String id) throws IOException {
        return get(server).library.preview(id);
    }

    /** Only an automatic server placement verified against its original car order can inherit a legacy cab. */
    public static boolean permitsDesk(ServerLevel level, RailwayOperations.Run run, UUID body,
                                      com.shanhaii.dashpanels.reverser.content.TrainControlModule desk) {
        if (desk.allowUnattended()) return true;
        return unattendedDenial(level,run,body,desk)==null;
    }

    public static String unattendedDenial(ServerLevel level, RailwayOperations.Run run, UUID body,
                                          com.shanhaii.dashpanels.reverser.content.TrainControlModule desk) {
        if(desk.allowUnattended())return null;
        var plan = run.placement;
        if (plan == null || !plan.generates() || !"auto".equals(plan.mode()) || run.instance == null
                || run.placementBodies == null || body == null || !level.dimension().location().toString().equals(run.dimension))
            return "无法核验本务总控来源。请从本服已发布车辆蓝图库放车，或安排司机入座";
        int index=run.placementBodies.indexOf(body);
        var library=get(level.getServer()).library;
        if(library.permitsDesk(plan.catalogId(), run.placementBodies.size(),index, desk.getName()))return null;
        return library.deskDenial(plan.catalogId(),run.placementBodies.size(),index,desk.getName());
    }

    public static JsonArray points(MinecraftServer server) {
        return get(server).library.list("points");
    }

    public static boolean exists(MinecraftServer server, String hash) {
        return get(server).library.exists(hash);
    }

    public static byte[] read(MinecraftServer server, String hash) throws IOException {
        return get(server).library.read(hash);
    }

    public static void recordSingle(ServerPlayer player, String name, byte[] compressedNbt) {
        try {
            get(player.server).library.record(name, player.getGameProfile().getName(), compressedNbt);
            AudioServer.register(player, compressedNbt);
        } catch (IOException | RuntimeException ex) {
            LOG.warn("Could not index placed blueprint {}", name, ex);
        }
    }

    static JsonObject result(String state, String message) {
        var reply = new JsonObject();
        reply.addProperty("state", state);
        reply.addProperty("message", message);
        return reply;
    }

    private static String reason(Throwable ex) {
        return Objects.toString(ex.getMessage(), ex.getClass().getSimpleName());
    }

    private static JsonObject anchor(ServerLevel level, JsonObject input) {
        var point = new JsonObject();
        point.addProperty("dimension", level.dimension().location().toString());
        for (String key : List.of("x", "y", "z", "dx", "dz")) {
            if (!input.has(key)) throw new IllegalArgumentException("放车点缺少 " + key);
            double n = input.get(key).getAsDouble();
            if (!Double.isFinite(n) || Math.abs(n) > 30_000_000) throw new IllegalArgumentException("放车点坐标无效");
            point.addProperty(key, n);
        }
        double dx = point.get("dx").getAsDouble(), dz = point.get("dz").getAsDouble();
        double norm = Math.hypot(dx, dz);
        if (norm < 1e-6) throw new IllegalArgumentException("请指定沿轨方向");
        point.addProperty("dx", dx / norm);
        point.addProperty("dz", dz / norm);
        return point;
    }

    public static JsonObject handle(ServerPlayer player, String action, JsonObject request, Map<String, byte[]> files) {
        try {
            var service = get(player.server);
            ServerLevel level = player.serverLevel();
            return switch (action) {
                case "list" -> {
                    var reply = result("ready", "已读取服务器车辆库");
                    reply.add("catalog", catalog(player.server));
                    reply.add("points", points(player.server));
                    yield reply;
                }
                case "side" -> service.library.side(request, player.hasPermissions(2));
                case "delete" -> {
                    if (!player.hasPermissions(2)) yield result("failed","删除服务器库条目需要 OP2 权限");
                    String id=text(request,"id","");
                    RailwayOperations.get(player.server).checkCatalogRemoval(id);
                    for (var placement:service.active.values()) {
                        if (ConsistLibrary.references(placement.draft.spec(),id))
                            throw new IllegalArgumentException("当前放车作业正在使用此版本");
                    }
                    String message=service.library.delete(id,request.get("version").getAsInt());
                    AudioServer.deleted(player.server, id);
                    var reply=result("ready",message);
                    reply.add("catalog",catalog(player.server));
                    yield reply;
                }
                case "upload" -> {
                    if (!player.hasPermissions(2)) yield result("failed", "写入服务器车辆库需要 OP2 权限");
                    var item = service.library.upload(player.getGameProfile().getName(), request, files);
                    AudioServer.committed(player.server, item);
                    var reply = result("ready", "已入库 · " + item.get("name").getAsString()
                            + " · v" + item.get("version").getAsInt());
                    reply.addProperty("catalogId", item.get("id").getAsString());
                    reply.add("catalog", catalog(player.server));
                    yield reply;
                }
                case "point" -> {
                    if (!player.hasPermissions(2)) yield result("failed", "登记调度点需要调度权限");
                    var point = anchor(level, request);
                    point.addProperty("name", text(request, "name", "放车点"));
                    service.library.savePoint(point);
                    yield result("ready", "已登记放车点 " + point.get("name").getAsString());
                }
                case "place" -> {
                    String id = "manual:" + player.getUUID() + ":" + text(request, "job", UUID.randomUUID().toString());
                    yield service.begin(level, id, request, files, player, () -> false);
                }
                case "undo" -> service.undo(player);
                default -> result("failed", "未知的整列蓝图操作");
            };
        } catch (Exception | LinkageError ex) {
            LOG.warn("Blueprint request failed for {}", action, ex);
            return result("failed", reason(ex));
        }
    }

    public static JsonObject dispatch(ServerLevel level, String job, JsonObject request) {
        return dispatch(level, job, request, () -> false);
    }

    /** Follow only confirmed rollbacks. A ready or interrupted placement still owns its day. */
    public static String retryJob(MinecraftServer server,String original,boolean resume) {
        var service=get(server);
        String job=original;
        try {
            for (int i=0;i<1024;i++) {
                if (service.active.containsKey(job)) {
                    if(resume)return job;
                    throw new IllegalStateException("上次放车仍在收尾，请等回滚完成");
                }
                var old=service.library.job(job);
                if(old==null) return job;
                String state=old.get("state").getAsString();
                if ("failed".equals(state)) {
                    boolean clean=old.has("rolledBack")?old.get("rolledBack").getAsBoolean()
                            : ConsistControls.string(old,"message","").endsWith(" · 已回滚")
                            || old.has("placed") && old.getAsJsonArray("placed").isEmpty();
                    if(!clean) throw new IllegalStateException("上次放车现场未确认清空，请核对作业 "+job);
                    job=original+":retry:"+(i+1);
                    continue;
                }
                if(resume && "ready".equals(state))return job;
                throw new IllegalStateException("placing".equals(state) ? "上次落轨中断，请核对现场 "+job :
                        "该运营日已有落轨记录，请核对留车、接续或终到记录");
            }
            throw new IllegalStateException("放车重试记录异常");
        } catch(IOException ex) {
            throw new IllegalStateException("无法核对放车记录",ex);
        }
    }

    public static JsonObject dispatch(ServerLevel level, String job, JsonObject request, BooleanSupplier cancelled) {
        try {
            return get(level.getServer()).begin(level, job, request, Map.of(), null, cancelled);
        } catch (Exception | LinkageError ex) {
            LOG.warn("Scheduled placement failed for {}", job, ex);
            return result("failed", reason(ex));
        }
    }

    private JsonObject begin(ServerLevel level, String id, JsonObject request,
                             Map<String, byte[]> files, ServerPlayer player, BooleanSupplier cancelled) throws Exception {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("请在服务器主线程申请放车");
        Placement existing = active.get(id);
        if (existing != null) return existing.status.deepCopy();
        JsonObject prior = library.job(id);
        if (prior != null) {
            if ("placing".equals(prior.get("state").getAsString()))
                return result("failed", "上次放车中断，已保留现场，请核对作业 " + id);
            return prior;
        }
        var pending = waiting.remove(id);
        if (cancelled.getAsBoolean()) return result("failed", "班次已取消或准备超时");
        if (player != null && active.values().stream().anyMatch(p -> player.getUUID().equals(p.owner)))
            return result("waiting", "已有整列正在放置");
        var point = anchor(level, request);
        var retry = pending == null ? null : pending.get();
        ConsistLibrary.Draft draft;
        if (player == null && retry != null && retry.request.equals(request)) {
            draft = retry.draft;
            library.revalidate(draft);
        } else {
            draft = library.prepare(request, files, player == null);
        }
        var spec = draft.spec();
        spec.addProperty("job", id);
        point.entrySet().forEach(e -> spec.add(e.getKey(), e.getValue()));
        var plans = ConsistGeometry.plan(level, draft.vehicles(), spec);
        if (plans.size() != draft.vehicles().size()) throw new IllegalStateException("车位与放置结果数量不符");
        PlacementGuard guard;
        try {
            guard = PlacementGuard.reserve(level, draft.vehicles(), plans, player);
        } catch (IllegalStateException busy) {
            if (player == null) {
                if (waiting.size() >= 16) waiting.pollFirstEntry();
                waiting.put(id, new WeakReference<>(new Retry(request.deepCopy(), draft)));
            }
            return result(player == null ? "waiting" : "failed", reason(busy));
        }
        draft.verified().clear();
        try {
            Placement placement = new Placement(level, player, draft, plans, guard, cancelled);
            library.saveJob(id, placement.status);
            active.put(id, placement);
            order.addLast(id);
            return placement.status.deepCopy();
        } catch (Exception | LinkageError failure) {
            guard.close();
            throw failure;
        }
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        ConsistService service = SERVERS.get(event.getServer());
        if (service == null || service.order.isEmpty()) return;
        // Spread expensive placement calls across ticks and rotate concurrent jobs.
        int count = service.order.size();
        String building = null;
        for (int i = 0; i < count; i++) {
            String id = service.order.removeFirst();
            Placement p = service.active.get(id);
            boolean creating = p.bodies.size() < p.plans.size();
            if (building != null && creating) {
                service.order.addLast(id);
                continue;
            }
            if (creating) building = id;
            try {
                p.advance();
            } catch (Exception | LinkageError ex) {
                LOG.warn("Rolling back placement {}", id, ex);
                p.abort(reason(ex));
            }
            if (p.finished) service.active.remove(id);
            else if (!creating) service.order.addLast(id);
        }
        // Put this tick's builder behind the deferred jobs, so a long consist cannot starve them.
        if (building != null && service.active.containsKey(building)) service.order.addLast(building);
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        ConsistService service = SERVERS.remove(event.getServer());
        if (service != null) {
            for (var p : service.active.values()) p.abort("服务器正在关闭");
        }
    }

    private static final String OSP = "jp.omiyalab.osp.api.ConsistHooks";

    static void release(ServerLevel level, List<UUID> bodies, JsonObject spec) throws Exception {
        if (bodies.isEmpty()) return;
        ConsistControls.release(level, bodies, spec);
        Class.forName(OSP).getMethod("release", ServerLevel.class, List.class, String.class)
                .invoke(null, level, bodies, spec.toString());
    }

    /** Called only from the server's completed-run queue. */
    public static String retire(MinecraftServer server, RailwayOperations.Run run) {
        if (!server.isSameThread()) return "需要服务端主线程";
        for (var level : server.getAllLevels()) {
            if (!level.dimension().location().toString().equals(run.dimension)) continue;
            try {
                return TerminalRemoval.retire(level,get(server).library,run);
            } catch (Exception | LinkageError ex) {
                LOG.warn("Terminal removal blocked for {}",run.id,ex);
                return "移除受阻 · " + reason(ex);
            }
        }
        return "等待原放车维度加载";
    }

    private JsonObject undo(ServerPlayer player) throws Exception {
        String job = lastManual.get(player.getUUID());
        if (job == null) return result("failed", "没有可撤销的手动放置");
        var status = library.job(job);
        var level = player.serverLevel();
        if (!status.get("dimension").getAsString().equals(level.dimension().location().toString()))
            return result("failed", "请回到放车所在维度");
        var placed = ids(status, "placed");
        String refusal = PlacementGuard.undo(player, placed);
        if (refusal != null) return result("failed", refusal);
        lastManual.remove(player.getUUID());
        release(level, ids(status, "bodies"), status.getAsJsonObject("spec"));
        var removed = result("undone", "已撤销本次放车，库中资源保留");
        library.saveJob(job, removed);
        return removed;
    }

    private static List<UUID> ids(JsonObject status, String key) {
        List<UUID> ids = new ArrayList<>();
        for (var item : status.getAsJsonArray(key)) ids.add(UUID.fromString(item.getAsString()));
        return ids;
    }

    private final class Placement {
        final ServerLevel level;
        final UUID owner;
        final String author;
        final ConsistLibrary.Draft draft;
        final List<BlueprintPlacementPlan> plans;
        final PlacementGuard guard;
        final BooleanSupplier cancelled;
        final String id;
        final long started;
        final List<UUID> bodies = new ArrayList<>(), placed = new ArrayList<>();
        final JsonObject status = result("placing", "股道已预留");
        final Method connect;
        boolean linked, finished;

        Placement(ServerLevel level, ServerPlayer player, ConsistLibrary.Draft draft,
                  List<BlueprintPlacementPlan> plans, PlacementGuard guard, BooleanSupplier cancelled) throws ReflectiveOperationException {
            this.level = level;
            this.owner = player == null ? null : player.getUUID();
            this.author = player == null ? "OmiyaSignals" : player.getGameProfile().getName();
            this.draft = draft;
            this.plans = plans;
            this.guard = guard;
            this.cancelled = cancelled;
            id = draft.spec().get("job").getAsString();
            started = level.getGameTime();
            connect = Class.forName(OSP).getMethod("connect", ServerLevel.class, List.class, String.class);
            status.addProperty("job", id);
            status.addProperty("instance", UUID.randomUUID().toString());
            status.addProperty("dimension", level.dimension().location().toString());
            status.add("spec", draft.spec());
            status.add("bodies", new JsonArray());
            status.add("placed", new JsonArray());
        }

        void advance() throws Exception {
            if (cancelled.getAsBoolean()) {
                abort("班次已取消或准备超时");
                return;
            }
            if (level.getGameTime() - started > 1200) throw new IllegalStateException("放车超时 · " + status.get("message").getAsString());
            if (bodies.size() < plans.size()) {
                placeNext();
                return;
            }
            if (!linked) {
                String answer = (String) connect.invoke(null, level, bodies, draft.spec().toString());
                linked = check(JsonParser.parseString(answer).getAsJsonObject());
                if (!linked) return;
            }
            JsonObject controls = ConsistControls.apply(level, bodies, draft.spec());
            if (!check(controls)) return;
            if (owner == null && (controls.get("controller").isJsonNull() || controls.get("vehicle").isJsonNull()))
                throw new IllegalStateException("班次未能认领本务驾驶台");
            status.add("controller", controls.get("controller"));
            status.add("vehicle", controls.get("vehicle"));
            guard.recheck();
            status.addProperty("state", "ready");
            status.addProperty("message", "已放置 " + bodies.size() + " 节 · " + controls.get("message").getAsString());
            library.commit(author, draft.files(), draft.entries());
            library.saveJob(id, status);
            guard.commit();
            finished = true;
            AudioServer.committed(level.getServer(), draft.spec());
            if (owner != null) lastManual.put(owner, id);
            notifyOwner();
        }

        void placeNext() throws IOException {
            int i = bodies.size();
            var bp = draft.vehicles().get(i);
            var plan = plans.get(i);
            guard.recheck();
            var result = SableBlueprintPlacer.place(level, bp, plan);
            for (UUID uuid : result.subLevelUuidMap().values()) {
                placed.add(uuid);
                status.getAsJsonArray("placed").add(uuid.toString());
            }
            guard.track(List.copyOf(result.subLevelUuidMap().values()));
            UUID source = bp.subLevels().stream().filter(s -> s.id() == plan.basisSubLevelId())
                    .findFirst().orElseThrow().sourceUuid();
            UUID body = result.subLevelUuidMap().get(source);
            if (body == null || result.placedSubLevels() != bp.subLevels().size())
                throw new IllegalStateException("第 " + (i+1) + " 车未完整放置");
            bodies.add(body);
            status.getAsJsonArray("bodies").add(body.toString());
            status.addProperty("message", "落轨 " + bodies.size() + "/" + plans.size());
            library.saveJob(id, status);
            notifyOwner();
        }

        boolean check(JsonObject answer) {
            String state = answer.get("state").getAsString();
            String message = answer.get("message").getAsString();
            if ("failed".equals(state)) throw new IllegalStateException(message);
            if (!status.get("message").getAsString().equals(message)) {
                status.addProperty("message", message);
                notifyOwner();
            }
            return "ready".equals(state);
        }

        void notifyOwner() {
            if (owner == null) return;
            var player = level.getServer().getPlayerList().getPlayer(owner);
            if (player == null) return;
            try {
                ConsistNetwork.reply(player, status.deepCopy());
            } catch (RuntimeException ex) {
                LOG.warn("Failed sending placement update {}", id, ex);
            }
        }

        void abort(String message) {
            if (finished) return;
            finished = true;
            boolean cleaned = false;
            try {
                release(level, bodies, draft.spec());
                cleaned = placed.isEmpty() || PlacementGuard.remove(level, placed, false);
            } catch (Exception | LinkageError ex) {
                LOG.error("Incomplete placement cleanup {}", id, ex);
            }
            try {
                if (cleaned) guard.close();
            } catch (RuntimeException ex) {
                LOG.error("Reservation cleanup {}", id, ex);
            }
            status.addProperty("state", "failed");
            status.addProperty("rolledBack",cleaned);
            status.addProperty("message", message + (cleaned ? " · 已回滚" : " · 现场待核对 " + id));
            try {
                library.saveJob(id, status);
            } catch (IOException ex) {
                LOG.error("Could not persist failed placement {}", id, ex);
            }
            notifyOwner();
        }
    }
}
