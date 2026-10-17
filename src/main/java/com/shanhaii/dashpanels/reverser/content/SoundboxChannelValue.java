package com.shanhaii.dashpanels.reverser.content;

import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import moth.boxxed.panels.api.module.config.gui.ConfigFrameBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

/**
 * Server-safe sound event setting for one soundbox button.
 *
 * This class deliberately has no client GUI widget fields or nested classes.
 * Soundbox modules are created while handling placement on a dedicated server,
 * where Minecraft's client GUI classes are not available.
 */
public final class SoundboxChannelValue
        extends ModuleConfigValue<String, SoundboxChannelValue> {

    public SoundboxChannelValue(String name, String defaultEventId) {
        super(name, defaultEventId);
    }

    public String eventId() {
        return get();
    }

    @Override
    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("value", eventId());
    }

    @Override
    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.contains("value")) {
            String eventId = tag.getString("value").trim();
            if (!eventId.isEmpty()) {
                this.value = eventId;
            }
        }
    }

    @Override
    public void buildGuiFrame(ConfigFrameBuilder builder) {
        builder.addEditBox(this, value -> value, (value, text) -> {
            String eventId = text.trim();
            if (!eventId.isEmpty()) {
                value.set(eventId);
            }
        }, 154);
    }
}
