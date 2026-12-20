package com.shanhaii.dashpanels.reverser;

import com.shanhaii.dashpanels.reverser.index.ReverserItems;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.index.ReverserCreativeTabs;
import com.shanhaii.dashpanels.reverser.index.ReverserSounds;
import com.shanhaii.dashpanels.reverser.index.ReverserBlocks;
import com.shanhaii.dashpanels.reverser.index.ReverserBlockEntities;
import com.shanhaii.dashpanels.reverser.index.ReverserEntityTypes;
import com.shanhaii.omiyadashpanels.api.InstrumentDataSources;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.minecraft.server.level.ServerLevel;
import edn.lakeopossmc.drivebysable.cable.CableNetworkManager;
import com.shanhaii.omiyadashpanels.telemetry.drive.FloatCableNetwork;

@Mod(ReverserAddon.MOD_ID)
public class ReverserAddon {
    public static final String MOD_ID = "reverser_addon";

    public ReverserAddon(IEventBus modEventBus, net.neoforged.fml.ModContainer container) {
        container.registerConfig(net.neoforged.fml.config.ModConfig.Type.SERVER, com.shanhaii.omiyadashpanels.cab.CabConfig.SPEC);
        container.registerConfig(net.neoforged.fml.config.ModConfig.Type.CLIENT, com.shanhaii.omiyadashpanels.crew.client.PassengerConfig.SPEC);
        com.shanhaii.omiyadashpanels.pantograph.PantographPositionRegistration.register(modEventBus);
        NeoForge.EVENT_BUS.addListener(com.shanhaii.omiyadashpanels.pantograph.PantographPositionRegistration::interact);
        com.shanhaii.omiyadashpanels.instrument.Workshop.register(modEventBus);
        modEventBus.addListener(com.shanhaii.omiyadashpanels.crew.CrewFrame::register);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStoppedEvent e) ->
                com.shanhaii.omiyadashpanels.crew.CrewService.clear());
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.level.LevelEvent.Unload event) -> {
            if (event.getLevel() instanceof ServerLevel level)
                com.shanhaii.omiyadashpanels.crew.CrewService.unload(level);
        });
        ReverserBlocks.register(modEventBus);
        ReverserBlockEntities.register(modEventBus);
        ReverserEntityTypes.register(modEventBus);
        ReverserItems.register(modEventBus);
        ReverserModules.register(modEventBus);
        ReverserCreativeTabs.register(modEventBus);
        ReverserSounds.register(modEventBus);
        InstrumentDataSources.registerBuiltInSources();
        modEventBus.addListener(com.shanhaii.omiyadashpanels.operations.OperationalChunkTickets::register);
        modEventBus.addListener((net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent event) -> event.enqueueWork(() -> {
            if (net.neoforged.fml.ModList.get().isLoaded("sable_schematic_api"))
                com.shanhaii.dashpanels.reverser.compat.photomancy.PanelBlueprintCompat.register();
        }));
        modEventBus.addListener(com.shanhaii.omiyadashpanels.controls.ControlPackets::register);
        modEventBus.addListener(com.shanhaii.omiyadashpanels.cab.CabPackets::register);
        modEventBus.addListener(com.shanhaii.omiyadashpanels.operations.MarkerPackets::register);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent e)->{
            if(e.getEntity() instanceof net.minecraft.server.level.ServerPlayer p)com.shanhaii.omiyadashpanels.operations.MarkerPackets.send(p);
        });
        modEventBus.addListener(com.shanhaii.dashpanels.reverser.content.PanelTransformPackets::register);
        modEventBus.addListener(com.shanhaii.dashpanels.reverser.content.CableLengthPacket::register);
        modEventBus.addListener(cn.wanggong.railbrakes.menu.BpConnectorPositionPacket::register);
        modEventBus.addListener(cn.wanggong.railbrakes.menu.BpConnectorUsePacket::register);
        modEventBus.addListener(com.shanhaii.omiyadashpanels.trainpack.VehiclePackPackets::register);
        NeoForge.EVENT_BUS.addListener(com.shanhaii.omiyadashpanels.trainpack.VehiclePackPolicy::commands);
        NeoForge.EVENT_BUS.addListener(com.shanhaii.omiyadashpanels.trainpack.VehiclePackExport::tick);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStoppedEvent event) -> com.shanhaii.omiyadashpanels.trainpack.VehiclePackPackets.clear());
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) -> com.shanhaii.omiyadashpanels.trainpack.VehiclePackPackets.logout(event.getEntity().getUUID()));
        modEventBus.addListener(com.shanhaii.dashpanels.reverser.content.PanelNamePackets::register);
        NeoForge.EVENT_BUS.addListener(com.shanhaii.omiyadashpanels.cab.SeatBindingCableItem::interact);
        modEventBus.addListener(com.shanhaii.dashpanels.reverser.content.TrainControlPackets::register);
        modEventBus.addListener(com.shanhaii.dashpanels.reverser.content.CabAtsAudio::register);
        modEventBus.addListener(com.shanhaii.dashpanels.reverser.content.TrainDynamicsPackets::register);
        modEventBus.addListener(com.shanhaii.dashpanels.reverser.traction.TractionPackets::register);
        NeoForge.EVENT_BUS.addListener(com.shanhaii.omiyadashpanels.controls.ControlSessions::tick);
        NeoForge.EVENT_BUS.addListener(com.shanhaii.omiyadashpanels.controls.ControlSessions::logout);
        NeoForge.EVENT_BUS.addListener(com.shanhaii.omiyadashpanels.controls.ControlSessions::serverStopped);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStoppedEvent event) ->
                com.shanhaii.dashpanels.reverser.compat.KineticTolerance.clear());
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStoppedEvent event) ->
                com.shanhaii.dashpanels.reverser.content.CouplingPanels.clearServer());
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) -> {
            com.shanhaii.dashpanels.reverser.content.CouplingCableItem.forget(event.getEntity().getUUID());
            com.shanhaii.dashpanels.reverser.content.TrainControlMonitor.forget(event.getEntity().getUUID());
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.level.LevelEvent.Unload event) -> {
            if (event.getLevel() instanceof net.minecraft.world.level.Level level)
                com.shanhaii.dashpanels.reverser.content.CouplingPanels.forgetLevel(level);
            if(event.getLevel() instanceof net.minecraft.world.level.Level unloaded)com.shanhaii.omiyadashpanels.pantograph.PantographOffsets.forget(unloaded);
            if (event.getLevel() instanceof ServerLevel level) {
                com.shanhaii.dashpanels.reverser.compat.KineticTolerance.forget(level);
                com.shanhaii.dashpanels.reverser.compat.SableBrakeRuntime.invalidate(level);
            }
        });
        NeoForge.EVENT_BUS.addListener(ReverserAddon::onLevelTick);
        NeoForge.EVENT_BUS.addListener(com.shanhaii.omiyadashpanels.operations.shadow.RemoteFleet::tick);
        NeoForge.EVENT_BUS.addListener(com.shanhaii.omiyadashpanels.operations.shadow.RemoteFleet::stopping);
        if (Boolean.getBoolean("omiya.local.shadow")) {
            var replay = new com.shanhaii.omiyadashpanels.operations.shadow.ShadowService();
            NeoForge.EVENT_BUS.addListener(replay::register);
            NeoForge.EVENT_BUS.addListener(replay::tick);
        }
        NeoForge.EVENT_BUS.addListener(ReverserAddon::onBlockBreak);
    }

    private static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) {
            com.shanhaii.dashpanels.reverser.compat.KineticTolerance.tick(level);
            cn.wanggong.railbrakes.SimurailCouplerLinkManager.tick(level);
            com.shanhaii.omiyadashpanels.api.TelemetryNetworkSavedData.tick(level);
            com.shanhaii.dashpanels.reverser.content.CouplingNetworkSavedData.tick(level);
            com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess.tick(level);
            com.shanhaii.dashpanels.reverser.compat.SableBrakeRuntime.tick(level);
            com.shanhaii.dashpanels.reverser.content.TrainControlNetwork.tick(level);
            // Continuous telemetry must propagate every server tick; Drive only rebuilds
            // its graph when topology changes, so a graph-flush hook alone is insufficient.
            FloatCableNetwork.tick(level, CableNetworkManager.get(level));
            com.shanhaii.omiyadashpanels.telemetry.FloatInstrumentBridge.flush(level);
        }
    }

    private static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            if (com.shanhaii.omiyadashpanels.api.TelemetryNetworkSavedData.isPendingAssembly(level, event.getPos())) {
                return;
            }
            com.shanhaii.omiyadashpanels.api.TelemetryNetworkSavedData.remove(level, event.getPos());
            com.shanhaii.dashpanels.reverser.content.CouplingNetworkSavedData.disconnectAt(level, event.getPos());
            com.shanhaii.dashpanels.reverser.content.CouplingPlugItem.removeAt(level, event.getPos());
            com.shanhaii.omiyadashpanels.cab.CabBindings.get(level).remove(event.getPos());
        }
    }

    public static ResourceLocation path(String path) {
        return ResourceLocation.tryBuild(MOD_ID, path);
    }
}
