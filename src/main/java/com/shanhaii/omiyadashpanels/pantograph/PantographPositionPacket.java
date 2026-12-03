package com.shanhaii.omiyadashpanels.pantograph;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public record PantographPositionPacket(int menuId,int axis,int value) implements CustomPacketPayload {
    public static final Type<PantographPositionPacket> TYPE=new Type<>(ReverserAddon.path("pantograph_position"));
    public static final StreamCodec<RegistryFriendlyByteBuf,PantographPositionPacket> CODEC=StreamCodec.of((b,p)->{b.writeVarInt(p.menuId);b.writeByte(p.axis);b.writeShort(p.value);},b->new PantographPositionPacket(b.readVarInt(),b.readByte(),b.readShort()));
    @Override public Type<PantographPositionPacket> type(){return TYPE;}
    public static void register(RegisterPayloadHandlersEvent event){event.registrar("pantograph_position_1").playToServer(TYPE,CODEC,(p,c)->c.enqueueWork(()->{
        if(c.player().containerMenu instanceof PantographPositionMenu menu&&menu.containerId==p.menuId)menu.setOffset(c.player(),p.axis,p.value);
    }));}
}
