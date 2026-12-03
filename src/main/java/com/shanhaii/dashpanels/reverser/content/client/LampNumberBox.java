package com.shanhaii.dashpanels.reverser.content.client;

import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import moth.boxxed.panels.api.module.config.gui.widgets.ConfigFrameWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/** Keep partial decimal input intact while publishing each complete, valid value to the preview. */
public final class LampNumberBox extends EditBox implements ConfigFrameWidget<Double, ModuleConfigValue.DoubleValue> {
    private final ModuleConfigValue.DoubleValue config;
    private final ModuleConfigValue.ValueChangedListener<Double> listener;
    private boolean typing;

    public LampNumberBox(ModuleConfigValue.DoubleValue config, double min, double max) {
        super(Minecraft.getInstance().font, 120, 16, config.getName());
        this.config = config;
        setValue(String.valueOf(config.get()));
        setFilter(text -> text.matches("[0-9]*(\\.[0-9]{0,3})?"));
        setResponder(text -> {
            if (text.isEmpty() || text.equals(".")) return;
            double number = Double.parseDouble(text);
            if (number >= min && number <= max && number != config.get()) {
                typing = true;
                try { config.set(number); } finally { typing = false; }
            }
        });
        listener = (oldValue, newValue) -> { if (!typing) setValue(String.valueOf(newValue)); };
        config.addChangeListener(listener);
    }

    @Override public void setFocused(boolean focused) {
        super.setFocused(focused);
        if (!focused && config != null) setValue(String.valueOf(config.get()));
    }

    @Override public void onRemove() { config.removeChangeListener(listener); }
}
