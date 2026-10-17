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

    public ReverserAddon(IEventBus modEventBus) {
        ReverserBlocks.register(modEventBus);
        ReverserBlockEntities.register(modEventBus);
        ReverserEntityTypes.register(modEventBus);
        ReverserItems.register(modEventBus);
        ReverserModules.register(modEventBus);
        ReverserCreativeTabs.register(modEventBus);
        ReverserSounds.register(modEventBus);
        InstrumentDataSources.registerBuiltInSources();
        modEventBus.addListener(com.shanhaii.omiyadashpanels.controls.ControlPackets::register);
        NeoForge.EVENT_BUS.addListener(com.shanhaii.omiyadashpanels.controls.ControlSessions::tick);
        NeoForge.EVENT_BUS.addListener(com.shanhaii.omiyadashpanels.controls.ControlSessions::logout);
        NeoForge.EVENT_BUS.addListener(com.shanhaii.omiyadashpanels.controls.ControlSessions::serverStopped);
        NeoForge.EVENT_BUS.addListener(ReverserAddon::onLevelTick);
        NeoForge.EVENT_BUS.addListener(ReverserAddon::onBlockBreak);
    }

    private static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) {
            com.shanhaii.omiyadashpanels.api.TelemetryNetworkSavedData.tick(level);
            com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess.tick(level);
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
        }
    }

    public static ResourceLocation path(String path) {
        return ResourceLocation.tryBuild(MOD_ID, path);
    }
}
