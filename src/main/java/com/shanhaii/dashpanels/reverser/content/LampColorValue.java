package com.shanhaii.dashpanels.reverser.content;

import com.shanhaii.dashpanels.reverser.content.client.LampColorSwatch;
import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import moth.boxxed.panels.api.module.config.gui.ConfigFrameBuilder;
import moth.boxxed.panels.content.modules.IndicatorBulbModule;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.DyeColor;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

public final class LampColorValue extends ModuleConfigValue<DyeColor, LampColorValue> {
    private final IndicatorBulbModule bulb;

    public LampColorValue(DyeColor initial) {
        this(initial, null);
    }

    public LampColorValue(DyeColor initial, IndicatorBulbModule bulb) {
        super("light_color", initial);
        this.bulb = bulb;
    }

    // The stock bulb also exposes this field to dyes and ComputerCraft.
    @Override public DyeColor get() { return bulb == null ? value : bulb.color; }

    private void assign(DyeColor color) {
        value = color;
        if (bulb != null) bulb.color = color;
    }

    @Override public void set(DyeColor color) {
        if (!validator.test(color)) return;
        DyeColor previous = get();
        assign(color);
        broadcastChange(previous);
    }

    @Override public void save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("value", get().getId());
    }

    @Override public void load(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.contains("value", Tag.TAG_INT)) {
            int id = tag.getInt("value");
            if (id >= 0 && id < 16) assign(DyeColor.byId(id));
        }
    }

    @OnlyIn(Dist.CLIENT)
    @Override public void buildGuiFrame(ConfigFrameBuilder builder) {
        for (DyeColor color : DyeColor.values()) {
            if (color.getId() > 0 && color.getId() % 4 == 0) builder.nextRow();
            builder.addWidget(new LampColorSwatch(this, color));
        }
    }
}
