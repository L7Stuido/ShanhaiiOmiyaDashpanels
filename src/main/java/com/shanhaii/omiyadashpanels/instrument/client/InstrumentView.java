package com.shanhaii.omiyadashpanels.instrument.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.shanhaii.omiyadashpanels.instrument.*;
import moth.boxxed.panels.api.module.Module;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import java.util.*;
import java.util.function.IntToDoubleFunction;

/** One timeline per installed module, also sampled by the editor and Train Lighting. */
final class InstrumentView {
    private final double[] values = new double[16], levels = new double[16], trigger = new double[16];
    private final boolean[] active = new boolean[16];
    private final Map<BbAnimation, Double> times = new LinkedHashMap<>();
    private final Map<String, Integer> surfaces = new HashMap<>();
    private final Set<String> hidden = new HashSet<>();
    private double last = Double.NaN, nextSound;
    private Instrument spec;
    private BbModelDefinition model;

    void sample(Instrument d, BbModelDefinition model, double tick, IntToDoubleFunction input) {
        this.spec = d;
        this.model = model;
        double dt = Double.isNaN(last) || tick < last ? 1000 : tick - last;
        last = tick;
        times.clear();
        surfaces.clear();
        hidden.clear();
        for (int i = 0; i < d.channels.size(); i++) {
            var c = d.channels.get(i);
            double raw = Math.clamp(input.applyAsDouble(i), 0, 1);
            boolean on = raw > c.threshold;
            if (on && !active[i]) trigger[i] = tick;
            if (!on && !active[i] && trigger[i] == 0) trigger[i] = Double.POSITIVE_INFINITY;
            active[i] = on;
            values[i] = ease(values[i], raw, c.mode == Instrument.Mode.NOTCH ? 1 : c.smooth, dt);
            if (!c.visible.isBlank() && !on) hidden.add(c.visible);
        }
        for (int i = 0; i < d.channels.size(); i++) {
            var c = d.channels.get(i);
            var clip = model == null || c.clip.isBlank() ? null : model.animation(c.clip);
            if (clip != null) {
                double progress = c.sample(values[i], values[c.condition], (tick - trigger[i]) / 20d, clip.seconds());
                times.put(clip, clip.seconds() * progress);
            }
        }
        for (int i = 0; i < d.lamps.size(); i++) {
            var lamp = d.lamps.get(i);
            if (lamp.kind == Instrument.Light.OFF) continue;
            double strength = lamp.channel < 0 ? 1 : values[lamp.channel];
            levels[i] = ease(levels[i], strength * lamp.intensity, lamp.fade, dt);
            if (!lamp.surface.isBlank()) surfaces.put(lamp.surface, i);
        }
    }
    private static double ease(double previous, double target, float smoothing, double ticks) {
        return target + (previous - target) * Math.pow(1 - smoothing, ticks);
    }
    void sound(Module module) {
        if (spec.loopSound.isEmpty() || !active[0] || last < nextSound || module.parentBlockEntity == null) return;
        nextSound = last + 20;
        var level = module.parentBlockEntity.getLevel();
        if (level != null) BuiltInRegistries.SOUND_EVENT.getOptional(ResourceLocation.parse(spec.loopSound)).ifPresent(
                event -> level.playLocalSound(module.getParentPos(), event, SoundSource.BLOCKS, .5f, 1, false));
    }
    void draw(PoseStack stack, MultiBufferSource buffers, int light, int overlay) {
        visit(stack, new BbModelDefinition.Visitor() {
            public void anchor(String name, String id, PoseStack pose, float[] origin) {}
            public void mesh(Geometry.Mesh mesh, PoseStack pose, String surface) {
                int tint = -1, packed = light;
                boolean glow = false;
                Integer slot = surfaces.get(surface);
                if (slot != null && levels[slot] > .001) {
                    var lamp = spec.lamps.get(slot);
                    glow = lamp.bloom && levels[slot] >= .95;
                    int color = Integer.parseInt(lamp.color, 16);
                    float amount = (float)Math.min(1, levels[slot]);
                    tint = net.minecraft.util.FastColor.ARGB32.lerp(amount, -1, 0xff000000 | color);
                    int target = lamp.daylight ? WorkshopLights.dialLight() : LightTexture.FULL_BRIGHT;
                    int block = Math.max(LightTexture.block(light), Math.round(LightTexture.block(target) * amount));
                    packed = LightTexture.pack(block, Math.max(LightTexture.sky(light), Math.round(LightTexture.sky(target) * amount)));
                }
                for (var face : mesh.faces()) {
                    var type = glow ? RenderType.entityTranslucentEmissive(face.material().color())
                            : TextureSlot.buffer(face.material());
                    BbModelDefinition.drawFace(buffers.getBuffer(type), pose.last(), face, packed, overlay, tint);
                }
            }
        });
        if (model == null || !spec.text.isEmpty() || spec.template == Instrument.Template.DIGITAL || spec.template == Instrument.Template.DISPLAY)
            text(stack, buffers);
    }
    private void text(PoseStack stack, MultiBufferSource buffers) {
        var font = Minecraft.getInstance().font;
        String text = spec.text.isEmpty() ? "{0}" : spec.text;
        for (int i = 0; i < spec.channels.size(); i++) {
            var c = spec.channels.get(i);
            var value = String.format(Locale.ROOT, "%.1f", c.min + values[i] * (c.max - c.min));
            if (spec.showUnit) value += " " + c.type.unit();
            text = text.replace("{" + i + "}", value);
        }
        if (model == null) text = "? " + spec.name;
        stack.pushPose();
        stack.translate((spec.width / 2f + spec.textX) / 16f, (spec.depth + .01f + spec.textY) / 16f,
                (spec.height / 2f + spec.textZ) / 16f);
        stack.mulPose(Axis.XP.rotationDegrees(-90));
        float scale = spec.textSize / 160f;
        stack.scale(scale, -scale, scale);
        font.drawInBatch(text, -font.width(text) / 2f, -4, model == null ? 0xffff8855 : -1, false,
                stack.last().pose(), buffers, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
        stack.popPose();
    }
    void visit(PoseStack stack, BbModelDefinition.Visitor visitor) {
        if (model == null) return;
        stack.pushPose();
        try {
            stack.translate((spec.width * .5f + spec.x) / 16, spec.y / 16, (spec.height * .5f + spec.z) / 16);
            stack.mulPose(Axis.YP.rotationDegrees(spec.yaw));
            stack.mulPose(Axis.XP.rotationDegrees(spec.pitch));
            stack.mulPose(Axis.ZP.rotationDegrees(spec.roll));
            stack.scale(spec.scale, spec.scale, spec.scale);
            stack.pushPose();
            stack.scale(1/16f, 1/16f, 1/16f);
            visitor.anchor("", "", stack, new float[3]);
            stack.popPose();
            model.walk(stack, times, visitor, surfaces.keySet(), hidden);
        } finally { stack.popPose(); }
    }
    float intensity(int i) { return (float)levels[i]; }
}
