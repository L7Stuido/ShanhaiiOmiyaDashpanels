package com.shanhaii.dashpanels.reverser.content.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.content.electronic.ElectronicDisplayScreen;
import moth.boxxed.panels.api.module.config.gui.ModuleConfigScreen;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
import java.util.Set;

@EventBusSubscriber(modid = ReverserAddon.MOD_ID, value = Dist.CLIENT)
public final class InstrumentEditorMovement {
    private static Screen observing;
    private static final Set<InputConstants.Key> held = new HashSet<>();

    private static boolean overWorld(Screen screen, double x, double y) {
        if (screen instanceof com.shanhaii.omiyadashpanels.crew.client.CrewScreen crew)
            return crew.overWorld(x, y);
        return (screen instanceof ModuleConfigScreen || screen instanceof PanelTransformScreen
                || screen instanceof ElectronicDisplayScreen)
                && screen instanceof ModuleTransformGizmo.Editor editor && !editor.sorr$gizmoOverGui(x, y);
    }

    private static void stop() {
        observing = null;
        held.clear();
        var mc = Minecraft.getInstance();
        mc.mouseHandler.setIgnoreFirstMove();
        // GLFW restores the cursor to its pre-capture position when leaving disabled mode.
        GLFW.glfwSetInputMode(mc.getWindow().getWindow(), GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void press(ScreenEvent.MouseButtonPressed.Pre event) {
        if (observing != null) {
            held.add(InputConstants.Type.MOUSE.getOrCreate(event.getButton()));
            event.setCanceled(true);
            return;
        }
        var mc = Minecraft.getInstance();
        if (event.getButton() != GLFW.GLFW_MOUSE_BUTTON_RIGHT || mc.player == null || !mc.isWindowActive()
                || !overWorld(event.getScreen(), event.getMouseX(), event.getMouseY())
                || GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS) return;
        observing = event.getScreen();
        mc.mouseHandler.setIgnoreFirstMove();
        GLFW.glfwSetInputMode(mc.getWindow().getWindow(), GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_DISABLED);
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void release(ScreenEvent.MouseButtonReleased.Pre event) {
        if (event.getScreen() != observing) return;
        if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) stop();
        else held.remove(InputConstants.Type.MOUSE.getOrCreate(event.getButton()));
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void keyPressed(ScreenEvent.KeyPressed.Pre event) {
        if (event.getScreen() != observing || event.getKeyCode() == GLFW.GLFW_KEY_ESCAPE) return;
        held.add(InputConstants.getKey(event.getKeyCode(), event.getScanCode()));
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void keyReleased(ScreenEvent.KeyReleased.Pre event) {
        if (event.getScreen() != observing) return;
        held.remove(InputConstants.getKey(event.getKeyCode(), event.getScanCode()));
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void characterTyped(ScreenEvent.CharacterTyped.Pre event) {
        if (event.getScreen() == observing) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void drag(ScreenEvent.MouseDragged.Pre event) {
        if (event.getScreen() == observing) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void scroll(ScreenEvent.MouseScrolled.Pre event) {
        if (event.getScreen() == observing) event.setCanceled(true);
    }

    private static boolean down(KeyMapping binding) {
        return held.contains(binding.getKey()) && binding.getKeyModifier().isActive(null);
    }

    @SubscribeEvent
    public static void move(MovementInputUpdateEvent event) {
        var mc = Minecraft.getInstance();
        if (observing == null || observing != mc.screen || !mc.isWindowActive() || event.getEntity() != mc.player) return;
        var options = mc.options;
        var input = event.getInput();
        input.up = down(options.keyUp);
        input.down = down(options.keyDown);
        input.left = down(options.keyLeft);
        input.right = down(options.keyRight);
        input.jumping = down(options.keyJump);
        input.shiftKeyDown = down(options.keyShift);
        float speed = mc.player.isMovingSlowly() ? (float)mc.player.getAttributeValue(Attributes.SNEAKING_SPEED) : 1F;
        input.forwardImpulse = Boolean.compare(input.up, input.down) * speed;
        input.leftImpulse = Boolean.compare(input.left, input.right) * speed;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Pre event) {
        var mc = Minecraft.getInstance();
        if (observing != null && (mc.screen != observing || !mc.isWindowActive() || mc.getOverlay() != null || mc.player == null)) stop();
    }

    @SubscribeEvent
    public static void closing(ScreenEvent.Closing event) {
        if (observing == event.getScreen()) stop();
    }

    /** Use the vanilla mouse-look pipeline with the editor still open, including raw input and sensitivity. */
    public static boolean looking() {
        return observing != null && observing == Minecraft.getInstance().screen;
    }

    @SubscribeEvent
    public static void hint(ScreenEvent.Render.Post event) {
        if (event.getScreen() instanceof com.shanhaii.omiyadashpanels.crew.client.CrewScreen) return;
        if (!looking() && !overWorld(event.getScreen(), event.getMouseX(), event.getMouseY())) return;
        var message = Component.translatable(looking() ? "screen.reverser_addon.observe_end" : "screen.reverser_addon.observe");
        event.getGuiGraphics().drawCenteredString(Minecraft.getInstance().font, message,
                event.getScreen().width / 2, event.getScreen().height - 12, 0xffffffff);
    }
}
