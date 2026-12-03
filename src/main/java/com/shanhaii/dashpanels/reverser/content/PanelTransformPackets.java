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

public final class PanelTransformPackets {
    public static void register(RegisterPayloadHandlersEvent e) {
        e.registrar("panel_transform_1").playToServer(Update.TYPE,Update.CODEC,(p,c)->c.enqueueWork(()->{
            var player=c.player();
            if (!player.mayBuild() || player.isSpectator() || !player.getMainHandItem().is(PanelTags.Items.WRENCH)
                    || !SableDashpanelsAccess.isWithinInteractionRange(player,p.pos)) return;
            if (SableDashpanelsAccess.findBlockEntity(player.level(),p.pos) instanceof AbstractPanelBlockEntity panel) {
                if (!((PanelTransformAccess)panel).panelTransform().equals(p.expected)) return;
                ((PanelTransformAccess)panel).panelTransform(p.value); panel.setChanged(); panel.blockChanged();
            }
        }));
    }
    public record Update(BlockPos pos,PanelTransform expected,PanelTransform value) implements CustomPacketPayload {
        public static final Type<Update> TYPE=new Type<>(ReverserAddon.path("panel_transform"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Update> CODEC=StreamCodec.of((b,p)->{
            b.writeBlockPos(p.pos); write(b,p.expected); write(b,p.value);
        },b->new Update(b.readBlockPos(),read(b),read(b)));
        private static void write(RegistryFriendlyByteBuf b,PanelTransform t) {
            b.writeVec3(t.offset());b.writeVec3(t.rotation());b.writeVec3(t.pivot());
        }
        private static PanelTransform read(RegistryFriendlyByteBuf b) { return new PanelTransform(b.readVec3(),b.readVec3(),b.readVec3()); }
        @Override public Type<Update> type(){return TYPE;}
    }
}
