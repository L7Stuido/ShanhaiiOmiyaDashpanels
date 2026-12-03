package cn.wanggong.railbrakes.client;

import cn.wanggong.railbrakes.menu.AirBrakeConfigMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

public final class AirBrakeConfigScreen extends AbstractContainerScreen<AirBrakeConfigMenu> {
    private static final int WIDTH = 290;
    private static final int HEIGHT = 224;
    private final Button[] decreaseButtons = new Button[4];
    private final Button[] increaseButtons = new Button[4];

    public AirBrakeConfigScreen(AirBrakeConfigMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = WIDTH;
        imageHeight = HEIGHT;
    }

    @Override
    protected void init() {
        super.init();
        int[] decreaseActions = {AirBrakeConfigMenu.DECREASE_SPEED, AirBrakeConfigMenu.DECREASE_AUX_SPEED,
                AirBrakeConfigMenu.DECREASE_BP_SPEED, AirBrakeConfigMenu.DECREASE_BC_SPEED};
        int[] increaseActions = {AirBrakeConfigMenu.INCREASE_SPEED, AirBrakeConfigMenu.INCREASE_AUX_SPEED,
                AirBrakeConfigMenu.INCREASE_BP_SPEED, AirBrakeConfigMenu.INCREASE_BC_SPEED};
        for (int index = 0; index < decreaseActions.length; index++) {
            final int action = decreaseActions[index];
            decreaseButtons[index] = addRenderableWidget(Button.builder(Component.literal("−"), button -> click(action))
                    .bounds(leftPos + 238, topPos + 98 + index * 23, 22, 20).build());
            final int increaseAction = increaseActions[index];
            increaseButtons[index] = addRenderableWidget(Button.builder(Component.literal("+"), button -> click(increaseAction))
                    .bounds(leftPos + 263, topPos + 98 + index * 23, 22, 20).build());
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose())
                .bounds(leftPos + 103, topPos + 195, 84, 20).build());
        refreshButtons();
    }

    private void click(int id) {
        if (minecraft != null && minecraft.gameMode != null)
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
    }

    private void refreshButtons() {
        int[] values = {menu.compressorSpeedMultiplier(), menu.auxiliaryChargeSpeedMultiplier(),
                menu.bpChargeSpeedMultiplier(), menu.bcChargeSpeedMultiplier()};
        for (int index = 0; index < values.length; index++) {
            decreaseButtons[index].active = values[index] > 1;
            increaseButtons[index].active = values[index] < 10;
        }
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        refreshButtons();
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xff202328);
        graphics.fill(leftPos + 6, topPos + 22, leftPos + imageWidth - 6, topPos + 88, 0xff30343b);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, 8, 7, 0xffffff, false);
        graphics.drawString(font, Component.translatable("gui.railbrakes.air_brake.mr_pressure", menu.mrPressure()),
                12, 31, 0xffe6e6e6, false);
        graphics.drawString(font, Component.translatable("gui.railbrakes.air_brake.bp_pressure", menu.bpPressure()),
                12, 51, 0xffe6e6e6, false);
        graphics.drawString(font, Component.translatable("gui.railbrakes.air_brake.bc_pressure", menu.bcPressure()),
                12, 71, 0xffe6e6e6, false);
        graphics.drawString(font, Component.translatable("gui.railbrakes.air_brake.compressor_speed",
                        menu.compressorSpeedMultiplier()), 12, 102, 0xffe6e6e6, false);
        graphics.drawString(font, Component.translatable("gui.railbrakes.air_brake.aux_speed",
                        menu.auxiliaryChargeSpeedMultiplier()), 12, 125, 0xffe6e6e6, false);
        graphics.drawString(font, Component.translatable("gui.railbrakes.air_brake.bp_speed",
                        menu.bpChargeSpeedMultiplier()), 12, 148, 0xffe6e6e6, false);
        graphics.drawString(font, Component.translatable("gui.railbrakes.air_brake.bc_speed",
                        menu.bcChargeSpeedMultiplier()), 12, 171, 0xffe6e6e6, false);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
