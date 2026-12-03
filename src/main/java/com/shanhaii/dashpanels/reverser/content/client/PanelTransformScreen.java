package com.shanhaii.dashpanels.reverser.content.client;

import com.shanhaii.dashpanels.reverser.content.PanelTransform;
import com.shanhaii.dashpanels.reverser.content.PanelTransformAccess;
import com.shanhaii.dashpanels.reverser.content.PanelTransformPackets;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Locale;

/** Whole-panel editor using the same world-anchored handles as the module editor. */
public final class PanelTransformScreen extends Screen implements ModuleTransformGizmo.Editor {
    private static final int LEFT = 10, FORM_WIDTH = 174, FORM_HEIGHT = 240;
    private final AbstractPanelBlockEntity panel;
    private final PanelTransform before;
    private PanelTransform draft;
    private final EditBox[] fields = new EditBox[3];
    private Button save;
    private int top, selectedRow;
    private boolean updatingFields;

    public PanelTransformScreen(AbstractPanelBlockEntity panel) {
        super(Component.translatable("screen.reverser_addon.panel_transform"));
        this.panel = panel;
        this.before = ((PanelTransformAccess) panel).panelTransform();
        this.draft = before;
    }

    AbstractPanelBlockEntity panel() { return panel; }
    PanelTransform draft() { return draft; }

    /** Read only on the client; authoritative state is never overwritten by a draft. */
    public static PanelTransform preview(AbstractPanelBlockEntity renderedPanel) {
        if (renderedPanel.getLevel() == null || !renderedPanel.getLevel().isClientSide()) return null;
        return Minecraft.getInstance().screen instanceof PanelTransformScreen screen
                && screen.panel == renderedPanel && !renderedPanel.isRemoved() ? screen.draft : null;
    }

    @Override protected void init() {
        top = Math.max(8, (height - FORM_HEIGHT) / 2);
        for (int row = 0; row < 3; row++) {
            int selected = row;
            Button button = addRenderableWidget(Button.builder(
                    Component.translatable("screen.reverser_addon.panel_transform." + row), b -> selectRow(selected))
                    .bounds(LEFT + 8, top + 25 + row * 23, FORM_WIDTH - 16, 20).build());
            button.active = row != selectedRow;
        }
        Vec3 vector = selectedRow == 0 ? draft.offset() : selectedRow == 1 ? draft.rotation() : draft.pivot();
        for (int axis = 0; axis < 3; axis++) {
            EditBox box = new EditBox(font, LEFT + 32, top + 105 + axis * 25, FORM_WIDTH - 42, 20,
                    Component.literal("XYZ".substring(axis, axis + 1)));
            box.setMaxLength(20);
            box.setValue(format(component(vector, axis), selectedRow == 1 ? 1 : 2));
            fields[axis] = addRenderableWidget(box);
            box.setResponder(text -> { if (!updatingFields) updateFromFields(); });
        }
        save = addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> save())
                .bounds(LEFT + 89, top + 210, 77, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), b -> onClose())
                .bounds(LEFT + 8, top + 210, 77, 20).build());
        if (selectedRow < 2) ModuleTransformGizmo.select(this, selectedRow == 0
                ? ModuleTransformGizmo.Mode.TRANSLATE : ModuleTransformGizmo.Mode.ROTATE);
        else ModuleTransformGizmo.clear();
    }

    private void selectRow(int row) {
        selectedRow = row;
        rebuildWidgets();
    }

    private void updateFromFields() {
        try {
            Vec3 vector = new Vec3(Double.parseDouble(fields[0].getValue()),
                    Double.parseDouble(fields[1].getValue()), Double.parseDouble(fields[2].getValue()));
            draft = new PanelTransform(selectedRow == 0 ? vector : draft.offset(),
                    selectedRow == 1 ? vector : draft.rotation(), selectedRow == 2 ? vector : draft.pivot());
            save.active = true;
        } catch (IllegalArgumentException invalid) {
            save.active = false;
        }
    }

    void setComponent(ModuleTransformGizmo.Mode mode, int axis, double value) {
        int row = mode == ModuleTransformGizmo.Mode.TRANSLATE ? 0 : 1;
        double limit = row == 0 ? 16 : 36000;
        value = Math.clamp(value, -limit, limit);
        Vec3 current = row == 0 ? draft.offset() : draft.rotation();
        Vec3 changed = axis == 0 ? new Vec3(value, current.y, current.z)
                : axis == 1 ? new Vec3(current.x, value, current.z) : new Vec3(current.x, current.y, value);
        draft = new PanelTransform(row == 0 ? changed : draft.offset(), row == 1 ? changed : draft.rotation(), draft.pivot());
        if (selectedRow == row) {
            updatingFields = true;
            for (int i = 0; i < 3; i++) fields[i].setValue(format(component(changed, i), row == 1 ? 1 : 2));
            updatingFields = false;
            save.active = true;
        }
    }

    private void save() {
        if (!save.active || panel.isRemoved()) return;
        PacketDistributor.sendToServer(new PanelTransformPackets.Update(panel.getBlockPos(), before, draft));
        minecraft.setScreen(null);
    }

    @Override public boolean sorr$gizmoOverGui(double x, double y) {
        return x >= LEFT && x < LEFT + FORM_WIDTH && y >= top && y < top + FORM_HEIGHT;
    }

    @Override public void removed() { ModuleTransformGizmo.clear(); }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) { }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        ModuleTransformGizmo.render(graphics, mouseX, mouseY);
        graphics.fill(LEFT, top, LEFT + FORM_WIDTH, top + FORM_HEIGHT, 0xee47382f);
        graphics.renderOutline(LEFT, top, FORM_WIDTH, FORM_HEIGHT, 0xffb98c7a);
        graphics.drawCenteredString(font, title, LEFT + FORM_WIDTH / 2, top + 9, 0xffffffff);
        for (int axis = 0; axis < 3; axis++) graphics.drawString(font, "XYZ".substring(axis, axis + 1),
                LEFT + 14, top + 111 + axis * 25, 0xffffffff);
        Component units = Component.translatable(selectedRow == 1
                ? "screen.reverser_addon.panel_transform.rotation_step" : "screen.reverser_addon.panel_transform.offset_step");
        graphics.drawCenteredString(font, units, LEFT + FORM_WIDTH / 2, top + 187, 0xffe2d2c5);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private static double component(Vec3 value, int axis) { return axis == 0 ? value.x : axis == 1 ? value.y : value.z; }
    private static String format(double value, int decimals) {
        return String.format(Locale.ROOT, "%." + decimals + "f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
    }
    @Override public boolean isPauseScreen() { return false; }
}
