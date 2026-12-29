package com.shanhaii.omiyadashpanels.consist.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.omiyadashpanels.audio.client.AudioClient;
import com.shanhaii.omiyadashpanels.consist.ConsistNetwork.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static com.shanhaii.omiyadashpanels.consist.ConsistTransfers.*;

@EventBusSubscriber(modid = ReverserAddon.MOD_ID, value = Dist.CLIENT)
public final class ConsistClient {
    private ConsistClient() {}

    private record Endpoint(UUID player, String address) {}
    private static final Map<UUID, Pending> pending = new LinkedHashMap<>();
    private static final SideImages sides = new SideImages();
    private static Pending sideJob;
    private static volatile String latest = "{}";

    private static final class Pending {
        final UUID id = UUID.randomUUID();
        final Endpoint target;
        final Manifest manifest;
        final Map<String, byte[]> contents;
        final long bytes;
        ClientPacketListener connection;
        long progress = System.nanoTime();
        long lastSend;

        Pending(Endpoint target, Manifest manifest, Map<String, byte[]> contents) {
            this.target = target;
            this.manifest = manifest;
            this.contents = contents;
            bytes = manifest.bytes();
        }

        void begin(ClientPacketListener channel, boolean resume) {
            if (connection != channel && ("place".equals(manifest.action()) || "upload".equals(manifest.action()))) {
                for (var ref : manifest.refs().subList(1, manifest.refs().size()))
                    AudioClient.selected(ref.hash(), contents.get(ref.hash()));
            }
            connection = channel;
            lastSend = System.nanoTime();
            byte[] json = contents.get(manifest.refs().getFirst().hash());
            PacketDistributor.sendToServer(new Begin(id, manifest.action(), manifest.refs(),
                    json.length <= INLINE && !resume ? json : new byte[0], resume));
        }
    }

    /** Entry points used reflectively by Photomancy's Sable GUI. */
    public static String result() { return latest; }

    public static void putSide(String hash, boolean reverse, byte[] png) {
        sides.put(hash, reverse, png);
    }

    public static byte[] getSide(String hash, boolean reverse) {
        return sides.get(hash, reverse);
    }

    private static void tickSides(Minecraft mc) {
        if (sideJob != null) {
            if (System.nanoTime() - sideJob.progress > TimeUnit.SECONDS.toNanos(20)) finishSide(null);
            return;
        }
        if (!sides.waiting() || !supported(mc.getConnection())) return;
        Endpoint target = endpoint(mc);
        if (target == null) return;
        var request = sides.next();
        if (request == null) return;
        try {
            byte[] bytes = request.json();
            String sha = hash(bytes);
            var manifest = new Manifest("side", List.of(new Ref("", sha, bytes.length)));
            sideJob = new Pending(target, manifest, Map.of(sha, bytes));
            sideJob.begin(mc.getConnection(), false);
        } catch (RuntimeException unavailable) {
            finishSide(null);
        }
    }

    private static void finishSide(byte[] result) {
        sideJob = null;
        sides.finish(result);
    }

