package jp.omiyalab.omiyasignals.network;

import jp.omiyalab.omiyasignals.OmiyaSignals;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import java.util.UUID;

public final class WebUiPackets {
    public static final int UPLOAD = 24 * 1024;
    public static final int DOWNLOAD = 192 * 1024;
    private WebUiPackets() {}

    public record Request(UUID id, String method, String target, int offset, boolean last, byte[] bytes) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(OmiyaSignals.MOD_ID, "web_request_v1"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeUUID(p.id); buf.writeUtf(p.method, 6); buf.writeUtf(p.target, 768);
            buf.writeVarInt(p.offset); buf.writeBoolean(p.last); buf.writeByteArray(p.bytes);
        }, buf -> new Request(buf.readUUID(), buf.readUtf(6), buf.readUtf(768), buf.readVarInt(), buf.readBoolean(), buf.readByteArray(UPLOAD)));
        public Type<Request> type() { return TYPE; }
    }

    public record Reply(UUID id, int status, int offset, int total, byte[] bytes) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(OmiyaSignals.MOD_ID, "web_reply_v1"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeUUID(p.id); buf.writeVarInt(p.status); buf.writeVarInt(p.offset);
            buf.writeVarInt(p.total); buf.writeByteArray(p.bytes);
        }, buf -> new Reply(buf.readUUID(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readByteArray(DOWNLOAD)));
        public Type<Reply> type() { return TYPE; }
    }
}

