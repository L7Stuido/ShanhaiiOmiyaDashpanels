package com.shanhaii.dashpanels.reverser.content;

import com.shanhaii.dashpanels.reverser.content.client.ShellColorFrameWidget;
import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import moth.boxxed.panels.api.module.config.gui.ConfigFrameBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/** Per-module appearance stored by Dashpanels alongside its other configuration. */
public final class ShellColorValue extends ModuleConfigValue<Boolean, ShellColorValue> {
    public ShellColorValue() {
        super("shell_color", false);
    }

    public Component label() {
        return Component.translatable("shell_color.reverser_addon." + (get() ? "black" : "green"));
    }

    public void toggle() {
        set(!get());
    }

    @Override
    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("value", get() ? "black" : "green");
    }

    @Override
    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        // Missing, malformed and future unknown names use the original green shell.
        this.value = "black".equals(tag.getString("value"));
    }

    @OnlyIn(Dist.CLIENT)
    @Override
    public void buildGuiFrame(ConfigFrameBuilder builder) {
        builder.addWidget(new ShellColorFrameWidget(this));
    }
}