    public static void submit(String action, String json, Map<String, byte[]> files) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isSameThread()) {
            mc.execute(() -> submit(action, json, files));
            return;
        }
        UUID id = null;
        try {
            Endpoint target = endpoint(mc);
            ClientPacketListener channel = mc.getConnection();
            if (target == null || !supported(channel))
                throw new IllegalStateException("当前服务器未连接或不支持整列放车网络");
            if (pending.size() >= 8) throw new IllegalStateException("待处理请求已满，请稍后重试");
            if (json == null || json.length() > MAX_REQUEST) throw new IllegalArgumentException("请求 JSON 大小无效");
            byte[] request = json.getBytes(StandardCharsets.UTF_8);
            if (request.length > MAX_REQUEST || !JsonParser.parseString(json).isJsonObject())
                throw new IllegalArgumentException("请求须为不超过 512 KiB 的 JSON 对象");
            Map<String, byte[]> attached = files == null ? Map.of() : files;
            if (attached.size() > MAX_FILES) throw new IllegalArgumentException("最多附带 64 个文件");

            var refs = new ArrayList<Ref>();
            var contents = new HashMap<String, byte[]>();
            var identity = new IdentityHashMap<byte[], String>();
            String jsonHash = hash(request);
            refs.add(new Ref("", jsonHash, request.length));
            contents.put(jsonHash, request);
            long bytes = pending.values().stream().mapToLong(p -> p.bytes).sum() + request.length;
            for (var entry : attached.entrySet()) {
                byte[] data = entry.getValue();
                if (data == null || data.length == 0 || data.length > MAX_FILE)
                    throw new IllegalArgumentException("蓝图文件为空或超过 16 MiB");
                String sha = identity.computeIfAbsent(data, d -> hash(d));
                if (!contents.containsKey(sha)) {
                    bytes += data.length;
                    if (bytes > MAX_TOTAL) throw new IllegalArgumentException("本地上传暂存已满");
                    contents.put(sha, data.clone());
                }
                refs.add(new Ref(entry.getKey(), sha, data.length));
            }
            if (bytes > MAX_TOTAL) throw new IllegalArgumentException("本地上传暂存已满");
            Manifest manifest = new Manifest(action, refs);
            Pending job = new Pending(target, manifest, contents);
            id = job.id;
            pending.put(id, job);
            status(job, "negotiating", "正在向服务器核对清单");
            job.begin(channel, false);
        } catch (Exception e) {
            if (id != null) pending.remove(id);
            latest = error(message(e)).toString();
        }
    }

    private static boolean supported(ClientPacketListener channel) {
        return channel != null && channel.hasChannel(Begin.TYPE) && channel.hasChannel(Part.TYPE)
                && channel.hasChannel(Pull.TYPE) && channel.hasChannel(Reply.TYPE);
    }

    private static Endpoint endpoint(Minecraft mc) {
        if (mc.player == null) return null;
        var remote = mc.getCurrentServer();
        if (remote != null) return new Endpoint(mc.player.getUUID(), "server/" + remote.ip);
        var local = mc.getSingleplayerServer();
        if (local == null) return null;
        return new Endpoint(mc.player.getUUID(), "world/" + local.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize());
    }

    public static void pull(Pull p) {
        boolean side = sideJob != null && sideJob.id.equals(p.id());
        Pending job = side ? sideJob : pending.get(p.id());
        Minecraft mc = Minecraft.getInstance();
        if (job == null || job.connection != mc.getConnection() || !job.target.equals(endpoint(mc))) return;
        try {
            if (p.slot() < 0 || p.slot() >= job.manifest.refs().size() || p.first() < 0
                    || p.first() % WINDOW != 0 || p.mask() == 0)
                throw new IllegalArgumentException("服务器请求的上传窗口无效");
            Ref ref = job.manifest.refs().get(p.slot());
            byte[] data = job.contents.get(ref.hash());
            int count = Math.ceilDiv(data.length, CHUNK);
            if (p.first() >= count || p.mask() >>> Math.min(WINDOW, count - p.first()) != 0)
                throw new IllegalArgumentException("服务器请求的分块越界");
            for (int bit = 0; bit < WINDOW; bit++) {
                if ((p.mask() & (1 << bit)) == 0) continue;
                int sequence = p.first() + bit;
                int offset = sequence * CHUNK;
                byte[] part = Arrays.copyOfRange(data, offset, Math.min(offset + CHUNK, data.length));
                PacketDistributor.sendToServer(new Part(job.id, p.slot(), sequence, part));
            }
            job.lastSend = job.progress = System.nanoTime();
            if (side) return;
            String label = p.slot() == 0 ? "请求 JSON" : ref.key();
            status(job, "uploading", "正在上传 " + label + "（已确认 " + p.first() + "/" + count + " 块）");
        } catch (Exception e) {
            if (side) {
                finishSide(null);
                return;
            }
            pending.remove(job.id);
            latest = error(message(e)).toString();
        }
    }

    public static void receive(Reply p) {
        if (sideJob != null && sideJob.id.equals(p.id())) {
            finishSide(p.json());
            return;
        }
        if (p.id() != null && pending.remove(p.id()) == null) return;
        latest = new String(p.json(), StandardCharsets.UTF_8);
    }

    private static void status(Pending job, String stage, String text) {
        JsonObject state = new JsonObject();
        state.addProperty("pending", true);
        state.addProperty("state", stage);
        state.addProperty("status", stage);
        state.addProperty("action", job.manifest.action());
        state.addProperty("message", text);
        latest = state.toString();
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        tickSides(Minecraft.getInstance());
        if (pending.isEmpty()) return;
        var mc = Minecraft.getInstance();
        var target = endpoint(mc);
        var channel = mc.getConnection();
        long now = System.nanoTime();
        var it = pending.values().iterator();
        while (it.hasNext()) {
            Pending job = it.next();
            if (now - job.progress >= TTL) {
                it.remove();
                if (target == null || job.target.equals(target))
                    latest = error("整列请求已超时，请核对服务器作业状态后重试").toString();
                continue;
            }
            if (!job.target.equals(target)) continue;
            if (job.connection == channel && now - job.lastSend < TimeUnit.SECONDS.toNanos(12)) continue;
            if (!supported(channel)) continue;
            try {
                job.begin(channel, true);
            } catch (Exception e) {
                it.remove();
                latest = error(message(e)).toString();
            }
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        sideJob = null;
        sides.clear();
        latest = "{}";
        for (Pending job : pending.values()) {
            job.connection = null;
            status(job, "disconnected", "上传已暂停，五分钟内重连原服务器可继续");
        }
    }
}
