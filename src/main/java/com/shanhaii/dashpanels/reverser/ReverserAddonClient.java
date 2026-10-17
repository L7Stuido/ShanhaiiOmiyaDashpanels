package com.shanhaii.dashpanels.reverser;

import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
import com.shanhaii.dashpanels.reverser.compat.PanelSkinModelCache;
import com.shanhaii.dashpanels.reverser.index.ReverserBlockEntities;
import com.shanhaii.dashpanels.reverser.index.ReverserEntityTypes;
import net.minecraft.client.renderer.entity.NoopRenderer;
import com.shanhaii.dashpanels.reverser.content.TransparentWallPanelRenderer;
import com.shanhaii.dashpanels.reverser.content.ELControllerRenderer;
import com.shanhaii.dashpanels.reverser.content.ReverserClutchRenderer;
import moth.boxxed.panels.util.PreLoadedModelHandler;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

@Mod(value = ReverserAddon.MOD_ID, dist = Dist.CLIENT)
public class ReverserAddonClient {
    public ReverserAddonClient(IEventBus modEventBus) {
        com.shanhaii.omiyadashpanels.controls.client.ControlClient.register(modEventBus);
        ReverserPreloadedModels.init();
        modEventBus.addListener(PreLoadedModelHandler::registerAdditional);
        modEventBus.addListener(PreLoadedModelHandler::bakingCompleted);
        modEventBus.addListener(PanelSkinModelCache::capture);
        modEventBus.addListener(ReverserAddonClient::registerBlockEntityRenderers);
    }

    private static void registerBlockEntityRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(
                ReverserBlockEntities.TRANSPARENT_WALL_PANEL.get(),
                context -> new TransparentWallPanelRenderer()
        );
        event.registerBlockEntityRenderer(
                ReverserBlockEntities.ELCONTROLLER.get(),
                context -> new ELControllerRenderer()
        );
        event.registerBlockEntityRenderer(
                ReverserBlockEntities.REVERSER_CLUTCH.get(),
                ReverserClutchRenderer::new
        );
        event.registerEntityRenderer(
                ReverserEntityTypes.EF_SEAT.get(),
                NoopRenderer::new
        );
    }

}
