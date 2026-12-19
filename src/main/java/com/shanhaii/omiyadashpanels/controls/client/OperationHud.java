package com.shanhaii.omiyadashpanels.controls.client;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.omiyadashpanels.cab.CabTelemetry;
import com.shanhaii.omiyadashpanels.controls.ControlPackets;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.interaction.ModuleHoldInteractionManager;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.content.modules.control_lever.ControlLeverModule;
import moth.boxxed.panels.content.modules.key_switch.KeySwitchModule;
import moth.boxxed.panels.content.modules.knob.KnobModule;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.Container;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** Server-confirmed changes and a local readout of the exact DashPanels mouse target. */
public final class OperationHud {
    private static final int GOLD = 0xffffd34e;
    private static final int WHITE = 0xfff4f7f8;
    private static ControlPackets.Feedback last;
    private static ClientLevel level;
    private static long until;
    private static Module held;

    private OperationHud() {}

    static void confirm(ControlPackets.Feedback feedback) {
        last = feedback;
        level = Minecraft.getInstance().level;
        until = Util.getMillis() + 1850;
    }

    static void clear() {
        last = null;
        level = null;
        held = null;
    }

    public static boolean highlight(Module module) {
        return Minecraft.getInstance().screen == null && CouplingControls.supported(module);
    }

