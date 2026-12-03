package com.shanhaii.dashpanels.reverser.content;

import com.shanhaii.dashpanels.reverser.content.client.LampNumberBox;
import com.shanhaii.omiyadashpanels.telemetry.client.MappingRangeFrameWidget;
import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import moth.boxxed.panels.api.module.config.gui.ConfigFrameBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

public final class LampNumberValue extends ModuleConfigValue.DoubleValue {
    public LampNumberValue(String name, double initial, double min, double max) {
        super(name, initial, min, max);
    }

    @Override public void set(Double next) {
        if (next != null && Double.isFinite(next) && next >= min && next <= max)
            super.set(Math.round(next * 1000) / 1000D);
    }

    @Override public void load(CompoundTag tag, HolderLookup.Provider registries) {
        super.load(tag, registries);
        if (!Double.isFinite(value)) value = getDefault();
    }

    @OnlyIn(Dist.CLIENT)
    @Override public void buildGuiFrame(ConfigFrameBuilder builder) {
        MappingRangeFrameWidget.addSliderTo(builder, this, min, max);
        builder.nextRow();
        builder.addWidget(new LampNumberBox(this, min, max));
    }
}
