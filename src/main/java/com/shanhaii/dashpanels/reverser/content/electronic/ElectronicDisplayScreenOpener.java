package com.shanhaii.dashpanels.reverser.content.electronic;

import com.shanhaii.dashpanels.reverser.content.ElectronicDisplayModule;
import dev.ryanhcode.sable.api.sublevel.ClientSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;

public final class ElectronicDisplayScreenOpener {
    private ElectronicDisplayScreenOpener() {
    }

    public static void open(ElectronicDisplayModule module, BlockPos pos) {
        ElectronicDisplayModule current = findCurrentPlotModule(module, pos);
        Minecraft.getInstance().tell(() -> Minecraft.getInstance().setScreen(
                new ElectronicDisplayScreen(current == null ? module : current, pos)));
    }

    private static ElectronicDisplayModule findCurrentPlotModule(ElectronicDisplayModule fallback, BlockPos pos) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || pos == null) {
            return fallback;
        }
        try {
            ClientSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                return fallback;
            }
            ChunkPos globalChunk = new ChunkPos(pos);
            LevelPlot plot = container.getPlot(globalChunk);
            if (plot == null) {
                return fallback;
            }
            ChunkPos localChunk = plot.toLocal(globalChunk);
            LevelChunk chunk = plot.getChunk(localChunk);
            BlockEntity entity = chunk == null ? null : chunk.getBlockEntity(pos);
            if (entity instanceof AbstractPanelBlockEntity panel) {
                var current = panel.getModule(fallback.getName());
                if (current instanceof ElectronicDisplayModule display) {
                    return display;
                }
            }
        } catch (RuntimeException ignored) {
            // Keep the already selected client module if a Plot is rebuilding.
        }
        return fallback;
    }
}
