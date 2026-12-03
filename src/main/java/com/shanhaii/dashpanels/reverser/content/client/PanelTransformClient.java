package com.shanhaii.dashpanels.reverser.content.client;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import com.shanhaii.dashpanels.reverser.content.PanelGeometry;
import com.shanhaii.dashpanels.reverser.content.PanelNameAccess;
import dev.ryanhcode.sable.companion.SableCompanion;
import moth.boxxed.panels.api.module.PlacementManager;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.index.PanelTags;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.InputEvent;

@EventBusSubscriber(modid=ReverserAddon.MOD_ID,value=Dist.CLIENT)
public final class PanelTransformClient {
    @SubscribeEvent public static void wrench(InputEvent.InteractionKeyMappingTriggered event) {
        var mc = Minecraft.getInstance();
        if (!event.isUseItem() || event.getHand() != InteractionHand.MAIN_HAND || mc.screen != null
                || mc.player == null || mc.player.isSpectator() || !mc.player.getMainHandItem().is(PanelTags.Items.WRENCH)) return;
        boolean transform = Screen.hasControlDown();
        if (!transform && !mc.player.isShiftKeyDown() && !mc.options.keyShift.isDown()) return;
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || !(SableDashpanelsAccess.findBlockEntity(mc.level,hit.getBlockPos()) instanceof AbstractPanelBlockEntity panel)) return;
        if (transform) mc.setScreen(new PanelTransformScreen(panel));
        else if (panel instanceof PanelNameAccess && panelBodyHit(panel)) mc.setScreen(new PanelNameScreen(panel));
        else return;
        // Consume before vanilla sends use-on-block: a sneak-wrench packet can remove the selected module.
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    private static boolean panelBodyHit(AbstractPanelBlockEntity panel) {
        var player=Minecraft.getInstance().player;
        if(player==null)return false;
        var eye=SableCompanion.INSTANCE.getEyePositionInterpolated(player,1);
        var view=player.getViewVector(1);
        var ray=PanelPicking.ray(panel,eye,view,1);
        var body=PanelGeometry.clip(panel.getBlockState().getShape(panel.getLevel(),panel.getBlockPos()),PanelGeometry.body(panel),ray.eye(),ray.end());
        if(body==null)return false;
        double nearest=Double.POSITIVE_INFINITY;
        for(var module:panel.getModules().values()) {
            if(PlacementManager.isMovingModule(module))continue;
            var hit=PanelGeometry.clip(module.getVoxelShape(),PanelGeometry.shape(module),ray.eye(),ray.end());
            if(hit!=null)nearest=Math.min(nearest,hit.distanceSquared());
        }
        return body.distanceSquared()<=nearest+1.0e-6;
    }
    @SubscribeEvent public static void outline(RenderHighlightEvent.Block event) {
        var mc=Minecraft.getInstance();if(mc.level==null)return;
        if(!(SableDashpanelsAccess.findBlockEntity(mc.level,event.getTarget().getBlockPos()) instanceof AbstractPanelBlockEntity panel))return;
        if(PanelGeometry.supported(panel.getBlockState()))event.setCanceled(true); // UnifiedPanelRenderer draws it in the same render pass as modules.
    }
}
