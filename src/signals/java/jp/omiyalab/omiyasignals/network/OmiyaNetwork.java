package jp.omiyalab.omiyasignals.network;

import jp.omiyalab.omiyasignals.OmiyaEvents;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class OmiyaNetwork {
    public static java.util.function.Consumer<WebUiOpenPayload> webUiClientHandler = packet -> {};
    public static java.util.function.Consumer<WebUiPackets.Reply> webReply = packet -> {};
    private OmiyaNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        GogglesPackets.register(registrar.optional());
        WaysidePackets.register(event.registrar("2"));
        registrar.optional().playToServer(WebUiPackets.Request.TYPE, WebUiPackets.Request.CODEC,
            (packet, ctx) -> OmiyaEvents.webRequest((ServerPlayer) ctx.player(), packet));
        registrar.optional().playToClient(WebUiPackets.Reply.TYPE, WebUiPackets.Reply.CODEC,
            (packet, ctx) -> webReply.accept(packet));
        registrar.optional().playToServer(
            AtsResponderEditPayload.TYPE,
            AtsResponderEditPayload.CODEC,
            AtsResponderEditPayload::handle
        );
        registrar.optional().playToClient(
            WebUiOpenPayload.TYPE,
            WebUiOpenPayload.CODEC,
            (packet, context) -> context.enqueueWork(() -> webUiClientHandler.accept(packet))
        );
    }
}
