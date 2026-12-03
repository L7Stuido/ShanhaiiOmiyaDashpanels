package com.shanhaii.dashpanels.reverser.content;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.index.PanelTags;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import java.util.UUID;

public record CableLengthPacket(BlockPos pos,UUID socket,UUID peer,double expected,double slack) implements CustomPacketPayload {
    public static final Type<CableLengthPacket> TYPE=new Type<>(ReverserAddon.path("cable_length"));
    public static final StreamCodec<RegistryFriendlyByteBuf,CableLengthPacket> CODEC=StreamCodec.of((b,p)->{
        b.writeBlockPos(p.pos);b.writeUUID(p.socket);b.writeUUID(p.peer);b.writeDouble(p.expected);b.writeDouble(p.slack);
    },b->new CableLengthPacket(b.readBlockPos(),b.readUUID(),b.readUUID(),b.readDouble(),b.readDouble()));
    @Override public Type<CableLengthPacket> type(){return TYPE;}
    public static void register(RegisterPayloadHandlersEvent event){
        event.registrar("cable_length_1").playToServer(TYPE,CODEC,(p,c)->c.enqueueWork(()->{
            var player=c.player();
            if(!player.isAlive()||!player.mayBuild()||player.isSpectator()
                    ||!(player.getMainHandItem().is(PanelTags.Items.WRENCH)||player.getOffhandItem().is(PanelTags.Items.WRENCH))
                    ||!SableDashpanelsAccess.isWithinInteractionRange(player,p.pos))return;
            if(SableDashpanelsAccess.findBlockEntity(player.level(),p.pos) instanceof AbstractPanelBlockEntity panel)
                for(var module:panel.getModules().values())if(module instanceof CouplingSocketModule socket)
                    for(var port:socket.ports())if(port.socketId().equals(p.socket)&&CouplingPanels.root(module) instanceof ServerLevel level){
                        CouplingNetworkSavedData.adjustSlack(level,port,p.peer,p.expected,p.slack);return;
                    }
        }));
    }
}
