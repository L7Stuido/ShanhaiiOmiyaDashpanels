package jp.omiyalab.omiyasignals.network;

import jp.omiyalab.omiyasignals.OmiyaSignals;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server-issued, per-player browser URL. The token is in the URL fragment and is never sent to HTTP. */
public record WebUiOpenPayload(String url, String role, String playerName) implements CustomPacketPayload {
    public static final Type<WebUiOpenPayload> TYPE = new Type<>(
        net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(OmiyaSignals.MOD_ID, "webui_open"));
    public static final StreamCodec<RegistryFriendlyByteBuf, WebUiOpenPayload> CODEC = StreamCodec.composite(
        ByteBufCodecs.stringUtf8(1024), WebUiOpenPayload::url,
        ByteBufCodecs.stringUtf8(24), WebUiOpenPayload::role,
        ByteBufCodecs.stringUtf8(64), WebUiOpenPayload::playerName,
        WebUiOpenPayload::new);

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
