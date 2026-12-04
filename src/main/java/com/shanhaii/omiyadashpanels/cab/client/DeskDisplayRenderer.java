package com.shanhaii.omiyadashpanels.cab.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.shanhaii.dashpanels.reverser.content.ModuleInstanceKey;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule;
import com.shanhaii.omiyadashpanels.cab.DeskDisplay;
import com.shanhaii.omiyadashpanels.cab.DeskDisplaySync;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.Matrix4f;
import java.util.HashMap;
import java.util.Map;

public final class DeskDisplayRenderer {
    public static final int WIDTH = 128, HEIGHT = 96;
    static final int GREEN = 0xff72ff85;
    private static final Matrix4f LOCAL = new Matrix4f();
    private static ClientLevel level;
    private record Received(DeskDisplay display, long tick) {}
    private static final Map<ModuleInstanceKey, Received> screens = new HashMap<>();
    private static long lastClean;

    static void tick(ClientLevel current) {
        if (level != current) { screens.clear(); level = current; lastClean = 0; }
        if (current == null) return;
        long tick = current.getGameTime();
        if (tick - lastClean >= 40) {
            screens.values().removeIf(r -> tick - r.tick > 40);
            lastClean = tick;
        }
    }
    static void receive(DeskDisplaySync.Update packet) {
        var current = Minecraft.getInstance().level;
        if (current == null || !current.dimension().location().equals(packet.dimension())) return;
        tick(current);
        screens.put(new ModuleInstanceKey(packet.module(), packet.panel().asLong(), packet.x(), packet.y()),
                new Received(packet.display(), current.getGameTime()));
    }
    public static void world(PoseStack stack, MultiBufferSource buffers, TrainControlModule desk) {
        var data = screens.get(ModuleInstanceKey.of(desk));
        stack.pushPose();
        // South face of the raised LCD is z=1.05. Inset a 4 x 3 window in the 4.5 x 3.5 bezel.
        stack.translate(.5 / 16, 3.5 / 16, 1.065 / 16);
        stack.scale(4f / (16 * WIDTH), -3f / (16 * HEIGHT), 1f);
        var display = data == null ? DeskDisplay.WAIT : data.display();
        double tick = now();
        if (com.shanhaii.dashpanels.reverser.content.client.LampOverlay.collectText()) {
            var transform = new Matrix4f(stack.last().pose());
            com.shanhaii.dashpanels.reverser.content.client.LampOverlay.queueText(() -> {
                var batch = Minecraft.getInstance().renderBuffers().bufferSource();
                draw(transform,batch,display,tick);
                batch.endBatch();
            });
        } else draw(stack.last().pose(),buffers,display,tick);
        stack.popPose();
    }
    static double now() {
        var mc = Minecraft.getInstance();
        return mc.level == null ? 0 : mc.level.getGameTime() + (double)mc.getTimer().getGameTimeDeltaPartialTick(false);
    }
    public static void hud(GuiGraphics g, DeskDisplay display, double tick) {
        g.fill(0, 0, WIDTH, HEIGHT, 0xff0b130f);
        draw(g.pose().last().pose(), g.bufferSource(), display, tick);
    }

