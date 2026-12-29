package com.shanhaii.omiyadashpanels.audio;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.omiyadashpanels.trainpack.VehiclePack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

import static com.shanhaii.omiyadashpanels.audio.AudioPacket.*;

/** The server thread checks live permissions and connection identity. A bounded serial worker owns world I/O. */
@EventBusSubscriber(modid = ReverserAddon.MOD_ID)
public final class AudioServer {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Map<MinecraftServer, AudioServer> WORLDS = new IdentityHashMap<>();
    private final MinecraftServer server;
    private final Path library;
    private final AudioCatalog catalog;
    private final ThreadPoolExecutor io = worker("omiya-audio-world");
    private final Map<UUID, Transfer> incoming = new HashMap<>();
    private final Map<UUID, Transfer> outgoing = new HashMap<>();
    private final Map<UUID, Integer> requests = new HashMap<>();
    private final Map<UUID, Set<String>> approved = new HashMap<>();
    private final Set<String> scanned = new HashSet<>();
    private final Set<String> scanning = new HashSet<>();

    private AudioServer(MinecraftServer server) {
        this.server = server;
        library = server.getWorldPath(LevelResource.ROOT).resolve("omiya/consists");
        catalog = new AudioCatalog(library.resolve("audio-v1"));
        submit(catalog::load);
    }

    private static AudioServer world(MinecraftServer server) {
        return WORLDS.computeIfAbsent(server, AudioServer::new);
    }

    @FunctionalInterface private interface Work { void run() throws IOException; }

    private boolean submit(Work work) {
        try {
            io.execute(() -> {
                try { work.run(); }
                catch (IOException | RuntimeException ex) { LOG.warn("走行音资源处理失败：{}", ex.getMessage()); }
            });
            return true;
        } catch (RejectedExecutionException busy) {
            return false;
        }
    }

    /** Trusted native placement callback. The client cannot issue an authorization packet. */
    public static void register(ServerPlayer player, byte[] raw) {
        if (player == null || raw == null || raw.length == 0 || raw.length > VehiclePack.MAX_BLUEPRINT) return;
        var server = player.server;
        byte[] bytes = raw.clone();
        server.execute(() -> {
            if (server.getPlayerList().getPlayer(player.getUUID()) != player) return;
            var state = world(server);
            UUID owner = player.getUUID();
            state.submit(() -> {
                var hash = AudioFiles.sha(bytes);
                state.index(hash, bytes);
                if (state.catalog.known(hash)) {
                    var grants = state.approved.computeIfAbsent(owner, ignored -> new LinkedHashSet<>());
                    if (grants.size() >= 256) grants.remove(grants.iterator().next());
                    grants.add(hash);
                }
            });
        });
    }

