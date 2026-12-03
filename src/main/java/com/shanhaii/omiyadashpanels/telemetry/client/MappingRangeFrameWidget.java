package com.shanhaii.omiyadashpanels.telemetry.client;

import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import moth.boxxed.panels.api.module.config.gui.ConfigFrameBuilder;
import moth.boxxed.panels.api.module.config.gui.widgets.ConfigFrameWidget;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.math.BigDecimal;
import java.math.RoundingMode;

@OnlyIn(Dist.CLIENT)
public final class MappingRangeFrameWidget extends AbstractSliderButton
        implements ConfigFrameWidget<Double, ModuleConfigValue.DoubleValue> {
    private final ModuleConfigValue.DoubleValue configValue;
    private final double minimum;
    private final double span;
    private final ModuleConfigValue.ValueChangedListener<Double> listener;

    private MappingRangeFrameWidget(ModuleConfigValue.DoubleValue configValue, double minimum, double maximum) {
        super(0, 0, 120, 16, Component.empty(), 0);
        if (!Double.isFinite(minimum) || !Double.isFinite(maximum)
                || maximum <= minimum || !Double.isFinite(maximum - minimum)) {
            throw new IllegalArgumentException("Slider bounds must be finite and increasing");
        }
        this.configValue = configValue;
        this.minimum = minimum;
        this.span = maximum - minimum;
        this.listener = (oldValue, newValue) -> synchronizeValue();
        configValue.addChangeListener(listener);
        synchronizeValue();
    }

    public static void addTo(ConfigFrameBuilder builder, ModuleConfigValue.DoubleValue value,
                             double sliderMinimum, double sliderMaximum) {
        builder.addWidget(new MappingRangeFrameWidget(value, sliderMinimum, sliderMaximum));
        builder.nextRow();
        builder.addDoubleBox(value, String::valueOf, (config, text) -> {
            try {
                double parsed = Double.parseDouble(text);
                if (Double.isFinite(parsed)) config.set(parsed);
            } catch (NumberFormatException ignored) {
            }
        }, 120);
    }

    /** Adds only the slider. Used for values where text entry is too error-prone. */
    public static void addSliderTo(ConfigFrameBuilder builder, ModuleConfigValue.DoubleValue value,
                                   double sliderMinimum, double sliderMaximum) {
        builder.addWidget(new MappingRangeFrameWidget(value, sliderMinimum, sliderMaximum));
    }

    private void synchronizeValue() {
        double current = configValue.get();
        this.value = Double.isFinite(current) ? Math.clamp((current - minimum) / span, 0, 1) : 0;
        updateMessage();
    }

    @Override
    public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderWidget(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    protected void updateMessage() {
        double current = configValue.get();
        setMessage(Component.literal(Double.isFinite(current)
                ? BigDecimal.valueOf(current).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
                : String.valueOf(current)));
    }

    @Override
    protected void applyValue() {
        double next = minimum + value * span;
        if (Double.compare(next, configValue.get()) != 0) configValue.set(next);
        synchronizeValue();
    }

    @Override
    public void onRemove() {
        configValue.removeChangeListener(listener);
    }
}
