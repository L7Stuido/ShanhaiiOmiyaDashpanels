package com.shanhaii.omiyadashpanels.audio;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.omiyadashpanels.audio.client.AudioClient;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Each transfer starts with an offer (upload) or a get (download), then uses acknowledged windows. */
@EventBusSubscriber(modid = ReverserAddon.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public record AudioPacket(Op op, UUID id, String hash, String blueprint, int size, int offset, byte[] data)
        implements CustomPacketPayload {
    public enum Op { OFFER, GET, NEXT, DATA, DONE, RETRY, DENIED }
    public static final int CHUNK = 24 * 1024;
    public static final int WINDOW = 4;
    public static final long TIMEOUT = TimeUnit.SECONDS.toNanos(30);
    public static final Type<AudioPacket> TYPE = new Type<>(ReverserAddon.path("running_audio_v1"));
    private static final byte[] EMPTY = new byte[0];
    static final StreamCodec<RegistryFriendlyByteBuf, AudioPacket> CODEC = StreamCodec.of((buf, p) -> {
        buf.writeEnum(p.op);
        buf.writeUUID(p.id);
        buf.writeUtf(p.hash, 64);
        buf.writeUtf(p.blueprint, 64);
        buf.writeVarInt(p.size);
        buf.writeVarInt(p.offset);
        buf.writeByteArray(p.data);
    }, buf -> new AudioPacket(buf.readEnum(Op.class), buf.readUUID(), buf.readUtf(64), buf.readUtf(64),
            buf.readVarInt(), buf.readVarInt(), buf.readByteArray(CHUNK)));

    @Override public Type<AudioPacket> type() { return TYPE; }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("running_audio_1").optional().playBidirectional(TYPE, CODEC, (p, ctx) ->
                ctx.enqueueWork(() -> {
                    if (!p.sane()) return;
                    if (ctx.player() instanceof ServerPlayer player) AudioServer.receive(player, p);
                    else AudioClient.receive(p);
                }));
    }

    public static AudioPacket start(String hash, String blueprint, int size) {
        return new AudioPacket(blueprint.isEmpty() ? Op.GET : Op.OFFER, UUID.randomUUID(), hash, blueprint, size, 0, EMPTY);
    }

    public AudioPacket control(Op operation, int position) {
        return new AudioPacket(operation, id, hash, blueprint, size, position, EMPTY);
    }

    public boolean sane() {
        if (!AudioFiles.valid(hash) || (!blueprint.isEmpty() && !AudioFiles.valid(blueprint))
                || size < 0 || size > AudioFiles.MAX_FILE || offset < 0 || offset >= AudioFiles.MAX_FILE) return false;
        if (op == Op.DATA)
            return offset < size && offset % CHUNK == 0 && data.length == Math.min(CHUNK, size - offset);
        if (data.length != 0) return false;
        return switch (op) {
            case OFFER -> !blueprint.isEmpty() && size > 0 && offset == 0;
            case GET -> blueprint.isEmpty() && size == 0 && offset == 0;
            case NEXT -> offset < size && offset % (WINDOW * CHUNK) == 0;
            default -> offset == 0;
        };
    }

    public boolean same(AudioPacket other) {
        return id.equals(other.id) && hash.equals(other.hash) && blueprint.equals(other.blueprint);
    }

    public static final class Transfer {
        public final AudioPacket start;
        public final byte[] buffer;
        public int offset;
        public long touched = System.nanoTime();

        public Transfer(AudioPacket start, byte[] buffer) {
            this.start = start;
            this.buffer = buffer;
        }

        public boolean accepts(AudioPacket p) {
            return start.same(p) && p.offset == offset && p.size == buffer.length && p.sane();
        }

        public boolean complete() { return offset == buffer.length; }

        public void send(Consumer<AudioPacket> output) {
            int limit = Math.min(buffer.length, offset + WINDOW * CHUNK);
            while (offset < limit) {
                int end = Math.min(offset + CHUNK, limit);
                output.accept(new AudioPacket(Op.DATA, start.id, start.hash, start.blueprint,
                        buffer.length, offset, Arrays.copyOfRange(buffer, offset, end)));
                offset = end;
            }
            touched = System.nanoTime();
        }

        public void accept(AudioPacket part, Consumer<AudioPacket> output) {
            System.arraycopy(part.data, 0, buffer, offset, part.data.length);
            offset += part.data.length;
            touched = System.nanoTime();
            if (!complete() && offset % (WINDOW * CHUNK) == 0)
                output.accept(part.control(Op.NEXT, offset));
        }
    }

    public static ThreadPoolExecutor worker(String name) {
        return new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(128), task -> {
            var thread = new Thread(task, name);
            thread.setDaemon(true);
            return thread;
        });
    }
}
