package com.shanhaii.omiyadashpanels.api;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

final class RedstoneInstrumentDataSource implements InstrumentDataSource {
    static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("shanhaii_omiya_dashpanels", "redstone");

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public boolean supportsTelemetryCable() {
        return false;
    }

    @Override
    public InstrumentReading read(Level level, InstrumentDataTarget target) {
        BlockPos pos = target.sourcePos();
        if (pos == null || !level.hasChunkAt(pos)) {
            return InstrumentReading.unavailable("signal");
        }
        return InstrumentReading.of(level.getBestNeighborSignal(pos), "signal");
    }
}