    /** Called after a completed library operation, including automated spawning from an existing version. */
    public static void committed(MinecraftServer server, JsonObject spec) {
        if (spec == null || !spec.has("cars")) return;
        var state = world(server);
        for (var value : spec.getAsJsonArray("cars")) {
            String id = value.getAsJsonObject().get("id").getAsString();
            if (!AudioFiles.valid(id) || !state.scanning.add(id)) continue;
            boolean queued = state.submit(() -> {
                try {
                    if (state.scanned.contains(id) || state.catalog.known(id)) return;
                    Path file = state.library.resolve("blueprints").resolve(id + ".nbt");
                    if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Files.size(file) <= VehiclePack.MAX_BLUEPRINT) {
                        byte[] bytes = Files.readAllBytes(file);
                        if (AudioFiles.sha(bytes).equals(id)) state.index(id, bytes);
                    }
                } finally {
                    server.execute(() -> state.scanning.remove(id));
                }
            });
            if (!queued) state.scanning.remove(id);
        }
    }

    private void index(String hash, byte[] bytes) throws IOException {
        if (catalog.known(hash) || scanned.contains(hash)) return;
        var refs = AudioReferences.scan(bytes);
        if (!refs.isEmpty()) catalog.register(hash, refs);
        scanned.add(hash);
    }

    public static void deleted(MinecraftServer server, String id) {
        var state = world(server);
        state.submit(() -> {
            state.scanned.remove(id);
            state.approved.values().forEach(set -> set.remove(id));
            state.catalog.remove(id);
        });
    }

    static void receive(ServerPlayer player, AudioPacket packet) {
        if (packet.op() != Op.GET && packet.op() != Op.OFFER && packet.op() != Op.NEXT && packet.op() != Op.DATA) return;
        if (!player.connection.hasChannel(TYPE)) return;
        AudioServer state = world(player.server);
        UUID user = player.getUUID();
        // Bound both queue pressure and bytes queued for a single connection per tick.
        if (state.requests.merge(user, 1, Integer::sum) > 12) return;
        boolean operator = player.hasPermissions(2);
        if (!state.submit(() -> state.process(player, user, operator, packet)) && packet.op() != Op.DATA)
            state.send(player, packet.control(Op.RETRY, 0));
    }

    private void send(ServerPlayer player, AudioPacket response) {
        server.execute(() -> {
            if (WORLDS.get(server) == this && server.getPlayerList().getPlayer(player.getUUID()) == player
                    && player.connection.hasChannel(TYPE)) PacketDistributor.sendToPlayer(player, response);
        });
    }

    private void process(ServerPlayer player, UUID user, boolean operator, AudioPacket p) {
        var stream = outgoing.get(user);
        try {
            switch (p.op()) {
                case GET -> {
                    if (stream != null || outgoing.size() >= 8) {
                        send(player, p.control(Op.RETRY, 0));
                        return;
                    }
                    byte[] file = catalog.find(p.hash());
                    if (file == null) {
                        send(player, p.control(Op.RETRY, 0));
                        return;
                    }
                    stream = new Transfer(p, file);
                    outgoing.put(user, stream);
                }
                case NEXT -> {
                    if (stream == null || !stream.accepts(p) || !catalog.published(p.hash())) return;
                }
                case OFFER, DATA -> {
                    upload(player, user, operator, p);
                    return;
                }
                default -> { return; }
            }
            stream.send(part -> send(player, part));
            if (stream.complete()) outgoing.remove(user);
        } catch (IOException | RuntimeException bad) {
            incoming.remove(user);
            send(player, p.control(Op.DENIED, 0));
            LOG.debug("走行音传输拒绝 {}: {}", p.hash(), bad.getMessage());
        }
    }

    private void upload(ServerPlayer player, UUID user, boolean operator, AudioPacket p) throws IOException {
        var transfer = incoming.get(user);
        String bp = p.blueprint();
        if (!catalog.accepts(bp, p.hash()) || !operator && !approved.getOrDefault(user, Set.of()).contains(bp)) {
            if (transfer != null && transfer.start.same(p)) incoming.remove(user);
            if (p.op() == Op.OFFER || transfer != null) send(player, p.control(Op.RETRY, 0));
            return;
        }
        if (p.op() == Op.OFFER) {
            if (!catalog.fits(bp, p.hash(), p.size())) {
                send(player, p.control(Op.DENIED, 0));
            } else if (catalog.find(p.hash()) != null) {
                send(player, p.control(Op.DONE, 0));
            } else if (transfer != null || incoming.size() >= 8
                    || incoming.values().stream().anyMatch(t -> t.start.hash().equals(p.hash()))) {
                send(player, p.control(Op.RETRY, 0));
            } else {
                incoming.put(user, new Transfer(p, new byte[p.size()]));
                send(player, p.control(Op.NEXT, 0));
            }
            return;
        }
        if (transfer == null || !transfer.start.same(p)) return;
        if (!transfer.accepts(p)) {
            incoming.remove(user);
            send(player, p.control(Op.RETRY, 0));
            return;
        }
        transfer.accept(p, reply -> send(player, reply));
        if (transfer.complete()) {
            incoming.remove(user);
            catalog.save(bp, p.hash(), transfer.buffer);
            send(player, p.control(Op.DONE, 0));
        }
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        var state = WORLDS.get(event.getServer());
        if (state == null) return;
        state.requests.clear();
        if (event.getServer().getTickCount() % 100 != 0) return;
        state.submit(() -> {
            long now = System.nanoTime();
            state.incoming.values().removeIf(t -> now - t.touched >= TIMEOUT);
            state.outgoing.values().removeIf(t -> now - t.touched >= TIMEOUT);
        });
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        UUID user = player.getUUID();
        var state = WORLDS.get(player.server);
        if (state != null) state.submit(() -> {
            state.incoming.remove(user);
            state.outgoing.remove(user);
            state.approved.remove(user);
        });
    }

    @SubscribeEvent public static void stop(ServerStoppedEvent event) {
        var state = WORLDS.remove(event.getServer());
        if (state != null) state.io.shutdown();
    }
}
