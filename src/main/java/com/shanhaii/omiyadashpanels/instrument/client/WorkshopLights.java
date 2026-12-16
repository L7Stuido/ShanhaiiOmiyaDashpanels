package com.shanhaii.omiyadashpanels.instrument.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.shanhaii.dashpanels.reverser.content.PanelGeometry;
import com.shanhaii.omiyadashpanels.instrument.*;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import java.lang.reflect.Method;

/** Optional Omiya Train Lighting 0.3.36 integration, collected even outside the camera frustum. */
public final class WorkshopLights {
    private static final String PREFIX = "jp.omiyalab.trainlighting.";
    private static Method emit, external, daylight, power, active;
    static {
        try {
            Class<?> body = Class.forName(PREFIX + "LocalLights$Transform");
            var gauge = Class.forName(PREFIX + "GaugeBacklight");
            active = gauge.getMethod("active");
            power = gauge.getMethod("lampOutput");
            daylight = gauge.getMethod("dialLight");
            external = Class.forName(PREFIX + "LocalLights").getDeclaredMethod("externalPanelLights", body);
            external.setAccessible(true);
            emit = Class.forName(PREFIX + "PanelLights").getDeclaredMethod("emit", AbstractPanelBlockEntity.class,
                    body, float.class, Matrix4f.class, Vec3.class, int.class, float.class, float.class,
                    Vec3.class, float.class, boolean.class);
            emit.setAccessible(true);
        } catch (ClassNotFoundException ignored) {
            // Lighting is an optional client module.
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) { disable(e); }
    }
    private static void disable(Throwable e) {
        emit = null;
        com.mojang.logging.LogUtils.getLogger().warn("列车光照接口不可用", e);
    }
    static int dialLight() {
        try {
            if (emit != null && (boolean)active.invoke(null)) return (int)daylight.invoke(null);
        } catch (ReflectiveOperationException e) { disable(e); }
        return LightTexture.FULL_BRIGHT;
    }
    static boolean hasEmitter(Instrument definition) {
        for (int i = 0; i < definition.lamps.size(); i++) {
            var kind = definition.lamps.get(i).kind;
            if (kind != Instrument.Light.SURFACE && kind != Instrument.Light.OFF) return true;
        }
        return false;
    }

    public static void collect(BlockEntity be, Object transform, float partial) {
        if (emit == null || !(be instanceof AbstractPanelBlockEntity panel)) return;
        try {
            PoseStack pose = null;
            boolean exterior = false;
            float brightness = 1;
            for (var entry : panel.getModules()) {
                var module = entry.getValue();
                if (!(module instanceof Fitted fitted)) continue;
                var data = fitted.instrument();
                if (!hasEmitter(data.definition)) continue;
                if (pose == null) {
                    pose = new PoseStack();
                    exterior = (boolean)external.invoke(null, transform);
                    if ((boolean)active.invoke(null)) brightness = (float)power.invoke(null);
                }
                var view = InstrumentClient.sample(module, data, partial);
                pose.pushPose();
                pose.mulPose(PanelGeometry.model(module));
                boolean outside = exterior;
                float scale = brightness;
                view.visit(pose, new BbModelDefinition.Visitor() {
                    @Override public boolean needsMeshes() { return false; }
                    @Override public void mesh(Geometry.Mesh mesh, PoseStack stack, String surface) {}
                    @Override public void anchor(String name, String uuid, PoseStack stack, float[] origin) {
                        for (int i = 0; i < data.definition.lamps.size(); i++) {
                            var lamp = data.definition.lamps.get(i);
                            if (lamp.node.isBlank() ? !name.isEmpty() || !uuid.isEmpty()
                                    : !name.equals(lamp.node) && !uuid.equals(lamp.node)) continue;
                            if (lamp.kind == Instrument.Light.OFF || lamp.kind == Instrument.Light.SURFACE) continue;
                            float value = view.intensity(i) * (lamp.daylight ? scale : 1);
                            if (value < .001 || emit == null) continue;
                            boolean area = lamp.kind == Instrument.Light.AREA;
                            Vec3 center = new Vec3(origin[0] + lamp.x, origin[1] + lamp.y, origin[2] + lamp.z);
                            Vec3 direction = lamp.kind == Instrument.Light.POINT ? null : Vec3.directionFromRotation(lamp.pitch, lamp.yaw);
                            float cone = direction == null ? -1 : (float)Math.cos(Math.toRadians(lamp.cone));
                            int count = area ? 4 : 1;
                            try {
                                for (int n = 0; n < count; n++) {
                                    float delta = lamp.area / 4;
                                    Vec3 point = area ? center.add(n % 2 == 0 ? delta : -delta, n < 2 ? delta : -delta, 0) : center;
                                    emit.invoke(null, panel, transform, partial, stack.last().pose(), point,
                                            Integer.parseInt(lamp.color, 16), value / count, lamp.radius, direction, cone, outside && lamp.external);
                                }
                            } catch (ReflectiveOperationException | RuntimeException e) { disable(e); }
                        }
                    }
                });
                pose.popPose();
            }
        } catch (ReflectiveOperationException | RuntimeException e) { disable(e); }
    }
}
