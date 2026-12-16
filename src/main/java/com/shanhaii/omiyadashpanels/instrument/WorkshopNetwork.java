package com.shanhaii.omiyadashpanels.instrument;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.omiyadashpanels.instrument.client.InstrumentClient;
import com.shanhaii.omiyadashpanels.trainpack.VehiclePack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

public final class WorkshopNetwork {
    public enum Action { INDEX, FETCH, DOWNLOAD, INSTALL, ISSUE, STATUS }
    public static final int CHUNK = 24 * 1024;
    private static final Map<String, InstrumentPack> library = new HashMap<>();
    private static final Map<UUID, Transfer> uploads = new HashMap<>();
    private static final Map<UUID, Outgoing> downloads = new HashMap<>();
    private static final Set<UUID> pending = new HashSet<>();
    private static final Map<UUID, Long> fetchAfter = new HashMap<>();

    public record Packet(Action action, BlockPos pos, String key, int offset, int total, byte[] data)
            implements CustomPacketPayload {
        static final Type<Packet> TYPE = new Type<>(ReverserAddon.path("instrument_workshop"));
        static final StreamCodec<RegistryFriendlyByteBuf, Packet> CODEC = StreamCodec.of((b, p) -> {
            b.writeEnum(p.action);
            b.writeBlockPos(p.pos);
            b.writeUtf(p.key, 512);
            b.writeVarInt(p.offset);
            b.writeVarInt(p.total);
            b.writeByteArray(p.data);
        }, b -> new Packet(b.readEnum(Action.class), b.readBlockPos(), b.readUtf(512),
                b.readVarInt(), b.readVarInt(), b.readByteArray(CHUNK)));
        public Packet(Action action, BlockPos pos, String key) { this(action, pos, key, 0, 0, new byte[0]); }
        @Override public Type<Packet> type() { return TYPE; }
    }

    public static final class Transfer {
        private final Packet first;
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private long touched;
        public Transfer(Packet packet) { first = packet; }
        public byte[] accept(Packet p) throws IOException {
            if (p.total <= 0 || p.total > VehiclePack.MAX_ZIP || p.total != first.total || !first.key.equals(p.key)
                    || !first.pos.equals(p.pos) || p.action != first.action || p.offset != buffer.size()
                    || p.data.length == 0 || p.data.length > CHUNK || (long)p.offset + p.data.length > p.total)
                throw new IOException("仪表包分片无效");
            touched = System.nanoTime();
            buffer.writeBytes(p.data);
            return buffer.size() == p.total ? buffer.toByteArray() : null;
        }
        public boolean expired() { return System.nanoTime() - touched > 120_000_000_000L; }
    }

    /** Bound each player's bandwidth per tick while keeping the instruments_1 wire format. */
    public static final class Outgoing {
        private static final int CHUNKS_PER_TICK = 8;
        private final Action action;
        private final BlockPos pos;
        private final String key;
        private final byte[] archive;
        private int offset;

        public Outgoing(Action action, BlockPos pos, String key, byte[] archive) {
            this.action = action;
            this.pos = pos;
            this.key = key;
            this.archive = archive;
        }

        public boolean sendBatch(Consumer<Packet> target) {
            for (int i = 0; i < CHUNKS_PER_TICK && offset < archive.length; i++) {
                int end = Math.min(archive.length, offset + CHUNK);
                target.accept(new Packet(action, pos, key, offset, archive.length,
                        Arrays.copyOfRange(archive, offset, end)));
                offset = end;
            }
            return offset == archive.length;
        }

        public int percent() {
            return (int) (100L * offset / archive.length);
        }
    }

    public static void send(Action action, BlockPos pos, String key, byte[] bytes, Consumer<Packet> target) {
        var outgoing = new Outgoing(action, pos, key, bytes);
        while (!outgoing.sendBatch(target)) {
            // Synchronous API for callers outside the tick-driven upload and download queues.
        }
    }

