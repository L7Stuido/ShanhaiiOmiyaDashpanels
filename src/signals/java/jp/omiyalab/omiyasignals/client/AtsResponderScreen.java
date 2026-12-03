package jp.omiyalab.omiyasignals.client;

import jp.omiyalab.omiyasignals.network.AtsResponderEditPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.network.PacketDistributor;

@OnlyIn(Dist.CLIENT)
public final class AtsResponderScreen extends Screen {
    private static final int PANEL_WIDTH = 320;
    private static final int PANEL_HEIGHT = 236;
    private static final int FIELD_WIDTH = PANEL_WIDTH - 40;

    private final BlockPos pos;
    private final String initialTrainName;
    private final String initialDriverName;
    private final String initialTrainNumber;
    private final String initialColor;
    private boolean active;
    private EditBox trainNameBox;
    private EditBox driverNameBox;
    private EditBox trainNumberBox;
    private EditBox colorBox;
    private Button activeButton;

    public AtsResponderScreen(BlockPos pos, String trainName, String driverName, boolean active, String trainNumber, String color) {
        super(Component.translatable("gui.omiyasignals.responder_title"));
        this.pos = pos;
        this.initialTrainName = trainName == null ? "" : trainName;
        this.initialDriverName = driverName == null ? "" : driverName;
        this.initialTrainNumber = trainNumber == null ? "" : trainNumber;
        this.initialColor = color == null ? "" : color;
        this.active = active;
    }

    @Override
    protected void init() {
        int left = (this.width - PANEL_WIDTH) / 2;
        int top = (this.height - PANEL_HEIGHT) / 2;

        this.trainNameBox = field(left + 20, top + 38, "gui.omiyasignals.responder_train_name", this.initialTrainName, 48);
        this.driverNameBox = field(left + 20, top + 78, "gui.omiyasignals.responder_driver_name", this.initialDriverName, 48);
        this.trainNumberBox = field(left + 20, top + 118, "gui.omiyasignals.responder_train_number", this.initialTrainNumber, 4);
        this.colorBox = field(left + 20, top + 158, "gui.omiyasignals.responder_color", this.initialColor, 7);

        this.activeButton = this.addRenderableWidget(
            Button.builder(this.activeLabel(), button -> {
                this.active = !this.active;
                button.setMessage(this.activeLabel());
            }).bounds(left + 20, top + 188, 132, 20).build()
        );
        this.addRenderableWidget(
            Button.builder(Component.translatable("gui.omiyasignals.save"), button -> this.save())
                .bounds(left + 168, top + 188, 132, 20)
                .build()
        );
    }

    private EditBox field(int x, int y, String key, String value, int max) {
        EditBox box = new EditBox(this.font, x, y, FIELD_WIDTH, 20, Component.translatable(key));
        box.setMaxLength(max);
        box.setValue(value);
        box.setHint(Component.translatable(key));
        this.addRenderableWidget(box);
        return box;
    }

    private Component activeLabel() {
        return Component.translatable(this.active
            ? "gui.omiyasignals.responder_active_on"
            : "gui.omiyasignals.responder_active_off");
    }

    private void save() {
        if (this.trainNameBox == null || this.driverNameBox == null || this.trainNumberBox == null || this.colorBox == null) {
            return;
        }
        PacketDistributor.sendToServer(new AtsResponderEditPayload(
            this.pos,
            this.trainNameBox.getValue(),
            this.driverNameBox.getValue(),
            this.active,
            this.trainNumberBox.getValue(),
            this.colorBox.getValue()
        ));
        this.onClose();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 257 || keyCode == 335) {
            this.save();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void renderBackground(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(guiGraphics, mouseX, mouseY, partialTick);
        int left = (this.width - PANEL_WIDTH) / 2;
        int top = (this.height - PANEL_HEIGHT) / 2;
        guiGraphics.fill(left, top, left + PANEL_WIDTH, top + PANEL_HEIGHT, 0xE6101018);
        guiGraphics.fill(left, top, left + PANEL_WIDTH, top + 2, 0xFF4A90E2);
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.render(guiGraphics, mouseX, mouseY, partialTick);
        int left = (this.width - PANEL_WIDTH) / 2;
        int top = (this.height - PANEL_HEIGHT) / 2;
        guiGraphics.drawCenteredString(this.font, this.title, this.width / 2, top + 10, 0xFFFFFFFF);
        label(guiGraphics, "gui.omiyasignals.responder_train_name", left + 20, top + 28);
        label(guiGraphics, "gui.omiyasignals.responder_driver_name", left + 20, top + 68);
        label(guiGraphics, "gui.omiyasignals.responder_train_number", left + 20, top + 108);
        label(guiGraphics, "gui.omiyasignals.responder_color", left + 20, top + 148);
        if (this.activeButton != null) {
            this.activeButton.setMessage(this.activeLabel());
        }
    }

    private void label(GuiGraphics guiGraphics, String key, int x, int y) {
        guiGraphics.drawString(this.font, Component.translatable(key), x, y, 0xFFE0E0E0, false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
