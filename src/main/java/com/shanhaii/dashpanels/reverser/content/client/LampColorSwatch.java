package com.shanhaii.dashpanels.reverser.content.client;

import com.shanhaii.dashpanels.reverser.content.LampColorValue;
import moth.boxxed.panels.api.module.config.gui.widgets.ConfigFrameWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.DyeColor;

public final class LampColorSwatch extends Button implements ConfigFrameWidget<DyeColor, LampColorValue> {
    private final LampColorValue setting;
    private final DyeColor color;

    public LampColorSwatch(LampColorValue setting, DyeColor color) {
        super(0, 0, 12, 12, Component.translatable("color.minecraft." + color.getName()),
                button -> setting.set(color), DEFAULT_NARRATION);
        this.setting = setting;
        this.color = color;
    }

    @Override public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // DashPanels renders frame widgets directly, bypassing AbstractWidget.render().
        int x = getX(), y = getY();
        boolean hovered = isMouseOver(mouseX, mouseY);
        g.fill(x, y, x + width, y + height, color == setting.get() ? 0xFFFFFFFF : 0xFF322C29);
        g.fill(x + 2, y + 2, x + width - 2, y + height - 2, 0xFF000000 | color.getTextureDiffuseColor());
        if (hovered) g.renderTooltip(Minecraft.getInstance().font, getMessage(), mouseX, mouseY);
    }
}
