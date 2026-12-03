package cn.wanggong.railbrakes.client;

import cn.wanggong.railbrakes.blockentity.WhistleBlockEntity;
import cn.wanggong.railbrakes.menu.WhistlePitchMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

public final class WhistlePitchScreen extends AbstractContainerScreen<WhistlePitchMenu> {
    private static final int WIDTH = 200;
    private static final int HEIGHT = 88;

    public WhistlePitchScreen(final WhistlePitchMenu menu, final Inventory inventory, final Component title) {
        super(menu, inventory, title);
        imageWidth = WIDTH;
        imageHeight = HEIGHT;
    }

    @Override
    protected void init() {
        super.init();
        addRenderableWidget(Button.builder(Component.literal("-"), button -> click(WhistlePitchMenu.DOWN))
                .bounds(leftPos + 20, topPos + 48, 28, 20).build());
        addRenderableWidget(Button.builder(Component.literal("+"), button -> click(WhistlePitchMenu.UP))
                .bounds(leftPos + 152, topPos + 48, 28, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.railbrakes.whistle_pitch.reset"),
                        button -> click(WhistlePitchMenu.RESET))
                .bounds(leftPos + 62, topPos + 48, 76, 20).build());
    }

    private void click(final int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    @Override
    protected void renderBg(final GuiGraphics graphics, final float partialTick, final int mouseX, final int mouseY) {
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xff202328);
        graphics.fill(leftPos + 6, topPos + 22, leftPos + imageWidth - 6, topPos + 42, 0xff30343b);
    }

    @Override
    protected void renderLabels(final GuiGraphics graphics, final int mouseX, final int mouseY) {
        graphics.drawString(font, title, 8, 7, 0xffffff, false);
        graphics.drawString(font, Component.translatable("gui.railbrakes.whistle_pitch.octave",
                        menu.octaveOffset(), menu.scaleDegree(), menu.noteIndex() + 1,
                        WhistleBlockEntity.NOTE_COUNT),
                12, 28, 0xffe6e6e6, false);
    }

    @Override
    public void render(final GuiGraphics graphics, final int mouseX, final int mouseY, final float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }
}
