package com.shanhaii.omiyadashpanels.controls.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.omiyadashpanels.controls.KeyBindingValue;
import moth.boxxed.panels.api.module.config.gui.ModuleConfigScreen;
import moth.boxxed.panels.api.module.config.gui.widgets.ConfigFrameWidget;
import moth.boxxed.panels.util.GuiUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = ReverserAddon.MOD_ID, value = Dist.CLIENT)
public final class KeyBindingFrameWidget extends AbstractWidget
        implements ConfigFrameWidget<Integer, KeyBindingValue> {
    private static KeyBindingFrameWidget capturing;
    private final KeyBindingValue configValue;
    private Screen owner;

    public KeyBindingFrameWidget(KeyBindingValue value) {
        super(0, 0, 108, 16, value.getName());
        this.configValue = value;
    }

    @Override
    public void onClick(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return;
        }
        capturing = this;
        owner = Minecraft.getInstance().screen;
    }

    @Override
    public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        GuiUtil.blitNineSlice(graphics, ModuleConfigScreen.CONFIG_SHEET,
                getX(), getY(), getWidth(), getHeight(),
                7, 7, 96, 64, 256, 256, 3, 3, 3, 3);
        Component label = capturing == this
                ? Component.translatable("controls.reverser_addon.listening")
                : configValue.get() == KeyBindingValue.UNBOUND
                ? Component.translatable("controls.reverser_addon.unbound")
                : InputConstants.Type.KEYSYM.getOrCreate(configValue.get()).getDisplayName();
        graphics.drawScrollingString(Minecraft.getInstance().font, label,
                getX() + 3, getX() + getWidth() - 3, getY() + 4,
                capturing == this ? 0xFFFFA0 : 0xEFFFFF);
        if (isMouseOver(mouseX, mouseY)) {
            graphics.fill(getX(), getY(), getX() + width, getY() + height, 0x30FFFFFF);
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
    }

    @Override
    public void onRemove() {
        if (capturing == this) {
            capturing = null;
        }
    }

    @SubscribeEvent
    public static void keyPressed(ScreenEvent.KeyPressed.Pre event) {
        KeyBindingFrameWidget widget = capturing;
        if (widget == null || widget.owner != event.getScreen()) {
            return;
        }
        int key = event.getKeyCode();
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            capturing = null;
        } else if (key == GLFW.GLFW_KEY_DELETE || key == GLFW.GLFW_KEY_BACKSPACE) {
            widget.configValue.set(KeyBindingValue.UNBOUND);
            capturing = null;
        } else if (KeyBindingValue.isValidKey(key)) {
            widget.configValue.set(key);
            capturing = null;
        }
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void screenClosing(ScreenEvent.Closing event) {
        if (capturing != null && capturing.owner == event.getScreen()) {
            capturing = null;
        }
    }
}
