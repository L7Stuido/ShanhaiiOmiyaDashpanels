package com.shanhaii.dashpanels.reverser.content.client;

import com.shanhaii.dashpanels.reverser.content.ShellColorValue;
import moth.boxxed.panels.api.module.config.gui.ModuleConfigScreen;
import moth.boxxed.panels.api.module.config.gui.widgets.ConfigFrameWidget;
import moth.boxxed.panels.util.GuiUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;

/** Native-style selector with localized names and a swatch of the actual casing color. */
public final class ShellColorFrameWidget extends Button
        implements ConfigFrameWidget<Boolean, ShellColorValue> {
    private final ShellColorValue value;

    public ShellColorFrameWidget(ShellColorValue value) {
        super(0, 0, 86, 16, value.label(), button -> value.toggle(), DEFAULT_NARRATION);
        this.value = value;
    }

    @Override
    public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        setMessage(value.label());
        GuiUtil.blitNineSlice(graphics, ModuleConfigScreen.CONFIG_SHEET,
                getX(), getY(), getWidth(), getHeight(),
                7, 7, 96, 64, 256, 256, 3, 3, 3, 3);
        graphics.fill(getX() + 4, getY() + 3, getX() + 14, getY() + 13, 0xFF252525);
        graphics.fill(getX() + 5, getY() + 4, getX() + 13, getY() + 12,
                value.get() ? 0xFF4B4B4B : 0xFF96AE9C);
        graphics.drawScrollingString(Minecraft.getInstance().font, getMessage(),
                getX() + 18, getX() + getWidth() - 4, getY() + 4, 0xEFFFFF);
        if (isHoveredOrFocused()) {
            graphics.fill(getX(), getY(), getX() + width, getY() + height, 0x30FFFFFF);
        }
    }
}
