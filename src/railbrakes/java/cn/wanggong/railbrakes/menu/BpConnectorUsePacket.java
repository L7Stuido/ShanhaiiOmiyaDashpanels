package cn.wanggong.railbrakes.menu;

import cn.wanggong.railbrakes.BpConnectorInteractionEvents;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Only identifies the owner and hand; the server reconstructs the ray and port itself. */
public record BpConnectorUsePacket(BlockPos pos, InteractionHand hand, int action) implements CustomPacketPayload {
    public BpConnectorUsePacket(BlockPos pos,InteractionHand hand){this(pos,hand,0);}
    public static final Type<BpConnectorUsePacket> TYPE=new Type<>(ReverserAddon.path("bp_connector_use"));
    public static final StreamCodec<RegistryFriendlyByteBuf,BpConnectorUsePacket> CODEC=StreamCodec.of(
            (b,p)->{b.writeBlockPos(p.pos);b.writeEnum(p.hand);b.writeByte(p.action);},b->new BpConnectorUsePacket(b.readBlockPos(),b.readEnum(InteractionHand.class),b.readUnsignedByte()));
    @Override public Type<BpConnectorUsePacket> type(){return TYPE;}
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("bp_use_2").playToServer(TYPE,CODEC,(p,c)->c.enqueueWork(()->{
            if(c.player() instanceof ServerPlayer player){
                if(p.action==2)cn.wanggong.railbrakes.BpHose.drop(player);
                else if(p.action==3){
                    var result=cn.wanggong.railbrakes.PneumaticEndpointInteractionEvents.use(player,p.pos,p.hand);
                    if(Boolean.getBoolean("panelPickingPreview"))System.out.println("BP_USE_PACKET_DIAGNOSTIC pos="+p.pos+" action="+p.action+" result="+result+" player="+player.blockPosition()+" hand="+player.getItemInHand(p.hand));
                }
                else if(p.action<=1||p.action==4){
                    var result=BpConnectorInteractionEvents.use(player,p.pos,p.hand,p.action==1);
                    if(Boolean.getBoolean("panelPickingPreview"))System.out.println("BP_USE_PACKET_DIAGNOSTIC pos="+p.pos+" action="+p.action+" result="+result+" player="+player.blockPosition()+" hand="+player.getItemInHand(p.hand)+" menu="+player.containerMenu.getClass().getName()+" level="+player.serverLevel().dimension());
                }
            }
        }));
    }
}