    private static void draw(Matrix4f matrix, MultiBufferSource buffers, DeskDisplay s, double tick) {
        var clip = new GlyphClip(matrix);
        cell(clip, buffers, s.mode(), 3, 14, 63, GREEN, tick);
        cell(clip, buffers, s.clock(), 68, 14, 57, GREEN, tick);
        cell(clip, buffers, s.station(), 3, 44, 52, GREEN, tick - s.stationSince());
        cell(clip, buffers, s.track(), 58, 44, 28, GREEN, tick - s.trackSince());
        cell(clip, buffers, s.distance(), 89, 44, 36, GREEN, tick);
        int color = s.flash() ? (Math.floorMod((long)tick, 20) < 12 ? 0xffe4ff45 : 0xff899c23) : GREEN;
        cell(clip, buffers, s.instruction(), 3, 74, 122, color, tick - s.instructionSince());
    }
    static void details(GuiGraphics g, java.util.List<String> rows) {
        int width = Math.min(288, g.guiWidth()-12);
        int height = Math.max(20,rows.size()*14+8);
        g.pose().pushPose();
        g.pose().translate(g.guiWidth()-width-6,6,2);
        float scale = Math.min(1,(g.guiHeight()-12f)/height);
        g.pose().scale(scale,scale,1);
        g.fill(0,0,width,height,0xf00b130f);
        var clip = new GlyphClip(g.pose().last().pose());
        for (int i=0;i<rows.size();i++) cell(clip,g.bufferSource(),rows.get(i),4,5+i*14,width-8,GREEN,now());
        g.pose().popPose();
    }
    /** Pause at both ends. A changing neighbouring field never changes this cell's phase. */
    public static float scrollOffset(int textWidth, int width, double elapsedTicks) {
        int overflow = textWidth - width;
        if (overflow <= 0) return 0;
        double travel = overflow / .65;
        double phase = Math.max(0, elapsedTicks) % (40 + travel);
        return (float)Math.clamp((phase - 20) * .65, 0, overflow);
    }
    private static void cell(GlyphClip clip, MultiBufferSource buffers, String text, int x, int y, int width, int color, double elapsed) {
        var font = Minecraft.getInstance().font;
        text = text.replace('\n',' ').replace('\r',' ');
        if (text.indexOf('§') >= 0) text = net.minecraft.ChatFormatting.stripFormatting(text);
        clip.left = x; clip.right = x + width;
        clip.top = y - 3; clip.bottom = y + 12;
        float offset = scrollOffset(font.width(text), width, elapsed);
        font.drawInBatch(text, x - offset, y, color, false, LOCAL, type -> {
            clip.out = buffers.getBuffer(type);
            return clip;
        }, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
    }
    /** Clip ordinary, upright font quads in LCD coordinates before the panel's arbitrary world transform. */
    private static final class GlyphClip implements VertexConsumer {
        final Matrix4f transform;
        VertexConsumer out;
        float left, right, top, bottom;
        float x0, y0, x1, y1, u0, v0, u1, v1, z;
        int index, color;
        GlyphClip(Matrix4f transform) { this.transform = transform; }
        public VertexConsumer addVertex(float x, float y, float z) {
            if (index == 0) { x0 = x; y0 = y; this.z = z; }
            if (index == 2) { x1 = x; y1 = y; }
            return this;
        }
        public VertexConsumer setColor(int r, int g, int b, int a) {
            color = a << 24 | r << 16 | g << 8 | b;
            return this;
        }
        public VertexConsumer setUv(float u, float v) {
            if (index == 0) { u0 = u; v0 = v; }
            if (index == 2) { u1 = u; v1 = v; }
            return this;
        }
        // Vanilla's font supplies packed light last for each vertex.
        public VertexConsumer setUv2(int u, int v) {
            if (++index == 4) { index = 0; emit(); }
            return this;
        }
        public VertexConsumer setUv1(int u, int v) { return this; }
        public VertexConsumer setNormal(float x, float y, float z) { return this; }
        private void emit() {
            float l = Math.max(left, x0), r = Math.min(right, x1), t = Math.max(top, y0), b = Math.min(bottom, y1);
            if (l >= r || t >= b) return;
            float du = (u1-u0)/(x1-x0), dv = (v1-v0)/(y1-y0);
            float ul = u0 + (l-x0)*du, ur = u0 + (r-x0)*du, vt = v0 + (t-y0)*dv, vb = v0 + (b-y0)*dv;
            vertex(l, t, ul, vt); vertex(l, b, ul, vb); vertex(r, b, ur, vb); vertex(r, t, ur, vt);
        }
        private void vertex(float x, float y, float u, float v) {
            out.addVertex(transform, x, y, z).setColor(color).setUv(u, v).setLight(LightTexture.FULL_BRIGHT);
        }
    }
}
