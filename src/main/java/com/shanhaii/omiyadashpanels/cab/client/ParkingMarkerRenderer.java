package com.shanhaii.omiyadashpanels.cab.client;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.index.ReverserItems;
import com.shanhaii.omiyadashpanels.operations.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import java.util.List;

@EventBusSubscriber(modid=ReverserAddon.MOD_ID,value=Dist.CLIENT)
public final class ParkingMarkerRenderer {
    private static List<ParkingMarkers.Marker> markers=List.of();
    public static void register(){MarkerPackets.client=list->markers=list;}
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e){markers=List.of();}
    @SubscribeEvent public static void render(RenderLevelStageEvent e) {
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS)return;
        var mc=Minecraft.getInstance();
        // World markers are editing aids, visible only to the player holding the tool in either hand.
        if(mc.level==null||mc.player==null||!mc.player.isHolding(ReverserItems.PARKING_MARKER.get()))return;
        var camera=e.getCamera();var origin=camera.getPosition();var stack=e.getPoseStack();
        var buffers=mc.renderBuffers().bufferSource();
        for(var marker:markers) {
            if(!marker.dimension().equals(mc.level.dimension().location().toString())||marker.world().distanceToSqr(origin)>128*128)continue;
            stack.pushPose();var p=marker.world().add(0,1,0);stack.translate(p.x-origin.x,p.y-origin.y,p.z-origin.z);
            stack.mulPose(camera.rotation());stack.scale(.7F,.7F,.7F);
            mc.getItemRenderer().renderStatic(new ItemStack(ReverserItems.PARKING_MARKER.get()),ItemDisplayContext.FIXED,LightTexture.FULL_BRIGHT,OverlayTexture.NO_OVERLAY,stack,buffers,mc.level,0);
            stack.popPose();
        }
    }
}
