package com.shanhaii.omiyadashpanels.consist;

import com.google.gson.JsonObject;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.omiyadashpanels.consist.client.ConsistClient;
import dev.rew1nd.sableschematicapi.tool.SableSchematicApiItems;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;

import static com.shanhaii.omiyadashpanels.consist.ConsistTransfers.*;

@EventBusSubscriber(modid = ReverserAddon.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class ConsistNetwork {
    private ConsistNetwork() {}
    private static final Map<MinecraftServer, Hub> hubs = new IdentityHashMap<>();

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("consist_placement_1").optional();
        registrar.playToServer(Begin.TYPE, Begin.CODEC, (p, c) -> c.enqueueWork(() -> {
            var player = (ServerPlayer) c.player();
            if (!connected(player)) return;
            Key key = new Key(player.getUUID(), p.id);
            Hub hub = hubs.computeIfAbsent(player.getServer(), unused -> new Hub());
            try {
                var manifest = new Manifest(p.action, p.refs);
                send(player, p.id, hub.begin(key, manifest, p.inline, p.resume, backend(player), System.nanoTime()));
            } catch (IllegalArgumentException e) {
                send(player, p.id, new Done(encode(error(message(e)))));
            }
        }));
        registrar.playToServer(Part.TYPE, Part.CODEC, (p, c) -> c.enqueueWork(() -> {
            var player = (ServerPlayer) c.player();
            if (!connected(player)) return;
            Hub hub = hubs.get(player.getServer());
            if (hub == null) return;
            var step = hub.part(new Key(player.getUUID(), p.id), p.slot, p.sequence, p.bytes,
                    backend(player), System.nanoTime());
            send(player, p.id, step);
        }));
        registrar.playToClient(Pull.TYPE, Pull.CODEC, (p, c) -> c.enqueueWork(() -> ConsistClient.pull(p)));
        registrar.playToClient(Reply.TYPE, Reply.CODEC, (p, c) -> c.enqueueWork(() -> ConsistClient.receive(p)));
    }

    private static boolean connected(ServerPlayer player) {
        var server = player.getServer();
        return server != null && server.getPlayerList().getPlayer(player.getUUID()) == player;
    }

    private static Backend backend(ServerPlayer player) {
        return new Backend() {
            @Override public void authorize(String action) {
                if ("upload".equals(action) && !player.hasPermissions(2))
                    throw new IllegalStateException("写入服务器车辆库需要 OP2 权限");
                // Reject ineligible direct placement before probing the library or requesting files.
                // PlacementGuard rechecks these conditions at reservation and during actual placement.
                if (!"place".equals(action)) return;
                if (!player.isAlive() || player.isSpectator() || !player.mayBuild())
                    throw new IllegalStateException("玩家状态不允许放车");
                if (!player.hasPermissions(2) || !player.isHolding(SableSchematicApiItems.BLUEPRINT_TOOL.get()))
                    throw new IllegalStateException("整列直放需要 OP2 且手持蓝图工具，普通生存请使用原投影/建造流程");
            }

            public byte[] cached(String hash) throws Exception {
                MinecraftServer server = player.getServer();
                return ConsistService.exists(server, hash) ? ConsistService.read(server, hash) : null;
            }

            public JsonObject handle(String action, JsonObject request, Map<String, byte[]> files) throws Exception {
                return ConsistService.handle(player, action, request, files);
            }
        };
    }

    private static void send(ServerPlayer player, UUID id, Step step) {
        if (step instanceof Need n)
            PacketDistributor.sendToPlayer(player, new Pull(id, n.slot(), n.first(), n.mask()));
        else if (step instanceof Done d)
            PacketDistributor.sendToPlayer(player, new Reply(id, d.json()));
    }

    /** Out-of-band progress from an existing job. The GUI receives the service's JSON unchanged. */
    public static void reply(ServerPlayer player, JsonObject result) {
        var server = player.getServer();
        if (server == null) return;
        byte[] json = encode(result);
        server.execute(() -> {
            if (connected(player) && player.connection.hasChannel(Reply.TYPE))
                PacketDistributor.sendToPlayer(player, new Reply(null, json));
        });
    }

    @EventBusSubscriber(modid = ReverserAddon.MOD_ID)
    public static final class Lifecycle {
        @SubscribeEvent
        public static void tick(ServerTickEvent.Post event) {
            var server = event.getServer();
            if (server.getTickCount() % 200 == 0) {
                Hub hub = hubs.get(server);
                if (hub != null) hub.expire(System.nanoTime());
            }
        }

        @SubscribeEvent
        public static void stopped(ServerStoppedEvent event) { hubs.remove(event.getServer()); }
    }

    public record Begin(UUID id, String action, List<Ref> refs, byte[] inline, boolean resume)
            implements CustomPacketPayload {
        public static final Type<Begin> TYPE = new Type<>(ReverserAddon.path("consist_begin"));
        static final StreamCodec<RegistryFriendlyByteBuf, Begin> CODEC = StreamCodec.of((b, p) -> {
            b.writeUUID(p.id);
            b.writeUtf(p.action, 64);
            b.writeVarInt(p.refs.size());
            for (Ref ref : p.refs) {
                b.writeUtf(ref.key(), 128);
                b.writeUtf(ref.hash(), 64);
                b.writeVarInt(ref.size());
            }
            b.writeByteArray(p.inline);
            b.writeBoolean(p.resume);
        }, b -> {
            UUID id = b.readUUID();
            String action = b.readUtf(64);
            int n = b.readVarInt();
            if (n < 1 || n > MAX_FILES + 1) throw new IllegalArgumentException("整列请求清单大小无效");
            var refs = new ArrayList<Ref>(n);
            for (int i = 0; i < n; i++) refs.add(new Ref(b.readUtf(128), b.readUtf(64), b.readVarInt()));
            return new Begin(id, action, List.copyOf(refs), b.readByteArray(INLINE), b.readBoolean());
        });
        @Override public Type<Begin> type() { return TYPE; }
    }

    public record Part(UUID id, int slot, int sequence, byte[] bytes) implements CustomPacketPayload {
        public static final Type<Part> TYPE = new Type<>(ReverserAddon.path("consist_part"));
        static final StreamCodec<RegistryFriendlyByteBuf, Part> CODEC = StreamCodec.of((b, p) -> {
            b.writeUUID(p.id);
            b.writeVarInt(p.slot);
            b.writeVarInt(p.sequence);
            b.writeByteArray(p.bytes);
        }, b -> new Part(b.readUUID(), b.readVarInt(), b.readVarInt(), b.readByteArray(CHUNK)));
        @Override public Type<Part> type() { return TYPE; }
    }

    public record Pull(UUID id, int slot, int first, int mask) implements CustomPacketPayload {
        public static final Type<Pull> TYPE = new Type<>(ReverserAddon.path("consist_pull"));
        static final StreamCodec<RegistryFriendlyByteBuf, Pull> CODEC = StreamCodec.of((b, p) -> {
            b.writeUUID(p.id);
            b.writeVarInt(p.slot);
            b.writeVarInt(p.first);
            b.writeByte(p.mask);
        }, b -> new Pull(b.readUUID(), b.readVarInt(), b.readVarInt(), b.readUnsignedByte()));
        @Override public Type<Pull> type() { return TYPE; }
    }

    public record Reply(UUID id, byte[] json) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ReverserAddon.path("consist_reply"));
        static final StreamCodec<RegistryFriendlyByteBuf, Reply> CODEC = StreamCodec.of((b, p) -> {
            b.writeBoolean(p.id != null);
            if (p.id != null) b.writeUUID(p.id);
            b.writeByteArray(p.json);
        }, b -> new Reply(b.readBoolean() ? b.readUUID() : null, b.readByteArray(MAX_REPLY)));
        @Override public Type<Reply> type() { return TYPE; }
    }
}
