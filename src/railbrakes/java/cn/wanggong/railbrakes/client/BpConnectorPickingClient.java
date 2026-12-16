package cn.wanggong.railbrakes.client;

import cn.wanggong.railbrakes.*;
import cn.wanggong.railbrakes.block.BpConnectorBlock;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import cn.wanggong.railbrakes.menu.BpConnectorUsePacket;
import cn.wanggong.railbrakes.registry.ModItems;
import dev.ryanhcode.sable.companion.SableCompanion;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid=RailBrakes.MOD_ID,value=Dist.CLIENT)
public final class BpConnectorPickingClient {
    public static BpConnectorPicking.Hit selectedConnector;
    public static BpConnectorPicking.Hit selectedHead;
    public static PneumaticEndpointPicking.Hit selectedEndpoint;
    public static void pick(float partial) {
        selectedConnector=null;selectedHead=null;selectedEndpoint=null;
        var mc=Minecraft.getInstance();var player=mc.player;
        if(player==null||mc.level==null)return;
        Vec3 eye=SableCompanion.INSTANCE.getEyePositionInterpolated(player,partial);
        Vec3 end=eye.add(player.getViewVector(partial).scale(player.blockInteractionRange()));
        var previous=mc.hitResult;
        // A seated instrument pick uses the panel anchor as its logical hit point.
        // Its distance cannot be compared with a hose behind the visible control.
        if (previous instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && com.shanhaii.dashpanels.reverser.content.client.PanelPicking.cabPanel(hit.getBlockPos())) return;
        double limit=previous==null||previous.getType()==HitResult.Type.MISS?eye.distanceToSqr(end):
                SableCompanion.INSTANCE.distanceSquaredWithSubLevels(mc.level,eye,previous.getLocation());
        var target=BpConnectorPicking.nearest(mc.level,eye,end,limit,connector->{
            var body=SableCompanion.INSTANCE.getContainingClient(connector);
            return body==null?null:body.renderPose(partial);
        });
        if(target!=null){selectedConnector=target;mc.hitResult=target.blockHit();mc.crosshairPickEntity=null;}
        var interactionStack=player.getMainHandItem().isEmpty()?player.getOffhandItem():player.getMainHandItem();
        if(ModItems.isHose(interactionStack)) {
            var port=BpConnectorPicking.trackOccludedHosePort(player,eye,end,previous,partial);
            var endpoint=PneumaticEndpointPicking.trackOccludedPort(player,eye,end,previous,partial,c->{
                var body=SableCompanion.INSTANCE.getContainingClient(c);
                return body==null?null:body.renderPose(partial);
            });
            if(endpoint!=null&&(port==null||endpoint.distanceSquared()<port.distanceSquared())){
                selectedEndpoint=endpoint;mc.hitResult=endpoint.blockHit();mc.crosshairPickEntity=null;
            }else if(port!=null){selectedConnector=port;mc.hitResult=port.blockHit();mc.crosshairPickEntity=null;}
            selectedHead=null;
        } else {
            boolean couplingWire = interactionStack.getItem() instanceof cn.wanggong.railbrakes.item.CouplerLinkWireItem;
            boolean connectorTool=interactionStack.isEmpty()||BpConnectorBlock.isWrench(interactionStack)||couplingWire
                    ||interactionStack.getItem() instanceof cn.wanggong.railbrakes.item.CableCutterItem;
            if(connectorTool){
                var throughTrack=BpConnectorPicking.trackOccludedConnector(player,eye,end,previous,c->{
                    var body=SableCompanion.INSTANCE.getContainingClient(c);
                    return body==null?null:body.renderPose(partial);
                });
                if(throughTrack!=null){selectedConnector=throughTrack;mc.hitResult=throughTrack.blockHit();mc.crosshairPickEntity=null;}
            }
            if(BpConnectorBlock.isWrench(interactionStack)||couplingWire) selectedHead=null;
            else selectedHead=BpHosePicking.select(player,eye,end,mc.hitResult,partial);
        }
        if(selectedHead!=null){selectedConnector=selectedHead;mc.hitResult=selectedHead.blockHit();mc.crosshairPickEntity=null;}
    }
    @SubscribeEvent public static void use(InputEvent.InteractionKeyMappingTriggered event) {
        var mc=Minecraft.getInstance();
        if(!event.isUseItem()||mc.screen!=null||mc.player==null||mc.level==null||mc.player.isSpectator())return;
        if(selectedEndpoint!=null){
            event.setCanceled(true);event.setSwingHand(false);
            if(event.getHand()!=InteractionHand.MAIN_HAND)return;
            var hand=ModItems.isHose(mc.player.getMainHandItem())?InteractionHand.MAIN_HAND:InteractionHand.OFF_HAND;
            PacketDistributor.sendToServer(new BpConnectorUsePacket(selectedEndpoint.endpoint().getBlockPos(),hand,3));return;
        }
        if(event.getHand()==InteractionHand.MAIN_HAND&&mc.player.getMainHandItem().isEmpty()&&BpHose.held(mc.player)!=null&&selectedHead==null) {
            event.setCanceled(true);event.setSwingHand(false);
            PacketDistributor.sendToServer(new BpConnectorUsePacket(net.minecraft.core.BlockPos.ZERO,InteractionHand.MAIN_HAND,2));return;
        }
        if(!(mc.hitResult instanceof BlockHitResult hit))return;
        BpConnectorBlockEntity connector=selectedConnector==null?null:selectedConnector.connector();
        if(connector==null&&selectedHead!=null)connector=selectedHead.connector();
        if(connector==null&&mc.level.getBlockEntity(hit.getBlockPos()) instanceof BpConnectorBlockEntity blockEntity)
            connector=blockEntity;
        if(connector==null)return;
        // Cancel vanilla's owner-cell validation and send exactly one request per click.
        event.setCanceled(true);event.setSwingHand(false);
        if(event.getHand()!=InteractionHand.MAIN_HAND)return;
        var off=mc.player.getOffhandItem();
        var hand=mc.player.getMainHandItem().isEmpty()&&(ModItems.isHose(off)||BpConnectorBlock.isWrench(off)
                ||off.getItem() instanceof cn.wanggong.railbrakes.item.CableCutterItem
                ||off.getItem() instanceof cn.wanggong.railbrakes.item.CouplerLinkWireItem)
                ?InteractionHand.OFF_HAND:InteractionHand.MAIN_HAND;
        int action = mc.player.getItemInHand(hand).getItem() instanceof cn.wanggong.railbrakes.item.CouplerLinkWireItem
                ? 4 : selectedHead != null ? 1 : 0;
        PacketDistributor.sendToServer(new BpConnectorUsePacket(connector.getBlockPos(),hand,action));
    }
    @SubscribeEvent public static void highlight(net.neoforged.neoforge.client.event.RenderHighlightEvent.Block event) {
        if(selectedHead==null||!event.getTarget().getBlockPos().equals(selectedHead.connector().getBlockPos()))return;
        event.setCanceled(true);
        var camera=event.getCamera().getPosition();
        var box=BpHose.headBox(selectedHead.connector(),event.getDeltaTracker().getGameTimeDeltaPartialTick(false)).move(camera.scale(-1));
        net.minecraft.client.renderer.LevelRenderer.renderLineBox(event.getPoseStack(),event.getMultiBufferSource().getBuffer(net.minecraft.client.renderer.RenderType.lines()),box,1,1,1,.8f);
    }

}
