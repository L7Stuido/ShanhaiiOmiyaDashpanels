package com.shanhaii.dashpanels.reverser.content.client;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.content.ModuleTransformAccess;
import com.shanhaii.dashpanels.reverser.content.PanelGeometry;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import moth.boxxed.panels.api.module.config.gui.ModuleConfigScreen;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;

/** World-anchored editing handles, projected over the model and behind the config widgets. */
@EventBusSubscriber(modid = ReverserAddon.MOD_ID, value = Dist.CLIENT)
public final class ModuleTransformGizmo {
    public enum Mode { TRANSLATE, ROTATE }

    /** Supplied by the config-screen mixin so UI rectangles take priority over world handles. */
    public interface Editor {
        boolean sorr$gizmoOverGui(double x, double y);
        default Component sorr$gizmoHint(Mode mode) {
            return Component.translatable(mode == Mode.TRANSLATE
                    ? "screen.reverser_addon.panel_transform.translate_hint" : "screen.reverser_addon.panel_transform.rotate_hint");
        }
        default boolean sorr$previewLampSize(Module lamp) { return false; }

        default Module sorr$previewTransform(Module renderedModule) { return renderedModule; }
    }

    /** Non-panel translation editors reuse the same projection and drag interaction. */
    public interface TranslationEditor extends Editor {
        net.minecraft.world.level.block.entity.BlockEntity target();
        Vec3 translation();
        default Vec3 pivot() { return new Vec3(.5,.5,.5); }
        void setTranslation(int axis, double value);
        default double snapTranslation(double value, boolean fine) {
            double units = fine ? 64 : 16;
            return Math.round(value * units) / units;
        }
    }

    public interface RotationEditor extends TranslationEditor {
        Vec3 rotation();
        void setRotation(int axis, double degrees);
    }

    /** Rendering may receive a replacement instance after a panel update; keep the editor's draft. */
    public static Module previewTransform(Module renderedModule) {
        if (renderedModule.parentBlockEntity == null || renderedModule.parentBlockEntity.getLevel() == null
                || !renderedModule.parentBlockEntity.getLevel().isClientSide()) return renderedModule;
        return Minecraft.getInstance().screen instanceof Editor editor
                ? editor.sorr$previewTransform(renderedModule) : renderedModule;
    }

