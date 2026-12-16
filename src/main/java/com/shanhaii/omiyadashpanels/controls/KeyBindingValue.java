package com.shanhaii.omiyadashpanels.controls;

import com.shanhaii.omiyadashpanels.controls.client.KeyBindingFrameWidget;
import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import moth.boxxed.panels.api.module.config.gui.ConfigFrameBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/** A portable GLFW key symbol, with -1 representing an unassigned action. */
public final class KeyBindingValue extends ModuleConfigValue<Integer, KeyBindingValue> {
    public static final int UNBOUND = -1;

    public KeyBindingValue(String action) {
        super("control_key_" + action, UNBOUND);
        withValidator(key -> key != null && (key == UNBOUND || isValidKey(key)));
    }

    public int effective(moth.boxxed.panels.api.module.Module module, String action) {
        if (get() == UNBOUND && module instanceof com.shanhaii.dashpanels.reverser.content.TrainControlModule desk)
            return desk.audio.defaultKey(action);
        return get();
    }

    public static boolean isValidKey(int key) {
        return key == 32 || key == 39 || key >= 44 && key <= 57
                || key == 59 || key == 61 || key >= 65 && key <= 93 || key == 96
                || key >= 161 && key <= 162 || key >= 256 && key <= 269
                || key >= 280 && key <= 284 || key >= 290 && key <= 314
                || key >= 320 && key <= 336 || key >= 340 && key <= 348;
    }

    @Override
    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("value", this.value);
    }

    @Override
    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        if (!tag.contains("value", Tag.TAG_INT)) {
            this.value = UNBOUND;
            return;
        }
        int key = tag.getInt("value");
        this.value = isValidKey(key) ? key : UNBOUND;
    }

    @OnlyIn(Dist.CLIENT)
    @Override
    public void buildGuiFrame(ConfigFrameBuilder builder) {
        builder.addWidget(new KeyBindingFrameWidget(this));
    }
}
