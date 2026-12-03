package cn.wanggong.railbrakes.client;

import cn.wanggong.railbrakes.menu.EotDetectorMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

public final class EotDetectorScreen extends AbstractContainerScreen<EotDetectorMenu> {
    private static final int WIDTH = 220;
    private static final int HEIGHT = 152;

    public EotDetectorScreen(final EotDetectorMenu menu, final Inventory inventory, final Component title) {
        super(menu, inventory, title);
        imageWidth = WIDTH;
        imageHeight = HEIGHT;
    }

    @Override
    protected void init() {
        super.init();
        final int left = leftPos;
        final int row = topPos + 28;
        for (int axis = 0; axis < 5; axis++) {
            final int index = axis;
            final int y = row + axis * 20;
            addRenderableWidget(Button.builder(Component.literal("-"), button -> click(index * 2))
                    .bounds(left + 138, y, 20, 18).build());
            addRenderableWidget(Button.builder(Component.literal("+"), button -> click(index * 2 + 1))
                    .bounds(left + 192, y, 20, 18).build());
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.railbrakes.eot_detector.reset"),
                        button -> click(EotDetectorMenu.RESET_BUTTON))
                .bounds(left + 138, topPos + 129, 74, 18).build());
    }

    private void click(final int id) {
        if (minecraft != null && minecraft.gameMode != null && menu.getCarried().isEmpty()) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    @Override
    protected void renderBg(final GuiGraphics graphics, final float partialTick, final int mouseX, final int mouseY) {
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xff202328);
        graphics.fill(leftPos + 6, topPos + 20, leftPos + imageWidth - 6, topPos + 124, 0xff30343b);
    }

    @Override
    protected void renderLabels(final GuiGraphics graphics, final int mouseX, final int mouseY) {
        graphics.drawString(font, title, 8, 7, 0xffffff, false);
        final String[] labels = {"X", "Y", "Z", "Yaw", "Pitch"};
        for (int axis = 0; axis < 5; axis++) {
            final String text = axis < 3
                    ? "%s: %+.4f (1/64)".formatted(labels[axis], menu.value(axis) / 64.0)
                    : "%s: %+d deg".formatted(labels[axis], menu.value(axis));
            graphics.drawString(font, Component.literal(text), 12, 33 + axis * 20, 0xffe6e6e6, false);
        }
    }

    @Override
    public void render(final GuiGraphics graphics, final int mouseX, final int mouseY, final float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }
}
