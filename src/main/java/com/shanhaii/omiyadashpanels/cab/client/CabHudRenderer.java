package com.shanhaii.omiyadashpanels.cab.client;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.math.Axis;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.index.ReverserPreloadedModels;
import com.shanhaii.dashpanels.reverser.content.client.IncandescentLamps;
import com.shanhaii.omiyadashpanels.cab.CabTelemetry;
import com.shanhaii.omiyadashpanels.cab.CabBindings;
import com.shanhaii.dashpanels.reverser.content.electronic.DisplayTextureManager;
import com.mojang.blaze3d.platform.InputConstants;
import moth.boxxed.panels.api.registry.ModulesRegistry;
import moth.boxxed.panels.util.PreLoadedModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.DyeColor;
import org.joml.*;
import java.util.*;
import java.lang.Math;

/** Orthographic views of the real baked meshes. No world/module renderer is invoked from the GUI. */
public final class CabHudRenderer {
    public static final int WIDTH = 104, HEIGHT = 112;
    public static final int NAVIGATION_HEIGHT = 64;
    public static final int DYNAMICS_WIDTH = 288, DYNAMICS_HEIGHT = 216;
    public static int width(String key) {
        return key.equals("system/train_dynamics") ? DYNAMICS_WIDTH : key.equals("system/timetable") ? 220 : WIDTH;
    }
    /** Keep render bounds and editor hitboxes identical, including temporarily unavailable system rows. */
    public static int height(String key) {
        return switch (key) {
            case "system/train_dynamics" -> DYNAMICS_HEIGHT;
            case "system/clock", "system/ats", "system/parking", "system/next_station", "system/signal" -> NAVIGATION_HEIGHT;
            default -> HEIGHT;
        };
    }
    private static com.mojang.blaze3d.pipeline.TextureTarget fadedModel;
    private static final Map<String, Motion> MOTIONS = new HashMap<>();
    private static final Map<String, Frame> FRAMES = new HashMap<>();
    private record Part(PreLoadedModel model, Matrix4f transform, float brightness,float alpha,boolean bulb) {}
    private record Frame(Object bakedIdentity, float x, float y, float scale) {}
    private static final class Motion {
        float angle, first, second; long time;
        Motion(CabTelemetry.Appearance a) { angle = a.angle(); first = a.first(); second = a.second(); time = System.nanoTime(); }
        CabTelemetry.Appearance sample(CabTelemetry.Appearance a) {
            long now = System.nanoTime();
            float blend = (float) (1 - Math.exp(-Math.min(.25, (now - time) / 1e9) * 16));
            time = now;
            angle += (a.angle() - angle) * blend;
            first += (a.first() - first) * blend;
            second += (a.second() - second) * blend;
            return new CabTelemetry.Appearance(a.type(), a.black(), angle, first, second, a.present(), a.ready(), a.active(), a.detail(), a.diameter(), a.rectangleLength(), a.rectangleWidth(), a.flashHz());
        }
    }
    public static void clear() { MOTIONS.clear(); }
    public static void retain(Collection<CabTelemetry.Row> rows) {
        Set<String> keys = new HashSet<>(); rows.forEach(r -> keys.add(r.key())); MOTIONS.keySet().retainAll(keys);
    }
    public static void draw(GuiGraphics g, CabTelemetry.Row row, boolean editor, boolean selected) {
        draw(g, row, new CabBindings.Widget(0, 0, 1, false), editor, selected);
    }
    public static void draw(GuiGraphics g, CabTelemetry.Row row, CabBindings.Widget widget, boolean editor, boolean selected) {
        var font = Minecraft.getInstance().font;
        int height = height(row.key());
        if (editor) {
            g.fill(0, 0, width(row.key()), height, selected ? 0x50232B2B : 0x20191D1B);
            g.renderOutline(0, 0, width(row.key()), height, selected ? 0xFFFFCC77 : 0x605F7067);
        }
        if (row.key().equals("system/train_dynamics")) {
            TrainDynamicsWidgetRenderer.draw(g, CabHud.data.cab());
            return;
        }
        g.pose().pushPose();g.pose().translate((width(row.key())-WIDTH)/2,0,0);
        centered(g, row.name(), 1, 0xFFE0E1D6);
        g.pose().popPose();
        if (row.display() != null) {
            g.pose().pushPose();
            g.pose().translate(0, 16, 1);
            g.pose().scale(WIDTH / (float)DeskDisplayRenderer.WIDTH, WIDTH / (float)DeskDisplayRenderer.WIDTH, 1);
            DeskDisplayRenderer.hud(g, row.display(), DeskDisplayRenderer.now());
            g.pose().popPose();
            return;
        }
        if(row.appearance().type().getPath().startsWith("navigation_")) {
            if (height == NAVIGATION_HEIGHT) {
                compactNavigation(g, row, widget);
                return;
            }
            int w=width(row.key());
            g.fill(2,17,w-2,height-4,0xb018211d);
            g.renderOutline(2,17,w-4,height-21,0xff637967);
            var lines=font.split(row.state(),w-12);
            float scale=Math.min(1,(height-29f)/Math.max(1,lines.size()*11));
            g.pose().pushPose();g.pose().translate(6,22,0);g.pose().scale(scale,scale,1);
            int y=0;for(var line:lines){g.drawString(font,line,0,y,0xffe9e5d3,false);y+=11;}
            g.pose().popPose();
            return;
        }
        var a = MOTIONS.computeIfAbsent(row.key(), k -> new Motion(row.appearance())).sample(row.appearance());
        List<Part> parts = scene(a,"hud:"+row.key());
        if (a.type().getPath().startsWith("electronic_display")) {
            var texture = row.imageUrl().isBlank() ? null : DisplayTextureManager.textureFor(row.imageUrl());
            g.fill(5, 19, WIDTH-5, 80, 0xff171d1a);
            g.renderOutline(4,18,WIDTH-8,63,0xff7a8178);
            if (texture != null) g.blit(texture, 7, 21, WIDTH-14, 57, 0, 0, 1, 1, 1, 1);
            else centered(g,row.imageUrl().isBlank()?"无图片信号":"图片加载中",46,0xffc7bc99);
        } else if (a.type().getPath().startsWith("instrument_") && !row.imageUrl().isEmpty()) {
            com.shanhaii.omiyadashpanels.instrument.client.InstrumentClient.hud(g, row);
        } else if (parts.isEmpty()) {
            var type = ModulesRegistry.MODULE_REGISTRY.get(a.type());
            if (type != null && type.associatedItem != null) {
                g.pose().pushPose(); g.pose().translate(28, 20, 0); g.pose().scale(3, 3, 1);
                g.renderItem(type.associatedItem.getDefaultInstance(), 0, 0); g.pose().popPose();
            }
        } else renderModelImage(g,a,parts);
        // Small dark readout strips leave the view around each instrument unobstructed.
        if (row.readings().isEmpty()) centered(g, row.state().getString(), 91, a.ready() ? 0xFFF3E4C0 : 0xFFFFBA70);
        else {
            int line = 0;
            for (var r : row.readings()) {
                if (line == 2) break;
                String text = formatted(r,widget);
                centered(g, text, 82 + line * 11, !r.available() ? 0xffd4a164 : line == 0 && row.readings().size() == 2 ? 0xFFFF9C8B : 0xFFF3EBDD);
                line++;
            }
        }
        if (!row.keyHints().isEmpty()) {
            String keys = a.type().getPath().startsWith("instrument_") ? DrivingHud.hints(row)
                    : row.keyHints().entrySet().stream().sorted(Map.Entry.comparingByKey()).limit(4)
                    .map(e -> InputConstants.Type.KEYSYM.getOrCreate(e.getValue()).getDisplayName().getString())
                    .collect(java.util.stream.Collectors.joining(" / "));
            centered(g, keys, 103, 0xffb1bdad);
        }
    }
    private static void compactNavigation(GuiGraphics g, CabTelemetry.Row row, CabBindings.Widget widget) {
        var font = Minecraft.getInstance().font;
        g.fill(2, 17, WIDTH-2, NAVIGATION_HEIGHT-3, 0xb018211d);
        g.renderOutline(2, 17, WIDTH-4, NAVIGATION_HEIGHT-20, 0xff637967);
        var lines = font.split(row.state(), WIDTH-12);
        boolean reading = !row.readings().isEmpty();
        // A station may contain its name, planned time and ETA. Fit all lines above the distance.
        float scale = Math.min(1, (reading ? 28f : 34f) / Math.max(1, lines.size()*11-2));
        g.pose().pushPose();
        g.pose().translate(6, 23, 0);
        g.pose().scale(scale, scale, 1);
        int y = 0;
        for (var line : lines) {
            g.drawString(font, line, 0, y, row.appearance().ready()?0xffe9e5d3:0xffc8a96b, false);
            y += 11;
        }
        g.pose().popPose();
        if (reading) {
            var r = row.readings().getFirst();
            centered(g, formatted(r, widget), 51, r.value()<0?0xffffae77:0xffd8f0cf);
        }
    }
    private static String formatted(CabTelemetry.Reading r, CabBindings.Widget w) {
        String value = !r.available() || !Double.isFinite(r.value()) ? "—" : java.math.BigDecimal.valueOf(r.value())
                .setScale(w.decimals(),java.math.RoundingMode.HALF_UP).toPlainString();
        String result=w.format().replace("{channel}",r.channel()).replace("{value}",value).replace("{unit}",r.unit()).trim();
        return r.available()?result:result+(r.ageTicks()<0?" 未连接":" 数据过期");
    }
    private static void centered(GuiGraphics g, String text, int y, int color) {
        var font = Minecraft.getInstance().font;
        // Fit the entire value/unit instead of silently truncating a measurement.
        float scale = Math.min(1, 98f / Math.max(1, font.width(text)));
        int w = (int) Math.ceil(font.width(text) * scale), left = (WIDTH - w) / 2;
        g.fill(left - 2, y - 1, left + w + 2, y + 9, 0x80111310);
        // NeoForge reserves 200 Z units per HUD layer; 210 clips at the topmost
        // layer in large modpacks, although it still works in the editor Screen.
        g.pose().pushPose(); g.pose().translate(left, y, 180); g.pose().scale(scale, scale, 1);
        g.drawString(font, text, 0, 0, color, true); g.pose().popPose();
    }
    private static void render(GuiGraphics g, CabTelemetry.Appearance a, List<Part> parts) {
        Matrix4f camera = camera(a.type().getPath());
        Frame frame = frame(a, parts, camera);
        g.flush();
        Lighting.setupForFlatItems();
        g.pose().pushPose();
        try {
            g.pose().translate(WIDTH / 2f, 47, 100);
            g.pose().scale(frame.scale, -frame.scale, frame.scale);
            g.pose().translate(-frame.x, -frame.y, 0);
            g.pose().mulPose(camera);
            renderParts(g, parts, a);
            g.flush();
        } finally {
            g.pose().popPose(); Lighting.setupFor3DItems();
        }
    }
    private static void renderParts(GuiGraphics g, List<Part> parts, CabTelemetry.Appearance appearance) {
        DyeColor color = switch (appearance.type().getPath()) {
            case "round_red_light", "round_white_light", "red_rotor_light" ->
                    appearance.detail() > 0 ? DyeColor.byId(appearance.detail() - 1) : null;
            default -> null;
        };
        for (Part part : parts) {
            g.pose().pushPose();
            g.pose().mulPose(part.transform);
            g.pose().scale(16, 16, 16);
            boolean translucent = part.bulb || part.model == ReverserPreloadedModels.RED_ROTOR_SHADE;
            if (color == null) {
                IncandescentLamps.draw(part.model, g.pose(), g.bufferSource(), LightTexture.FULL_BRIGHT,
                        part.alpha, part.brightness, translucent);
            } else {
                IncandescentLamps.draw(ReverserPreloadedModels.lampMaterial(part.model, color),
                        g.pose(), g.bufferSource(), LightTexture.FULL_BRIGHT, part.alpha, part.brightness, translucent);
            }
            g.pose().popPose();
        }
    }
    /** Keep all model depth inside one HUD layer and fade only the finished opaque image. */
    private static void renderModelImage(GuiGraphics g,CabTelemetry.Appearance a,List<Part> parts){
        var mc=Minecraft.getInstance();g.flush();
        if(fadedModel==null){fadedModel=new com.mojang.blaze3d.pipeline.TextureTarget(WIDTH*4,HEIGHT*4,true,Minecraft.ON_OSX);fadedModel.setClearColor(0,0,0,0);}
        var projection=new Matrix4f(com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix());
        var sorting=com.mojang.blaze3d.systems.RenderSystem.getVertexSorting();
        float[] color=com.mojang.blaze3d.systems.RenderSystem.getShaderColor().clone();
        boolean scissor=org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_SCISSOR_TEST);
        int[] clip=new int[4];org.lwjgl.opengl.GL11.glGetIntegerv(org.lwjgl.opengl.GL11.GL_SCISSOR_BOX,clip);
        var modelView=com.mojang.blaze3d.systems.RenderSystem.getModelViewStack();modelView.pushMatrix();
        try{
            com.mojang.blaze3d.systems.RenderSystem.disableScissor();fadedModel.clear(Minecraft.ON_OSX);fadedModel.bindWrite(true);
            com.mojang.blaze3d.systems.RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0,WIDTH,HEIGHT,0,-1000,1000),com.mojang.blaze3d.vertex.VertexSorting.ORTHOGRAPHIC_Z);
            modelView.identity();com.mojang.blaze3d.systems.RenderSystem.applyModelViewMatrix();
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1,1,1,1);
            render(new GuiGraphics(mc,g.bufferSource()),a,parts);
        }finally{
            mc.getMainRenderTarget().bindWrite(true);modelView.popMatrix();com.mojang.blaze3d.systems.RenderSystem.applyModelViewMatrix();
            com.mojang.blaze3d.systems.RenderSystem.setProjectionMatrix(projection,sorting);
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(color[0],color[1],color[2],color[3]);
            if(scissor)com.mojang.blaze3d.systems.RenderSystem.enableScissor(clip[0],clip[1],clip[2],clip[3]);
        }
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
        com.mojang.blaze3d.systems.RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        com.mojang.blaze3d.systems.RenderSystem.setShaderTexture(0,fadedModel.getColorTextureId());
        var vertices=com.mojang.blaze3d.vertex.Tesselator.getInstance().begin(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS,com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_TEX_COLOR);
        var matrix=g.pose().last().pose();
        vertices.addVertex(matrix,0,0,100).setUv(0,1).setColor(-1);vertices.addVertex(matrix,0,HEIGHT,100).setUv(0,0).setColor(-1);
        vertices.addVertex(matrix,WIDTH,HEIGHT,100).setUv(1,0).setColor(-1);vertices.addVertex(matrix,WIDTH,0,100).setUv(1,1).setColor(-1);
        com.mojang.blaze3d.vertex.BufferUploader.drawWithShader(vertices.buildOrThrow());
    }
    /** Fixed envelope across every handle position prevents widgets zooming as a lever moves. */
    private static Frame frame(CabTelemetry.Appearance a, List<Part> parts, Matrix4f camera) {
        Object identity = parts.getFirst().model.get();
        String key = a.type() + ":" + a.black();
        Frame cached = FRAMES.get(key);
        if (cached != null && cached.bakedIdentity == identity) return cached;
        float[] bounds = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY};
        String id = a.type().getPath();
        boolean moving = Set.of("multivalve", "singlevalve", "throttle", "electric_controller", "keyed_reverser",
                "reverser_controller", "m_brake_controller", "m_throttle_controller", "blackswitch").contains(id);
        for (int i = 0; i <= (moving ? 24 : 1); i++) {
            var sample = new CabTelemetry.Appearance(a.type(), a.black(), moving ? i * 15 - 90 : a.angle(),
                    i == 0 ? 0 : id.equals("brakepiston_right") ? 15 : 1, i == 0 ? 0 : 1, true, true, true, a.detail(), a.diameter(), a.rectangleLength(), a.rectangleWidth(), a.flashHz());
            for (Part part : scene(sample,null)) {
                if (part.model.get() == null) continue;
                Matrix4f transform = new Matrix4f(camera).mul(part.transform).scale(16);
                var random = RandomSource.create(42);
                for (int side = 0; side < 7; side++) {
                    random.setSeed(42);
                    for (var quad : part.model.get().getQuads(null, side == 6 ? null : Direction.values()[side], random)) {
                        int[] vertices = quad.getVertices(); int stride = vertices.length / 4;
                        for (int v = 0; v < 4; v++) {
                            Vector3f point = transform.transformPosition(new Vector3f(Float.intBitsToFloat(vertices[v * stride]),
                                    Float.intBitsToFloat(vertices[v * stride + 1]), Float.intBitsToFloat(vertices[v * stride + 2])));
                            bounds[0] = Math.min(bounds[0], point.x); bounds[1] = Math.min(bounds[1], point.y);
                            bounds[2] = Math.max(bounds[2], point.x); bounds[3] = Math.max(bounds[3], point.y);
                        }
                    }
                }
            }
        }
        Frame result = Float.isFinite(bounds[0]) ? new Frame(identity, (bounds[0] + bounds[2]) / 2,
                (bounds[1] + bounds[3]) / 2, Math.min(86 / Math.max(.1f, bounds[2] - bounds[0]), 66 / Math.max(.1f, bounds[3] - bounds[1])))
                : new Frame(identity, 0, 0, 1);
        FRAMES.put(key, result); return result;
    }
    private static Matrix4f camera(String id) {
        return switch (id) {
            // These dials use the world-facing model correction; the HUD must
            // turn the complete image (including both needles) upright.
            case "va_indicator", "vv_indicator", "aa_indicator" -> new Matrix4f().rotateZ((float) Math.PI).rotateX((float) Math.PI / 2);
            case "round_red_light", "round_white_light" -> new Matrix4f().rotateX((float) Math.PI / 2);
            case "multivalve", "singlevalve", "throttle", "electric_controller", "keyed_reverser", "reverser_controller" ->
                    new Matrix4f().rotateX((float) Math.toRadians(75));
            case "m_brake_controller", "m_throttle_controller", "blackswitch" ->
                    new Matrix4f().rotateX((float) Math.toRadians(25)).rotateY((float) Math.toRadians(-65));
            case "red_rotor_light", "brakepiston_right" -> new Matrix4f().rotateX((float) Math.toRadians(25)).rotateY((float) Math.toRadians(-25));
            default -> new Matrix4f();
        };
    }
    private static Matrix4f rotate(char axis, float degrees, float x, float y, float z) {
        return new Matrix4f().translate(x, y, z).rotate((axis == 'x' ? Axis.XP : axis == 'y' ? Axis.YP : Axis.ZP).rotationDegrees(degrees)).translate(-x, -y, -z);
    }
    private static void part(List<Part> parts, String name, boolean black, Matrix4f transform, float brightness) {
        PreLoadedModel model = PreLoadedModel.ALL_MODELS.get(ReverserAddon.path("block/" + name));
        if (model != null) parts.add(new Part(ReverserPreloadedModels.shellVariant(model, black), transform, brightness,1,false));
    }
    private static void bulb(List<Part> parts,String name,boolean black,Matrix4f transform,float glow){
        PreLoadedModel model=PreLoadedModel.ALL_MODELS.get(ReverserAddon.path("block/"+name));
        if(model!=null)parts.add(new Part(ReverserPreloadedModels.shellVariant(model,black),transform,1,glow,true));
    }
    private static Matrix4f lampScale(CabTelemetry.Appearance lamp) {
        float x = lamp.rectangleLength() > 0 ? lamp.rectangleLength()*16 : lamp.diameter();
        float z = lamp.rectangleWidth() > 0 ? lamp.rectangleWidth()*16 : lamp.diameter();
        return new Matrix4f().translate(1.25f / 16f, .25f / 16f, .75f / 16f)
                .scale(x, 1f, z)
                .translate(-1.25f / 16f, -.25f / 16f, -.75f / 16f);
    }
    private static void part(List<Part> parts, String name, boolean black) { part(parts, name, black, new Matrix4f(), 1); }
    private static float fraction(float value) { return Math.clamp(value, 0, 1); }
    private static float glow(String key,int channel,boolean active){return key==null?1:IncandescentLamps.sample(key,channel,active);}
    private static List<Part> scene(CabTelemetry.Appearance a,String key) {
        List<Part> p = new ArrayList<>();
        if (!a.type().getNamespace().equals(ReverserAddon.MOD_ID)) return p;
        String id = a.type().getPath(); boolean black = a.black();
        switch (id) {
            case "speedmeter", "dual_speedmeter", "bc_bp_pressure_meter", "mr_aui_pressure_meter" -> {
                String root = id.equals("bc_bp_pressure_meter") ? "pressure_bc_bp" : id.equals("mr_aui_pressure_meter") ? "pressure_mr_aui" : "speedmeter";
                part(p, root + "_base", black);
                part(p, root.equals("speedmeter") ? "speedmeter_base_glow" : root + "_glow", false, new Matrix4f().translate(0, 0, .01f), 1);
                if (!root.equals("speedmeter")) part(p, root + "_text", black, new Matrix4f().translate(0, 0, .02f), 1);
                part(p, root + "_ping", false, new Matrix4f().translate(0, 0, .02f).mul(rotate('z', -270 * fraction(a.first()), 1, 1, .25f)), 1);
                if (!id.equals("speedmeter")) part(p, root + "_ping_black", false,
                        new Matrix4f().translate(0, 0, .04f).mul(rotate('z', -270 * fraction(a.second()), 1, 1, .25f)), 1);
            }
            case "va_indicator", "vv_indicator", "aa_indicator" -> {
                Matrix4f dial = rotate('y', 180, 1, .25f, 1.5f);
                part(p, id + "_base", black, dial, 1); part(p, id + "_glow", false, dial, 1);
                for (int i = 0; i < 2; i++) {
                    boolean aa = id.equals("aa_indicator");
                    Matrix4f needle = aa ? new Matrix4f(dial) : new Matrix4f();
                    // VA/VV needle meshes face the opposite way to AA. After
                    // orienting the HUD upright, their _aping mesh is on the
                    // left (V/V1), while _vping is on the right (A/V2).
                    boolean firstChannel = aa ? i == 0 : i == 1;
                    float travel = 2.5f * fraction(firstChannel ? a.first() : a.second());
                    needle.translate(0, .005f, aa ? 2.5f - travel : -2.5f + travel);
                    part(p, id + (i == 0 ? "_vping" : "_aping"), false, needle, 1);
                }
            }
            case "multivalve", "singlevalve" -> {
                part(p, id + "_base", false);
                if (a.present()) part(p, id + "_controller", false,
                        new Matrix4f().translate(0, a.ready() ? 0 : 1, 0).mul(rotate('y', a.angle(), 1.5f, 2, 1.5f)), 1);
            }
            case "throttle" -> {
                part(p, "throttle_base", false);
                Matrix4f handle = rotate('y', a.angle(), 6.5f, .75f, 3.5f);
                part(p, "throttle_controller", false, handle, 1);
                part(p, "throttle_locker", false, new Matrix4f(handle).mul(rotate('y', a.second(), 2.075f, 2.025f, 3.175f)), 1);
            }
            case "electric_controller" -> {
                part(p, id + "_base", false);
                part(p, id + "_handle", false, rotate('y', a.angle(), 1.5f, .5f, 1.5f), 1);
            }
            case "m_brake_controller", "m_throttle_controller" -> {
                part(p, "m_controller_base", false);
                part(p, id.equals("m_brake_controller") ? "m_brake_handle" : "m_throttle_handle", false,
                        rotate('x', a.angle(), 7.5f, .5f, 1.5f), 1);
            }
            case "keyed_reverser", "reverser_controller" -> {
                part(p, "reverser_base", false);
                if (a.present()) part(p, "reverser_controller", false, rotate('y', a.angle(), .5f, .5f, 2.5f), 1);
            }
            case "blackswitch" -> {
                part(p, "blackswitch_base", false);
                part(p, "blackswitch_switch", false, rotate('x', a.angle(), 0, 0, 1), 1);
            }
            case "ats_confirm", "ats_stop" -> {
                part(p, id + "_base", black);
                part(p, id + "_button", false, new Matrix4f().translate(0, 0, a.active() ? -.1f : 0), a.active() ? 1 : .8f);
            }
            case "soundbox" -> {
                part(p, "soundbox_base", black);
                for (int i = 1; i <= 4; i++) part(p, "soundbox_button_00" + i, false,
                        new Matrix4f().translate(0, 0, (a.detail() & (1 << (i - 1))) == 0 ? 0 : -.1f), 1);
            }
            case "mr_indicator", "bd_indicator", "bp_indicator", "dc_indicator", "eb_indicator",
                    "fd_indicator", "hb_indicator", "ac_indicator", "bc_indicator" -> {
                part(p, id + "_base", black);
                var lens=new Matrix4f().translate(0,0,-.01f);
                float heat=glow(key,0,a.active());
                part(p,"mr_indicator_glow_white",black,lens,.2f);
                if(heat>.001f)bulb(p,"mr_indicator_glow",black,lens,heat);
            }
            case "round_red_light", "round_white_light" -> {
                var mc = net.minecraft.client.Minecraft.getInstance();
                double ticks = (mc.level == null ? 0D : (double)mc.level.getGameTime()) + mc.getTimer().getGameTimeDeltaPartialTick(false);
                float brightness = key != null && a.flashHz() > 0
                        ? (a.active() && com.shanhaii.dashpanels.reverser.content.RoundLightModule.flashOn(ticks, a.flashHz()) ? 1 : 0)
                        : glow(key,0,a.active());
                String lens = a.rectangleLength() > 0 ? "rect_light" : id.equals("round_red_light") ? "roundredlights" : "roundwhitelights";
                bulb(p, lens, false, lampScale(a), brightness);
            }
            case "train_control" -> {
                part(p, "train_control", false);
                for (int i = 0; i < 3; i++) {
                    String color = new String[]{"red", "yellow", "green"}[i];
                    boolean lit = a.detail() == (i == 0 ? 3 : i == 1 ? 1 : 2);
                    float heat=glow(key,i,lit);
                    part(p, "train_control_" + color, false,new Matrix4f(),.2f);
                    if(heat>.001f)bulb(p,"train_control_"+color+"_on",false,new Matrix4f(),heat);
                }
            }
            case "red_rotor_light" -> {
                part(p, "red_rotor_stand", false);
                float heat=glow(key,0,a.active());
                part(p, "red_rotor_core", false, new Matrix4f(),.15f);
                if(heat>.001f)bulb(p,"red_rotor_core_on",false,new Matrix4f(),heat);
                part(p, "red_rotor_shade", false,new Matrix4f(),.35f);
                // Keep world-space beams out of the HUD viewport.
            }
            case "brakepiston_right" -> {
                part(p, "brakepiston_base", false);
                float progress = fraction(a.first() / 15);
                part(p, "brakepiston_gear", false, new Matrix4f().translate(2 * progress, 0, 0), 1);
                part(p, "brakepiston_valve", false, rotate('y', 22.5f * progress, 12.25f, -.75f, 0), 1);
            }
            case "coupling_socket", "dual_coupling_socket" -> {
                String color = net.minecraft.world.item.DyeColor.byId(a.detail() & 15).getName();
                for (int i = 0; i < (id.startsWith("dual_") ? 2 : 1); i++) {
                    Matrix4f port = new Matrix4f().translate(i * 4, 0, 0);
                    part(p, "coupling_socket_base", false, port, 1);
                    if (a.first() > .5 && (a.detail() & (1 << (4 + i))) != 0)
                        part(p, "coupling_socket_plug_" + color, false, port, 1);
                    part(p, "coupling_socket_lid_" + color, false,
                            new Matrix4f(port).mul(rotate('x', -105 * fraction(a.first()), 1.5f, 2.9875f, .25f)), 1);
                }
            }
            default -> { }
        }
        return p;
    }
}