    private static final double RADIUS = .42;
    private static final int RING_SEGMENTS = 64;
    private static final int[] COLORS = {0xffe85a5a, 0xff52df72, 0xff589eff};
    private static final Vec3[] BASIS = {new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1)};
    private record Point(double x, double y) { }
    private record Segment(int axis, Point from, Point to, double angle) { }
    private record Ray(Vec3 origin, Vec3 direction) { }
    private record Ring(Vec3 a, Vec3 b) { }
    private record Frame(Vec3 origin, Vec3[] axes, Ring[] rings, Point screenOrigin,
                         List<Segment> segments, Matrix4f clip, Matrix4f inverseClip, int width, int height) { }

    private static Screen owner;
    private static Module selected;
    private static PanelTransformScreen panelEditor;
    private static TranslationEditor translationEditor;
    private static Mode mode;
    private static Frame frame;
    private static Frame dragFrame;
    private static int dragAxis = -1;
    private static double startX, startY, startParameter, previousAngle, accumulatedAngle;
    private static Point rotationTangent;
    private static Vec3 startValue;
    private static boolean planeRotation;

    private ModuleTransformGizmo() { }

    public static void select(Screen screen, Module module, Mode selectedMode) {
        clear();
        if (module instanceof ModuleTransformAccess) {
            owner = screen;
            selected = module;
            mode = selectedMode;
        }
    }

    public static void select(PanelTransformScreen screen, Mode selectedMode) {
        clear();
        owner = screen;
        panelEditor = screen;
        mode = selectedMode;
    }

    public static void select(Screen screen, TranslationEditor editor) {
        clear(); owner=screen; translationEditor=editor; mode=Mode.TRANSLATE;
    }

    public static void selectRotation(Screen screen,RotationEditor editor) {
        clear(); owner=screen; translationEditor=editor; mode=Mode.ROTATE;
    }

    public static void clear() {
        owner = null;
        selected = null;
        panelEditor = null;
        translationEditor = null;
        mode = null;
        frame = null;
        endDrag();
    }

    private static void endDrag() {
        dragAxis = -1;
        dragFrame = null;
        startValue = null;
        rotationTangent = null;
    }

    private static boolean active() {
        Minecraft mc = Minecraft.getInstance();
        var panel = target();
        return owner != null && mc.screen == owner && mc.level != null
                && panel != null && !panel.isRemoved() && panel.getLevel() != null;
    }

    private static net.minecraft.world.level.block.entity.BlockEntity target() {
        return translationEditor != null ? translationEditor.target() : panel();
    }

    private static AbstractPanelBlockEntity panel() {
        return panelEditor != null ? panelEditor.panel() : selected == null ? null : selected.parentBlockEntity;
    }

    private static Vec3 value(Mode selectedMode) {
        if (translationEditor != null) return selectedMode == Mode.TRANSLATE ? translationEditor.translation() : translationEditor instanceof RotationEditor e ? e.rotation() : Vec3.ZERO;
        if (panelEditor != null) return selectedMode == Mode.TRANSLATE
                ? panelEditor.draft().offset() : panelEditor.draft().rotation();
        var transform = (ModuleTransformAccess) selected;
        return selectedMode == Mode.TRANSLATE ? transform.offsetConfig().get() : transform.rotationConfig().get();
    }

    @SubscribeEvent
    public static void renderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        if (!active()) { clear(); return; }
        frame = buildFrame(event);
    }

    private static Frame buildFrame(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 camera = event.getCamera().getPosition();
        Vec3 center = translationEditor != null ? translationEditor.pivot() : panelEditor != null ? panelEditor.draft().pivot()
                : new Vec3(selected.getSize().x / 32.0, 0, selected.getSize().y / 32.0);
        // Offsets precede rotation. Panels use their facing; modules also inherit their mount.
        Matrix4f base = translationEditor != null ? new Matrix4f() : panelEditor != null ? PanelGeometry.facing(panel())
                : PanelGeometry.mount(selected).mul(PanelGeometry.modelFlip(selected));
        Vec3 origin = worldPoint(base, center.add(value(Mode.TRANSLATE)), partial).subtract(camera);
        Vec3[] axes = new Vec3[3];
        Ring[] rings = new Ring[3];
        Vec3 rotation = value(Mode.ROTATE);
        Matrix4f euler = new Matrix4f(base);
        if (selected instanceof com.shanhaii.dashpanels.reverser.content.ElectronicDisplayModule)
            euler.mul(PanelGeometry.modelFlip(selected));
        Vec3 baseOrigin = worldPoint(base, Vec3.ZERO, partial);
        for (int axis = 0; axis < 3; axis++) {
            axes[axis] = worldPoint(base, BASIS[axis], partial).subtract(baseOrigin);
            // The model uses Rx * Ry * Rz: each angle's handle follows its preceding rotations.
            if (axis == 1) euler.rotateX((float) Math.toRadians(rotation.x));
            if (axis == 2) euler.rotateY((float) Math.toRadians(rotation.y));
            Vec3 ringOrigin = worldPoint(euler, Vec3.ZERO, partial);
            rings[axis] = new Ring(worldPoint(euler, BASIS[(axis + 1) % 3], partial).subtract(ringOrigin),
                    worldPoint(euler, BASIS[(axis + 2) % 3], partial).subtract(ringOrigin));
        }
        Matrix4f clip = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
        int width = mc.getWindow().getGuiScaledWidth(), height = mc.getWindow().getGuiScaledHeight();
        Point screenOrigin = project(origin, clip, width, height);
        if (screenOrigin == null) return null;
        List<Segment> segments = new ArrayList<>();
        for (int axis = 0; axis < 3; axis++) {
            if (mode == Mode.TRANSLATE) {
                Point end = project(origin.add(axes[axis].scale(RADIUS)), clip, width, height);
                // A nearly view-parallel axis has no usable screen-space drag direction.
                if (end != null && Math.hypot(end.x - screenOrigin.x, end.y - screenOrigin.y) >= 8)
                    segments.add(new Segment(axis, screenOrigin, end, 0));
            } else {
                Point previous = null;
                for (int i = 0; i <= RING_SEGMENTS; i++) {
                    double angle = i * Math.PI * 2 / RING_SEGMENTS;
                    Point point = project(ringPoint(origin, rings[axis], angle), clip, width, height);
                    if (previous != null && point != null)
                        segments.add(new Segment(axis, previous, point, (i - .5) * Math.PI * 2 / RING_SEGMENTS));
                    previous = point;
                }
            }
        }
        return new Frame(origin, axes, rings, screenOrigin, segments, clip, new Matrix4f(clip).invert(), width, height);
    }

    private static Vec3 worldPoint(Matrix4f model, Vec3 local, float partial) {
        var panel = target();
        Vec3 point = PanelGeometry.point(model, local).add(Vec3.atLowerCornerOf(panel.getBlockPos()));
        var body = SableCompanion.INSTANCE.getContainingClient(panel);
        if (body instanceof ClientSubLevel sub) {
            Vector3d value = new Vector3d(point.x, point.y, point.z);
            sub.renderPose(partial).transformPosition(value);
            return new Vec3(value.x, value.y, value.z);
        }
        return point;
    }

    private static Vec3 ringPoint(Vec3 origin, Ring ring, double angle) {
        return origin.add(ring.a.scale(Math.cos(angle) * RADIUS)).add(ring.b.scale(Math.sin(angle) * RADIUS));
    }

    private static Point project(Vec3 relative, Matrix4f clip, int width, int height) {
        Vector4f point = clip.transform(new Vector4f((float) relative.x, (float) relative.y, (float) relative.z, 1));
        if (!Float.isFinite(point.w) || point.w <= .001F || point.z < -point.w) return null;
        double x = point.x / point.w, y = point.y / point.w;
        if (!Double.isFinite(x) || !Double.isFinite(y)) return null;
        return new Point((x * .5 + .5) * width, (.5 - y * .5) * height);
    }

    /** Invoked before Dashpanels draws its left-hand panels, keeping the UI on top. */
    public static void render(GuiGraphics graphics, int mouseX, int mouseY) {
        if (!active() || frame == null) return;
        Segment hovered = ((Editor) owner).sorr$gizmoOverGui(mouseX, mouseY) ? null : hit(mouseX, mouseY);
        int highlight = dragAxis >= 0 ? dragAxis : hovered == null ? -1 : hovered.axis;
        for (Segment segment : frame.segments) {
            int color = segment.axis == highlight ? 0xffffd96a : COLORS[segment.axis];
            drawLine(graphics, segment.from, segment.to, color, segment.axis == highlight ? 3 : 2);
            if (mode == Mode.TRANSLATE) {
                double dx = segment.to.x - segment.from.x, dy = segment.to.y - segment.from.y;
                double length = Math.hypot(dx, dy);
                dx /= length; dy /= length;
                drawLine(graphics, segment.to, new Point(segment.to.x - dx * 9 + dy * 4, segment.to.y - dy * 9 - dx * 4), color, 2);
                drawLine(graphics, segment.to, new Point(segment.to.x - dx * 9 - dy * 4, segment.to.y - dy * 9 + dx * 4), color, 2);
                graphics.drawString(Minecraft.getInstance().font, "XYZ".substring(segment.axis, segment.axis + 1),
                        (int) segment.to.x + 5, (int) segment.to.y - 4, color, true);
            }
        }
        int x = (int) frame.screenOrigin.x, y = (int) frame.screenOrigin.y;
        graphics.fill(x - 2, y - 2, x + 3, y + 3, 0xffffffff);
        if (highlight >= 0) {
            Component hint = ((Editor) owner).sorr$gizmoHint(mode);
            graphics.drawCenteredString(Minecraft.getInstance().font, hint, frame.width / 2, frame.height - 36, 0xffffffff);
        }
    }

    private static void drawLine(GuiGraphics g, Point a, Point b, int color, int thickness) {
        double dx = b.x - a.x, dy = b.y - a.y, length = Math.hypot(dx, dy);
        if (length < .01) return;
        g.pose().pushPose();
        g.pose().translate(a.x, a.y, 0);
        g.pose().mulPose(new Quaternionf().rotationZ((float) Math.atan2(dy, dx)));
        g.fill(0, -thickness / 2, (int) Math.ceil(length), (thickness + 1) / 2, color);
        g.pose().popPose();
    }

    @SubscribeEvent
    public static void mousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!active() || event.getScreen() != owner || event.getButton() != 0 || frame == null
                || ((Editor) owner).sorr$gizmoOverGui(event.getMouseX(), event.getMouseY())) return;
        Segment hit = hit(event.getMouseX(), event.getMouseY());
        if (hit == null) return;
        // Commit any focused text field before starting a drag. Config listeners then keep it in sync.
        owner.setFocused(null);
        owner.setDragging(false);
        dragAxis = hit.axis;
        dragFrame = frame;
        startX = event.getMouseX(); startY = event.getMouseY();
        startValue = value(mode);
        if (mode == Mode.TRANSLATE) {
            startParameter = axisParameter(dragFrame, dragAxis, startX, startY);
            if (!Double.isFinite(startParameter)) { endDrag(); return; }
        } else {
            previousAngle = ringAngle(dragFrame, dragAxis, startX, startY);
            planeRotation = Double.isFinite(previousAngle);
            accumulatedAngle = 0;
            Point a = project(ringPoint(frame.origin, frame.rings[dragAxis], hit.angle - .01), frame.clip, frame.width, frame.height);
            Point b = project(ringPoint(frame.origin, frame.rings[dragAxis], hit.angle + .01), frame.clip, frame.width, frame.height);
            rotationTangent = a == null || b == null ? new Point(0, 0) : new Point((b.x - a.x) / .02, (b.y - a.y) / .02);
        }
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void mouseDragged(ScreenEvent.MouseDragged.Pre event) {
        if (!active() || event.getScreen() != owner || event.getMouseButton() != 0 || dragAxis < 0) return;
        double delta;
        if (mode == Mode.TRANSLATE) {
            delta = axisParameter(dragFrame, dragAxis, event.getMouseX(), event.getMouseY()) - startParameter;
        } else if (planeRotation) {
            double angle = ringAngle(dragFrame, dragAxis, event.getMouseX(), event.getMouseY());
            if (Double.isFinite(angle)) {
                accumulatedAngle += Math.atan2(Math.sin(angle - previousAngle), Math.cos(angle - previousAngle));
                previousAngle = angle;
            }
            delta = Math.toDegrees(accumulatedAngle);
        } else {
            // Edge-on circles cannot be ray-picked as planes; drag along their visible tangent instead.
            double lengthSquared = rotationTangent.x * rotationTangent.x + rotationTangent.y * rotationTangent.y;
            delta = lengthSquared < 1 ? 0 : Math.toDegrees(((event.getMouseX() - startX) * rotationTangent.x
                    + (event.getMouseY() - startY) * rotationTangent.y) / lengthSquared);
        }
        double rawValue = component(startValue, dragAxis) + delta;
        double value = translationEditor != null && mode==Mode.TRANSLATE ? translationEditor.snapTranslation(rawValue, Screen.hasShiftDown())
                : snap(rawValue, mode, Screen.hasShiftDown());
        if (Double.isFinite(delta)) {
            if (translationEditor instanceof RotationEditor e && mode==Mode.ROTATE) e.setRotation(dragAxis, value);
            else if (translationEditor != null) translationEditor.setTranslation(dragAxis, value);
            else if (panelEditor != null) panelEditor.setComponent(mode, dragAxis, value);
            else {
                var transform = (ModuleTransformAccess) selected;
                setComponent(mode == Mode.TRANSLATE ? transform.offsetConfig() : transform.rotationConfig(), dragAxis, value);
            }
        }
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void mouseReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        if (event.getScreen() == owner && dragAxis >= 0 && event.getButton() == 0) {
            endDrag();
            event.setCanceled(true);
        }
    }

    private static Ray ray(Frame f, double x, double y) {
        float nx = (float) (x * 2 / f.width - 1), ny = (float) (1 - y * 2 / f.height);
        Vector4f near = f.inverseClip.transform(new Vector4f(nx, ny, -1, 1));
        Vector4f far = f.inverseClip.transform(new Vector4f(nx, ny, 0, 1));
        Vec3 a = new Vec3(near.x / near.w, near.y / near.w, near.z / near.w);
        Vec3 b = new Vec3(far.x / far.w, far.y / far.w, far.z / far.w);
        return new Ray(a, b.subtract(a).normalize());
    }

    private static double axisParameter(Frame f, int axis, double x, double y) {
        Ray ray = ray(f, x, y);
        Vec3 direction = f.axes[axis].normalize(), w = f.origin.subtract(ray.origin);
        double b = direction.dot(ray.direction), denominator = 1 - b * b;
        return denominator < 1e-6 ? Double.NaN
                : (b * ray.direction.dot(w) - direction.dot(w)) / denominator / f.axes[axis].length();
    }

    private static double ringAngle(Frame f, int axis, double x, double y) {
        Ray ray = ray(f, x, y);
        Ring ring = f.rings[axis];
        Vec3 normal = ring.a.cross(ring.b).normalize();
        double denominator = normal.dot(ray.direction);
        if (Math.abs(denominator) < .12) return Double.NaN;
        double t = normal.dot(f.origin.subtract(ray.origin)) / denominator;
        if (t < 0) return Double.NaN;
        Vec3 radial = ray.origin.add(ray.direction.scale(t)).subtract(f.origin);
        return Math.atan2(radial.dot(ring.b.normalize()), radial.dot(ring.a.normalize()));
    }

    private static Segment hit(double x, double y) {
        double best = 8;
        Segment hit = null;
        for (Segment s : frame.segments) {
            double dx = s.to.x - s.from.x, dy = s.to.y - s.from.y, lengthSquared = dx * dx + dy * dy;
            if (lengthSquared < 1e-8) continue;
            double t = Math.clamp(((x - s.from.x) * dx + (y - s.from.y) * dy) / lengthSquared, 0, 1);
            double distance = Math.hypot(x - s.from.x - t * dx, y - s.from.y - t * dy);
            if (distance < best) { best = distance; hit = s; }
        }
        return hit;
    }

    private static double component(Vec3 v, int axis) { return axis == 0 ? v.x : axis == 1 ? v.y : v.z; }

    private static double snap(double value, Mode mode, boolean fine) {
        double units = mode == Mode.TRANSLATE ? (fine ? 100 : 10) : (fine ? 10 : 1);
        return Math.round(value * units) / units;
    }

    private static void setComponent(ModuleConfigValue.Vec3Value config, int axis, double value) {
        Vec3 current = config.get();
        if (Double.compare(component(current, axis), value) == 0) return;
        config.set(axis == 0 ? new Vec3(value, current.y, current.z)
                : axis == 1 ? new Vec3(current.x, value, current.z) : new Vec3(current.x, current.y, value));
    }
}
