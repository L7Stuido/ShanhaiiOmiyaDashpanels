package com.shanhaii.dashpanels.reverser.content.client;

import com.shanhaii.dashpanels.reverser.content.PanelNameAccess;
import com.shanhaii.dashpanels.reverser.content.PanelNamePackets;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Small editor opened by a DashPanels wrench on the panel body. */
public final class PanelNameScreen extends Screen {
    private final AbstractPanelBlockEntity panel;
    private final String expected;
    private EditBox name;
    private int left, top;

    public PanelNameScreen(AbstractPanelBlockEntity panel) {
        super(Component.translatable("screen.reverser_addon.panel_name.title"));
        this.panel = panel;
        this.expected = panel instanceof PanelNameAccess access ? access.panelName() : "";
    }

    @Override protected void init() {
        int width = 260, height = 104;
        left = (this.width - width) / 2;
        top = (this.height - height) / 2;
        name = addRenderableWidget(new EditBox(font, left + 10, top + 30, width - 20, 20,
                Component.translatable("screen.reverser_addon.panel_name.field")));
        name.setMaxLength(128);
        name.setValue(expected);
        name.setHint(Component.translatable("screen.reverser_addon.panel_name.hint"));
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> save())
                .bounds(left + width - 82, top + 72, 72, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), button -> onClose())
                .bounds(left + 10, top + 72, 72, 20).build());
        setInitialFocus(name);
    }

    private void save() {
        if (panel.isRemoved()) return;
        String value = name.getValue().strip();
        PacketDistributor.sendToServer(new PanelNamePackets.Update(panel.getBlockPos(), expected, value));
        minecraft.setScreen(null);
    }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) { }
    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xB012171C);
        graphics.fill(left, top, left + 260, top + 104, 0xFF20272D);
        graphics.renderOutline(left, top, 260, 104, 0xFFB8C7D1);
        graphics.drawCenteredString(font, title, left + 130, top + 10, 0xFFFFFF);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override public boolean isPauseScreen() { return false; }
}
