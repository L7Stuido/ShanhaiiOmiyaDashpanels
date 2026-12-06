package com.shanhaii.omiyadashpanels.trainpack.client;

import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

final class VehiclePackPasswordScreen extends Screen {
    private final UUID packId;
    private EditBox password;
    private Button confirm;

    VehiclePackPasswordScreen(UUID packId) {
        super(Component.literal("输入车包密码"));
        this.packId = packId;
    }

    @Override
    protected void init() {
        int w = Math.min(width - 20, 270);
        int left = (width - w) / 2;
        int y = height / 2;
        password = addRenderableWidget(new EditBox(font, left, y - 8, w, 20, Component.literal("车包密码")) {
            @Override
            protected MutableComponent createNarrationMessage() {
                return Component.literal("车包密码");
            }
        });
        password.setMaxLength(128);
        password.setFormatter((text, offset) -> FormattedCharSequence.forward("*".repeat(text.length()), Style.EMPTY));
        confirm = addRenderableWidget(Button.builder(Component.literal("解锁"), button -> submit())
                .bounds(left, y + 20, w / 3 - 2, 20).build());
        confirm.active = false;
        password.setResponder(value -> confirm.active = !value.isEmpty());
        addRenderableWidget(Button.builder(Component.literal("复制车包编号"), button ->
                minecraft.keyboardHandler.setClipboard(packId.toString())).bounds(left + w / 3, y + 20, w / 3, 20).build());
        addRenderableWidget(Button.builder(Component.literal("取消"), button -> onClose())
                .bounds(left + 2 * w / 3 + 2, y + 20, w - 2 * w / 3 - 2, 20).build());
        setInitialFocus(password);
    }

    private void submit() {
        if (!confirm.active) return;
        char[] value = password.getValue().toCharArray();
        onClose();
        VehiclePackClient.unlock(value);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (password.isFocused() && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            submit();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void onClose() {
        password.setValue("");
        minecraft.popGuiLayer();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, height / 2 - 44, 0xffffff);
        graphics.drawCenteredString(font, packId.toString(), width / 2, height / 2 - 26, 0xcadbd7);
    }
}