    private static Module target(Minecraft mc) {
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || !(SableDashpanelsAccess.findBlockEntity(mc.level, hit.getBlockPos()) instanceof AbstractPanelBlockEntity panel))
            return null;
        String name = panel.getSelectedModule(mc.player);
        return name == null || name.isEmpty() ? null : panel.getModule(name);
    }

    // Panel sync can replace the module while the mouse is held. Only follow
    // the original control, even if the crosshair moves over another panel.
    private static Module heldTarget(Minecraft mc) {
        var parent = held.parentBlockEntity;
        if (parent == null || parent.getLevel() != mc.level || parent.isRemoved()) return null;
        Module current = parent.getModules().normalGet(held.getName());
        if (current == null || current.getClass() != held.getClass()) return null;
        return ((ModuleIdentity) held).moduleId().equals(((ModuleIdentity) current).moduleId()) ? current : null;
    }

    private record Scale(boolean vertical, int index, int intervals) {}

    private static Scale scale(Module module) {
        if (module instanceof Container container && container.isEmpty()) return null;
        if (module instanceof com.shanhaii.omiyadashpanels.instrument.Instruments.Control lever && lever.combined() != null)
            return new Scale(true, lever.combined().index(lever.position()), lever.combined().intervals());
        if (module instanceof MNotchControllerModule lever) return new Scale(true, lever.getPosition(), lever.getMaxPosition());
        if (module instanceof ThrottleModule lever) return new Scale(true, lever.getPosition(), ThrottleModule.MAX_POSITION);
        if (module instanceof ElectricControllerModule lever) return new Scale(true, lever.getPosition(), ElectricControllerModule.MAX_POSITION);
        if (module instanceof KeyedReverserModule lever) return new Scale(false, lever.getPosition() + 1, 2);
        if (module instanceof MultiValveModule valve) return CouplingControls.ready(valve)
                ? new Scale(true, valve.getPosition(), MultiValveModule.POSITION_ANGLES.length - 1)
                : new Scale(false, valve.isControllerSlidOut() ? 0 : 1, 2);
        if (module instanceof SingleValveModule valve) return CouplingControls.ready(valve)
                ? new Scale(true, valve.getPosition(), SingleValveModule.POSITION_ANGLES.length - 1)
                : new Scale(false, valve.isControllerSlidOut() ? 0 : 1, 2);
        if (module instanceof KnobModule knob) {
            var range = knob.angleRange.get();
            return new Scale(false, knob.getAngle() - range.getMinimum(), range.getMaximum() - range.getMinimum());
        }
        if (module instanceof ControlLeverModule lever) {
            var range = lever.outputRange.get();
            return new Scale(true, range.getMaximum() - lever.getSignal(), range.getMaximum() - range.getMinimum());
        }
        if (module instanceof KeySwitchModule) return new Scale(false, Boolean.TRUE.equals(CouplingControls.read(module)) ? 1 : 0, 1);
        return null;
    }

    public static void render(GuiGraphics g) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null || mc.options.hideGui
                || mc.player.isSpectator() || !mc.player.isAlive()) {
            clear();
            return;
        }
        int width = g.guiWidth();
        int height = g.guiHeight();
        if (last != null && (mc.level != level || until < Util.getMillis())) {
            last = null;
            level = null;
        }
        if (last != null) {
            bar(g, width, Math.max(12, height / 5), last.name(), last.state().getString(), true);
        }
        if (!ModuleHoldInteractionManager.isActive()) held = null;
        Module module = held == null ? target(mc) : heldTarget(mc);
        if (module == null || module.parentBlockEntity == null || module.parentBlockEntity.isRemoved()
                || module.parentBlockEntity.getLevel() != mc.level) return;
        var value = CabTelemetry.operation(module);
        if (value == null) return;
        var scale = scale(module);
        boolean active = scale != null && ModuleHoldInteractionManager.isActive();
        if (active) held = module;
        int x = width / 2;
        int y = height / 2;
        String verb = scale == null ? "右键" : active ? "拖动中" : "右键拖动";
        bar(g, x + 13, y - 8, verb + "  " + CabTelemetry.displayName(module), value.getString(), false);
        if (active && scale.intervals > 0) slider(g, x, y, scale);
    }

    private static void bar(GuiGraphics g, int x, int y, String title, String value, boolean right) {
        var font = Minecraft.getInstance().font;
        int max = right ? g.guiWidth() / 2 - 10 : g.guiWidth() - x - 4;
        value = font.plainSubstrByWidth(value, max / 2);
        title = font.plainSubstrByWidth(title, Math.max(1, max - font.width(value) - 20));
        int length = font.width(title) + font.width(value) + 20;
        if (right) x -= length;
        g.fill(x, y, x + length, y + 17, 0xcc05080b);
        g.fill(x, y + 16, x + length, y + 17, 0x999da9ad);
        g.fill(x, y, x + 1, y + 16, GOLD);
        g.drawString(font, title, x + 6, y + 4, WHITE, false);
        g.drawString(font, value, x + 13 + font.width(title), y + 4, GOLD, false);
    }

    private static void slider(GuiGraphics g, int x, int y, Scale scale) {
        int length = Math.min(86, g.guiHeight() / 3);
        int dx = scale.vertical ? 0 : length;
        int dy = scale.vertical ? length : 0;
        x -= scale.vertical ? 14 : dx / 2;
        y += scale.vertical ? -dy / 2 : 22;
        g.fill(x - 2, y - 2, x + dx + 3, y + dy + 3, 0xd6f1f3f4);
        g.fill(x - 1, y - 1, x + dx + 2, y + dy + 2, 0xff29323c);
        int stride = Math.max(1, (scale.intervals + 14) / 15);
        for (int i = stride; i < scale.intervals; i += stride) {
            int tx = x + dx * i / scale.intervals;
            int ty = y + dy * i / scale.intervals;
            if (scale.vertical) g.fill(tx - 3, ty, tx + 4, ty + 1, WHITE);
            else g.fill(tx, ty - 3, tx + 1, ty + 4, WHITE);
        }
        dot(g, x, y, 0xff35404c);
        dot(g, x + dx, y + dy, 0xff35404c);
        float fraction = Math.clamp((float) scale.index / scale.intervals, 0F, 1F);
        dot(g, x + Math.round(dx * fraction), y + Math.round(dy * fraction), GOLD);
    }

    private static void dot(GuiGraphics g, int x, int y, int color) {
        for (int radius = 5; radius >= 3; radius--) {
            int fill = radius == 5 ? WHITE : radius == 4 ? 0xff17212b : color;
            for (int d = -radius; d <= radius; d++) {
                int half = (int) Math.sqrt(radius * radius - d * d);
                g.fill(x - half, y + d, x + half + 1, y + d + 1, fill);
            }
        }
    }
}
