package com.shanhaii.couplingsmoke;

import com.shanhaii.omiyadashpanels.cab.*;
import com.shanhaii.omiyadashpanels.cab.client.CabHudRenderer;
import net.minecraft.client.*;
import net.minecraft.client.gui.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import java.util.*;

@EventBusSubscriber(modid = "coupling_smoke", value = Dist.CLIENT)
public final class CabHudPreview {
    private static int ticks;
    private static boolean started, captured, layerCaptured, editorCaptured, compactCaptured, parkingCaptured;
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (Boolean.getBoolean("cableWorldPreview") || Boolean.getBoolean("pantographPreview") || Boolean.getBoolean("panelPickingPreview")) return;
        if (Boolean.getBoolean("vehiclePackPreview") || Boolean.getBoolean("bpEditorPreview") || Boolean.getBoolean("couplingPreview") || !Boolean.getBoolean("cabHudPreview") || Boolean.getBoolean("vehiclePreview") || Boolean.getBoolean("hudCleanupPreview") || Boolean.getBoolean("navigationHudPreview") || Boolean.getBoolean("lampPreview")) return;
        var mc = Minecraft.getInstance();
        if (!started && mc.screen != null && mc.getOverlay() == null) {
            mc.options.guiScale().set(2); mc.resizeDisplay();
            mc.setScreen(new Preview()); started = true;
        }
        if (started && mc.screen instanceof Preview && ++ticks > 40 && !captured) {
            captured = true;
            Screenshot.grab(mc.gameDirectory, "cab-hud-preview.png", mc.getMainRenderTarget(), message -> {
                System.out.println("HUD_PREVIEW " + message.getString());
                if(Boolean.getBoolean("electricalHudPreview")){mc.execute(mc::stop);return;}
                mc.execute(()->{((Preview)mc.screen).layerDepth=true;ticks=0;});
            });
        }
        if(captured && mc.screen instanceof Preview && ++ticks>80&&!layerCaptured){
            layerCaptured=true;Screenshot.grab(mc.gameDirectory,"cab-hud-layer-preview.png",mc.getMainRenderTarget(),message->{
                System.out.println("HUD_LAYER_PREVIEW "+message.getString());var rows=((Preview)mc.screen).rows;
                mc.execute(()->{var screen=CabEditorPreview.create(rows);mc.setScreen(screen);screen.mouseClicked(12,63,0);ticks=0;});
            });
        }
        if(layerCaptured && mc.screen instanceof CabEditorPreview && ++ticks>40&&!editorCaptured){
            editorCaptured=true;Screenshot.grab(mc.gameDirectory,"cab-editor-preview.png",mc.getMainRenderTarget(),message->{System.out.println("EDITOR_PREVIEW "+message.getString());mc.execute(()->{mc.options.guiScale().set(4);mc.resizeDisplay();ticks=0;});});
        }
        if(editorCaptured&&mc.screen instanceof CabEditorPreview&&++ticks>80&&!compactCaptured){compactCaptured=true;Screenshot.grab(mc.gameDirectory,"cab-editor-compact-preview.png",mc.getMainRenderTarget(),message->{System.out.println("COMPACT_EDITOR_PREVIEW "+message.getString());mc.execute(()->{mc.options.guiScale().set(2);mc.resizeDisplay();var screen=CabEditorPreview.parking();mc.setScreen(screen);screen.mouseClicked(12,63,0);screen.mouseScrolled(mc.getWindow().getGuiScaledWidth()-10,130,0,-9);ticks=0;});});}
        if(compactCaptured&&mc.screen instanceof CabEditorPreview&&++ticks>100&&!parkingCaptured){parkingCaptured=true;Screenshot.grab(mc.gameDirectory,"cab-parking-selector-preview.png",mc.getMainRenderTarget(),message->{System.out.println("PARKING_EDITOR_PREVIEW "+message.getString());mc.execute(mc::stop);});}
    }
    private static final class Preview extends Screen {
        final List<CabTelemetry.Row> rows = new ArrayList<>();
        boolean layerDepth;
        Preview() {
            super(Component.literal("HUD model rendering verification"));
            if(Boolean.getBoolean("electricalHudPreview")) {
                for(String id:List.of("va_indicator","vv_indicator","aa_indicator")) {
                    add(id,id.toUpperCase()+" / ZERO",false,0,0,0,"");
                    add(id,id.toUpperCase()+" / HALF",false,0,.5f,.5f,"");
                    add(id,id.toUpperCase()+" / FULL",true,0,1,1,"");
                    add(id,id.toUpperCase()+" / SPLIT",true,0,.25f,.75f,"");
                }
                return;
            }
            add("speedmeter", "SPEED / GREEN", false, 0, .4f, 0, "120 km/h");
            add("speedmeter", "SPEED / BLACK", true, 0, .7f, 0, "210 km/h");
            add("bc_bp_pressure_meter", "BC : BP", false, 0, .25f, .65f, "BC 125 / BP 325 kPa");
            add("mr_aui_pressure_meter", "MR : AUI", true, 0, .85f, .55f, "MR 850 / AUI 550 kPa");
            add("dual_speedmeter", "LEAD : EOT", true, 0, .8f, .7f, "400 / 350 kPa");
            add("va_indicator", "V : A", false, 0, .7f, .3f, "700 V / 12 A");
            add("vv_indicator", "V1 : V2", true, 0, .2f, .8f, "200 / 800 V");
            add("aa_indicator", "A1 : A2", false, 0, .4f, .9f, "16 / 36 A");
            add("multivalve", "AUTO / RELEASE", false, -90, 5, 0, "Release");
            add("multivalve", "AUTO / EMERGENCY", false, 45, 0, 0, "Emergency");
            add("singlevalve", "INDEP / LAP", false, -22.5f, 2, 0, "Lap");
            add("throttle", "THROTTLE", false, 9, 6, 0, "Power 6");
            add("m_brake_controller", "M BRAKE", false, 70, 7, 0, "Service 1");
            add("m_throttle_controller", "M THROTTLE", false, 20, 2, 0, "Power 2");
            add("keyed_reverser", "REVERSER", false, 45, 1, 0, "Forward");
            add("blackswitch", "SWITCH / ON", false, 90, 1, 0, "On");
            add("ats_confirm", "ATS CONFIRM", true, 0, 1, 0, "Pressed");
            add("soundbox", "SOUNDBOX", false, 0, 0, 0, "Sound 1");
            add("bc_indicator", "BC / ON", false, 0, 15, 0, "On");
            add("eb_indicator", "EB / OFF", true, 0, 0, 0, "Off");
            add("mr_indicator", "MR / ON", true, 0, 15, 0, "On");
            add("train_control", "TRAIN CONTROL", false, 0, 0, 0, "Transmitting");
            add("red_rotor_light", "ROTOR / ON", false, 0, 15, 0, "On");
            add("electric_controller", "ELECTRIC", false, 162, 9, 0, "Power 9");
        }
        void add(String id, String name, boolean black, float angle, float first, float second, String label) {
            var a = new CabTelemetry.Appearance(ResourceLocation.parse("reverser_addon:" + id), black, angle, first, second, true, true, first > 0, 2);
            List<CabTelemetry.Reading> readings = switch (id) {
                case "speedmeter" -> List.of(new CabTelemetry.Reading("", first * 300, "km/h", 0, 300));
                case "bc_bp_pressure_meter", "mr_aui_pressure_meter", "dual_speedmeter" -> List.of(
                        new CabTelemetry.Reading(id.equals("bc_bp_pressure_meter") ? "BC" : id.equals("mr_aui_pressure_meter") ? "MR" : "LEAD", first * 500, "kPa", 0, 500),
                        new CabTelemetry.Reading(id.equals("bc_bp_pressure_meter") ? "BP" : id.equals("mr_aui_pressure_meter") ? "AUI" : "EOT", second * 500, "kPa", 0, 500));
                case "va_indicator", "vv_indicator", "aa_indicator" -> List.of(
                        new CabTelemetry.Reading(id.equals("aa_indicator") ? "A1" : "V", first * 1000, id.equals("aa_indicator") ? "A" : "V", 0, 1000),
                        new CabTelemetry.Reading(id.equals("vv_indicator") ? "V2" : "A", second * 1000, id.equals("vv_indicator") ? "V" : "A", 0, 1000));
                default -> List.of();
            };
            rows.add(new CabTelemetry.Row(name, name, Component.literal(label), readings, a));
        }
        @Override public void renderBackground(GuiGraphics g, int x, int y, float tick) {}
        @Override public void render(GuiGraphics g, int x, int y, float tick) {
            var projection=new org.joml.Matrix4f(com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix());
            var sorting=com.mojang.blaze3d.systems.RenderSystem.getVertexSorting();
            var modelView=com.mojang.blaze3d.systems.RenderSystem.getModelViewStack();
            g.flush();modelView.pushMatrix();
            if(layerDepth){
                // Same remaining clip space as the final HUD layer when a modpack has >50 layers.
                com.mojang.blaze3d.systems.RenderSystem.setProjectionMatrix(new org.joml.Matrix4f().setOrtho(0,width,height,0,-200,20000),com.mojang.blaze3d.vertex.VertexSorting.ORTHOGRAPHIC_Z);
                modelView.identity();com.mojang.blaze3d.systems.RenderSystem.applyModelViewMatrix();
            }
            try {
            g.fill(0, 0, width, height, 0xFF333C36);
            g.drawString(font, Boolean.getBoolean("electricalHudPreview")?"1.1.90 / ELECTRICAL HUD / ZERO - HALF - FULL - SPLIT":layerDepth?"IN-GAME HUD LAYER DEPTH (200 UNITS)":"ACTUAL BAKED MODELS / ORTHOGRAPHIC HUD", 15, 8, 0xFFE0DCCF);
            for (int i = 0; i < rows.size(); i++) {
                int columns=Boolean.getBoolean("electricalHudPreview")?4:6;
                g.pose().pushPose(); g.pose().translate(12 + i % columns * 114, 28 + i / columns * 115, 0);
                CabHudRenderer.draw(g, rows.get(i), false, false); g.pose().popPose();
            }
            } finally {
                g.flush();modelView.popMatrix();com.mojang.blaze3d.systems.RenderSystem.applyModelViewMatrix();
                com.mojang.blaze3d.systems.RenderSystem.setProjectionMatrix(projection,sorting);
            }
        }
    }
}
