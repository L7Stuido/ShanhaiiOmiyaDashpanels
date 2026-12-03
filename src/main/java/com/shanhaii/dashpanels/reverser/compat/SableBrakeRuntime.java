package com.shanhaii.dashpanels.reverser.compat;

import cn.wanggong.railbrakes.*;
import cn.wanggong.railbrakes.blockentity.*;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelCableBridge;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import java.util.*;

/** Reconcile committed plot entities independently of Photomancy's BE onLoad/ticker timing.
 * Never creates connections or changes commands. No chunk loading and no saved runtime state. */
public final class SableBrakeRuntime {
    private record Entry(ServerSubLevel body, BlockEntity entity) {}
    private record Snapshot(long time, List<Entry> entries) {}
    private static final Map<ServerLevel,Snapshot> CACHE=new IdentityHashMap<>();
    private SableBrakeRuntime() {}
    public static void invalidate(ServerLevel level){CACHE.remove(level);}
    public static void tick(ServerLevel level){
        var container=SubLevelContainer.getContainer(level);
        if(container==null)return;
        // Physical-body removal does not always pass through Minecraft's
        // Block#onRemove callback. Reconcile registered endpoints before the
        // pressure graph is sampled so stale hose links cannot keep rendering
        // or feed a deleted body.
        PneumaticLinkManager.reconcile(level);
        long now=level.getGameTime();var snapshot=CACHE.get(level);
        if(snapshot==null||now<snapshot.time||now-snapshot.time>=20){
            var entries=new ArrayList<Entry>();
            for(var sub:container.getAllSubLevels())if(sub instanceof ServerSubLevel body)
                for(var holder:body.getPlot().getLoadedChunks())for(var be:holder.getChunk().getBlockEntities().values())
                    if(be instanceof PneumaticEndpointBlockEntity||be instanceof AbstractPanelBlockEntity)entries.add(new Entry(body,be));
            snapshot=new Snapshot(now,List.copyOf(entries));CACHE.put(level,snapshot);
        }
        var current=new ArrayList<BlockEntity>();
        for(var entry:snapshot.entries){
            var be=entry.entity;
            if(be.isRemoved()||container.getSubLevel(entry.body.getUniqueId())!=entry.body
                    ||SableDashpanelsAccess.findServerSubLevelBlockEntity(level,be.getBlockPos())!=be)continue;
            current.add(be);
            if(be instanceof PneumaticEndpointBlockEntity endpoint)PneumaticLinkManager.registerEndpoint(endpoint);
            if(be instanceof AirBrakeBlockEntity air)AirBrakeNetwork.register(air);
            if(be instanceof AirControlBlockEntity control)AirControlNetwork.register(control);
            if(be instanceof AbstractPanelBlockEntity panel)DashPanelCableBridge.tick(level,be.getBlockPos(),panel);
        }
        // Source publishing precedes SG/CP/SV sampling. Pressure integration is guarded
        // by AirBrakeNetwork, so its normal BE/physics tick and this fallback cannot double it.
        for(var be:current)if(be instanceof AirControlBlockEntity control)
            AirControlBlockEntity.tick(level,be.getBlockPos(),be.getBlockState(),control);
        AirBrakeNetwork.tick(level);
    }
}