    public static void register(IEventBus bus) {
        bus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("instruments_1")
                .playBidirectional(Packet.TYPE, Packet.CODEC, (p, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) receive(player, p);
                    else InstrumentClient.receive(p);
                })));
        var events = NeoForge.EVENT_BUS;
        events.addListener((ServerStartedEvent e) -> {
            var world = e.getServer().getWorldPath(LevelResource.ROOT);
            for (String hash : hashes(world)) {
                try { library.put(hash, InstrumentPack.load(world, hash)); }
                catch (IOException error) { com.mojang.logging.LogUtils.getLogger().warn("仪表文件损坏 {}", hash, error); }
            }
        });
        events.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p)
                library.keySet().forEach(key -> reply(p, Action.INDEX, key));
        });
        events.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            uploads.remove(e.getEntity().getUUID());
            downloads.remove(e.getEntity().getUUID());
            fetchAfter.remove(e.getEntity().getUUID());
        });
        events.addListener((ServerTickEvent.Post e) -> {
            uploads.values().removeIf(Transfer::expired);
            downloads.entrySet().removeIf(entry -> {
                var player = e.getServer().getPlayerList().getPlayer(entry.getKey());
                return player == null || entry.getValue().sendBatch(part -> PacketDistributor.sendToPlayer(player, part));
            });
        });
        events.addListener((ServerStoppedEvent e) -> {
            library.clear();
            uploads.clear();
            downloads.clear();
            pending.clear();
            fetchAfter.clear();
        });
    }

    public static List<String> hashes(Path root) {
        var dir = root.resolve("omiya_instruments/objects");
        if (!Files.isDirectory(dir)) return List.of();
        try (var paths = Files.list(dir)) {
            return paths.map(p -> p.getFileName().toString()).filter(s -> s.matches("[0-9a-f]{64}")).sorted().toList();
        } catch (IOException e) {
            com.mojang.logging.LogUtils.getLogger().warn("读取仪表库失败", e);
            return List.of();
        }
    }
    public static InstrumentPack find(String hash) { return library.get(hash); }
    public static void installed(MinecraftServer server, VehiclePack.Contents contents) throws IOException {
        for (var asset : contents.assets()) if (asset.kind() == VehiclePack.Kind.INSTRUMENT)
            announce(server, InstrumentPack.read(asset.id(), asset.files()));
    }
    private static void announce(MinecraftServer server, InstrumentPack pack) {
        library.put(pack.hash(), pack);
        for (var player : server.getPlayerList().getPlayers()) reply(player, Action.INDEX, pack.hash());
    }
    private static void reply(ServerPlayer player, Action action, String key) {
        PacketDistributor.sendToPlayer(player, new Packet(action, BlockPos.ZERO, key.substring(0, Math.min(512, key.length()))));
    }
    private static boolean atTable(ServerPlayer player, BlockPos pos) {
        return player.isAlive() && !player.isSpectator() && player.mayBuild()
                && player.distanceToSqr(pos.getCenter()) < 64 && player.level().getBlockState(pos).is(Workshop.block.get());
    }
    private static boolean author(ServerPlayer p) {
        return p.hasPermissions(2) || p.server.isSingleplayerOwner(p.getGameProfile());
    }
    private static void receive(ServerPlayer player, Packet p) {
        UUID user = player.getUUID();
        var server = player.server;
        try {
            if (p.action == Action.FETCH) {
                var pack = library.get(p.key);
                if (pack == null || downloads.containsKey(user) || server.getTickCount() < fetchAfter.getOrDefault(user, 0L)) return;
                fetchAfter.put(user, server.getTickCount() + 3L);
                downloads.put(user, new Outgoing(Action.DOWNLOAD, BlockPos.ZERO, p.key,
                        InstrumentPack.encode("sync", List.of(pack))));
                return;
            }
            if (!atTable(player, p.pos)) return;
            if (p.action == Action.ISSUE) {
                var pack = library.get(p.key);
                if (pack == null) throw new IOException("请先安装到服务器");
                var state = new InstrumentState();
                state.bind(pack);
                if (!player.addItem(state.item())) throw new IOException("背包已满");
                reply(player, Action.STATUS, "已生成 " + pack.definition().name);
                return;
            }
            if (p.action != Action.INSTALL) return;
            if (!author(player)) {
                if (p.offset == 0) reply(player, Action.STATUS, "安装仪表包需要存档所有者或管理员权限");
                return;
            }
            if (p.offset == 0) {
                if (pending.contains(user) || uploads.size() + pending.size() >= 2) throw new IOException("已有仪表包在安装");
                uploads.put(user, new Transfer(p));
            }
            var transfer = uploads.get(user);
            if (transfer == null) return;
            byte[] bytes = transfer.accept(p);
            if (bytes == null) return;
            uploads.remove(user);
            pending.add(user);
            CompletableFuture.supplyAsync(() -> {
                try { return InstrumentPack.decode(bytes); }
                catch (IOException e) { throw new UncheckedIOException(e); }
            }).whenCompleteAsync((packs, error) -> {
                pending.remove(user);
                if (server.getPlayerList().getPlayer(user) != player || !author(player) || !atTable(player, p.pos)) return;
                try {
                    if (error != null) throw new IOException(error.getMessage());
                    InstrumentPack.install(server.getWorldPath(LevelResource.ROOT), packs);
                    packs.forEach(pack -> announce(server, pack));
                    reply(player, Action.STATUS, "已安装 " + packs.size() + " 个元件");
                    if (packs.size() == 1 && p.key.equals(packs.getFirst().hash()))
                        receive(player, new Packet(Action.ISSUE, p.pos, p.key));
                } catch (IOException e) { reply(player, Action.STATUS, String.valueOf(e.getMessage())); }
            }, server);
        } catch (IOException e) {
            uploads.remove(user);
            reply(player, Action.STATUS, String.valueOf(e.getMessage()));
        }
    }
}
