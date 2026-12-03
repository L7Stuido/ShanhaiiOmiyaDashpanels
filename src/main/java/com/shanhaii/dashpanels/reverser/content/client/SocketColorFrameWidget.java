package com.shanhaii.dashpanels.reverser.content.client;

import com.shanhaii.dashpanels.reverser.content.SocketColorValue;
import moth.boxxed.panels.api.module.config.gui.ModuleConfigScreen;
import moth.boxxed.panels.api.module.config.gui.widgets.ConfigFrameWidget;
import moth.boxxed.panels.util.GuiUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;

/** Native Dashpanels wrench selector for the sixteen socket-cover dye colors. */
public final class SocketColorFrameWidget extends Button
        implements ConfigFrameWidget<Integer, SocketColorValue> {
    private final SocketColorValue value;

    public SocketColorFrameWidget(SocketColorValue value) {
        super(0, 0, 86, 16, value.label(), button -> value.toggle(), DEFAULT_NARRATION);
        this.value = value;
    }

    public static int socketRgb(net.minecraft.world.item.DyeColor color) {
        return switch (color) {
            case YELLOW -> 0xFFF4CE;
            case ORANGE -> 0xFAB34C;
            case GREEN -> 0x497D17;
            case LIGHT_GRAY -> 0xC2C2C2;
            default -> color.getTextColor();
        };
    }

    @Override
    public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        setMessage(value.label());
        GuiUtil.blitNineSlice(graphics, ModuleConfigScreen.CONFIG_SHEET,
                getX(), getY(), getWidth(), getHeight(),
                7, 7, 96, 64, 256, 256, 3, 3, 3, 3);
        graphics.fill(getX() + 4, getY() + 3, getX() + 14, getY() + 13, 0xFF252525);
        graphics.fill(getX() + 5, getY() + 4, getX() + 13, getY() + 12,
                0xFF000000 | socketRgb(value.color()));
        graphics.drawScrollingString(Minecraft.getInstance().font, getMessage(),
                getX() + 18, getX() + getWidth() - 4, getY() + 4, 0xEFFFFF);
        if (isHoveredOrFocused()) {
            graphics.fill(getX(), getY(), getX() + width, getY() + height, 0x30FFFFFF);
        }
    }
}
