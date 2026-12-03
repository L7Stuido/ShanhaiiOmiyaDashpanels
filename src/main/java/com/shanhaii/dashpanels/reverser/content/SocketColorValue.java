package com.shanhaii.dashpanels.reverser.content;

import com.shanhaii.dashpanels.reverser.content.client.SocketColorFrameWidget;
import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import moth.boxxed.panels.api.module.config.gui.ConfigFrameBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.DyeColor;
import net.neoforged.api.distmarker.*;

public final class SocketColorValue extends ModuleConfigValue<Integer, SocketColorValue> {
    public SocketColorValue() { super("socket_cover_color", DyeColor.RED.getId()); }
    public DyeColor color() { return DyeColor.byId(get()); }
    public Component label() { return Component.translatable("color.minecraft." + color().getName()); }
    public void toggle() { set((get() + 1) % 16); }
    @Override public void save(CompoundTag tag, HolderLookup.Provider registries) { tag.putInt("value", get()); }
    @Override public void load(CompoundTag tag, HolderLookup.Provider registries) {
        value = tag.contains("value", net.minecraft.nbt.Tag.TAG_INT) ? Math.clamp(tag.getInt("value"), 0, 15) : DyeColor.RED.getId();
    }
    @OnlyIn(Dist.CLIENT)
    @Override public void buildGuiFrame(ConfigFrameBuilder builder) { builder.addWidget(new SocketColorFrameWidget(this)); }
}
