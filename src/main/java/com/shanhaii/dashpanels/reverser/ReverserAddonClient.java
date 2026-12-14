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
        com.shanhaii.omiyadashpanels.instrument.client.InstrumentClient.register(modEventBus);
        com.shanhaii.omiyadashpanels.controls.client.ControlClient.register(modEventBus);
        com.shanhaii.omiyadashpanels.cab.client.CabHud.register(modEventBus);
        com.shanhaii.omiyadashpanels.crew.client.CrewActors.register();
        com.shanhaii.omiyadashpanels.cab.client.ParkingMarkerRenderer.register();
        ReverserPreloadedModels.init();
        jp.omiyalab.omiyasignals.client.WaysideRenderer.init();
        modEventBus.addListener(PreLoadedModelHandler::registerAdditional);
        modEventBus.addListener(PreLoadedModelHandler::bakingCompleted);
        modEventBus.addListener(PanelSkinModelCache::capture);
        modEventBus.addListener(ReverserAddonClient::registerBlockEntityRenderers);
    }

    private static void registerBlockEntityRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(jp.omiyalab.omiyasignals.block.OmiyaBlocks.OMIYA_SIGNAL_BE.get(),c -> new jp.omiyalab.omiyasignals.client.WaysideRenderer());
        event.registerBlockEntityRenderer(moth.boxxed.panels.index.PanelBlockEntities.PANEL.get(), c -> new com.shanhaii.dashpanels.reverser.content.client.UnifiedPanelRenderer<>());
        event.registerBlockEntityRenderer(moth.boxxed.panels.index.PanelBlockEntities.WALL_PANEL.get(), c -> new com.shanhaii.dashpanels.reverser.content.client.UnifiedPanelRenderer<>());
        event.registerBlockEntityRenderer(moth.boxxed.panels.index.PanelBlockEntities.CEILING_PANEL.get(), c -> new com.shanhaii.dashpanels.reverser.content.client.UnifiedPanelRenderer<>());
        event.registerBlockEntityRenderer(
                ReverserBlockEntities.TRANSPARENT_WALL_PANEL.get(),
                context -> new com.shanhaii.dashpanels.reverser.content.client.UnifiedPanelRenderer<>()
        );
        event.registerBlockEntityRenderer(
                ReverserBlockEntities.ELCONTROLLER.get(),
                context -> new com.shanhaii.dashpanels.reverser.content.client.UnifiedPanelRenderer<>()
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
