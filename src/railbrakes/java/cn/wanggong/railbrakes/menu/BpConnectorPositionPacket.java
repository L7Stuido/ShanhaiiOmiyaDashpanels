package cn.wanggong.railbrakes.menu;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Only edits the connector already authorised by the player's current open menu. */
public record BpConnectorPositionPacket(int menuId, int axis, int value) implements CustomPacketPayload {
    public static final Type<BpConnectorPositionPacket> TYPE = new Type<>(ReverserAddon.path("bp_connector_position"));
    public static final StreamCodec<RegistryFriendlyByteBuf,BpConnectorPositionPacket> CODEC = StreamCodec.of(
            (b,p) -> { b.writeVarInt(p.menuId); b.writeByte(p.axis); b.writeShort(p.value); },
            b -> new BpConnectorPositionPacket(b.readVarInt(),b.readByte(),b.readShort()));
    @Override public Type<BpConnectorPositionPacket> type() { return TYPE; }
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("bp_position_1").playToServer(TYPE,CODEC,(p,c)->c.enqueueWork(()->{
            var player=c.player();
            if (player.containerMenu instanceof BpConnectorMenu menu && menu.containerId==p.menuId)
                menu.setOffset(player,p.axis,p.value);
        }));
    }
}
