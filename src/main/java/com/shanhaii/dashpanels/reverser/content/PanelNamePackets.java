package com.shanhaii.dashpanels.reverser.content;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.index.PanelTags;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Wrench-only panel-name update. The expected value prevents stale GUI overwrites. */
public final class PanelNamePackets {
    private PanelNamePackets() { }
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("panel_name_1").playToServer(Update.TYPE, Update.CODEC, (packet, context) ->
                context.enqueueWork(() -> {
                    var player = context.player();
                    if (!player.mayBuild() || player.isSpectator()
                            || !player.getMainHandItem().is(PanelTags.Items.WRENCH)
                            || !SableDashpanelsAccess.isWithinInteractionRange(player, packet.pos())) return;
                    if (!(SableDashpanelsAccess.findBlockEntity(player.level(), packet.pos()) instanceof AbstractPanelBlockEntity panel)
                            || !(panel instanceof PanelNameAccess access)
                            || !access.panelName().equals(packet.expected())) return;
                    access.panelName(packet.value());
                    panel.setChanged();
                    panel.blockChanged();
                }));
    }

    public record Update(BlockPos pos, String expected, String value) implements CustomPacketPayload {
        public static final Type<Update> TYPE = new Type<>(ReverserAddon.path("panel_name"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Update> CODEC = StreamCodec.of((buf, packet) -> {
            buf.writeBlockPos(packet.pos());
            buf.writeUtf(packet.expected(), 128);
            buf.writeUtf(packet.value(), 128);
        }, buf -> new Update(buf.readBlockPos(), buf.readUtf(128), buf.readUtf(128)));
        @Override public Type<Update> type() { return TYPE; }
    }
}
