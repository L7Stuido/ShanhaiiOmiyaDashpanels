package com.shanhaii.omiyadashpanels.cab.client;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.omiyadashpanels.cab.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;
import java.util.*;

/** Shared, cab-specific layout. Coordinates are fractions of available viewport space. */
public final class CabHud {
    private static final KeyMapping EDIT = new KeyMapping("key.reverser_addon.hud", GLFW.GLFW_KEY_F8, "key.categories.reverser_addon");
    private static final KeyMapping DETAILS = new KeyMapping("key.reverser_addon.desk_details", GLFW.GLFW_KEY_F7, "key.categories.reverser_addon");
    private static int detailPage;
    static CabPackets.Data data;
    private static final Set<String> boundModules = new HashSet<>();
    public static boolean boundModule(java.util.UUID id) { return current() && boundModules.contains(id.toString()); }
    private static final Set<Integer> boundKeys = new HashSet<>();
    public static boolean bound(int key) { return boundKeys.contains(key); }
    static CabPackets.ParkingOptions parking;
    private static net.minecraft.client.multiplayer.ClientLevel dataLevel;
    private static long received;
    public static void register(IEventBus bus) {
        bus.addListener((RegisterKeyMappingsEvent e) -> {e.register(EDIT);e.register(DETAILS);});
        bus.addListener((RegisterGuiLayersEvent e) -> e.registerAboveAll(ReverserAddon.path("cab_hud"), (g, t) -> {
            var mc = Minecraft.getInstance();
            if (current() && mc.screen == null && !mc.options.hideGui) {
                draw(g, data.layout(), false, null);
                if (detailPage > 0) drawDetails(g);
            }
            com.shanhaii.omiyadashpanels.controls.client.OperationHud.render(g);
        }));
        com.shanhaii.dashpanels.reverser.content.TrainDynamicsPackets.clientHandler = TrainDynamicsClient::accept;
        CabPackets.clientHandler = p -> {
            if (data == null || !data.cab().equals(p.cab())) {
                if (data != null) TrainDynamicsClient.clear(data.cab());
                CabHudRenderer.clear();
                detailPage = 0;
            }
            boundKeys.clear();
            boundModules.clear();
            for (var row : p.rows()) {
                boundKeys.addAll(row.keyHints().values());
                int slash = row.key().indexOf('/');
                if (slash > 0) boundModules.add(row.key().substring(slash + 1));
            }
            CabHudRenderer.retain(p.rows());
            data = p;
            dataLevel = Minecraft.getInstance().level;
            received = System.nanoTime();
        };
        CabPackets.displayHandler = DeskDisplayRenderer::receive;
        CabPackets.parkingHandler=p->{if(data!=null&&data.cab().equals(p.cab()))parking=p;};
        CabPackets.deltaHandler = packet -> {
            var updated = packet.apply(data);
            if (updated == null) return;
            if (updated == data) received = System.nanoTime();
            else CabPackets.clientHandler.accept(updated);
        };
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> {
            DeskDisplayRenderer.tick(Minecraft.getInstance().level);
            while (DETAILS.consumeClick()) if (current() && Minecraft.getInstance().screen == null) {
                var latest = TrainDynamicsClient.latest(data.cab());
                int pages = latest == null ? 1 : Math.max(1,(latest.cars().size()+5)/6);
                detailPage = (detailPage+1) % (2 + pages + (DrivingHud.applies(data.rows()) ? 1 : 0));
            }
            while (EDIT.consumeClick()) if (current() && !DrivingHud.fireman(data.rows()) && Minecraft.getInstance().screen == null) Minecraft.getInstance().setScreen(new CabHudEditor());
            // The cab snapshot can arrive before the vanilla passenger packet.
            // Keep it for deltas until the session ends, but draw only while riding.
            if (!fresh()) clear();
        });
    }
    private static void drawDetails(GuiGraphics g) {
        boolean workshop = DrivingHud.applies(data.rows());
        if (workshop && detailPage == 1) {
            DeskDisplayRenderer.details(g, DrivingHud.shortcuts(data.rows()));
            return;
        }
        int page = detailPage - (workshop ? 1 : 0);
        var rows = new ArrayList<String>();
        var desk = data.rows().stream().map(CabTelemetry.Row::display).filter(Objects::nonNull).findFirst().orElse(null);
        if (page == 1) {
            rows.add("运行时刻表");
            if (desk != null) rows.add(desk.station()+" · 股道 "+desk.track()+" · "+desk.distance());
            data.rows().stream().filter(r->r.key().equals("system/timetable")).findFirst()
                    .ifPresent(r -> rows.addAll(r.state().getString().lines().toList()));
        } else {
            var latest = TrainDynamicsClient.latest(data.cab());
            if (latest == null || latest.cars().isEmpty()) rows.add("车辆状态 · 等待全列数据");
            else {
                int pages=(latest.cars().size()+5)/6;
                page = Math.min(page, pages + 1);
                int from = (page - 2) * 6;
                rows.add("车辆状态 "+(page-1)+"/"+pages+" · 共 "+latest.consistSize()+" 节");
                for (var c : latest.cars().subList(from,Math.min(from+6,latest.cars().size())))
                    rows.add((c.order()+1)+"车  BP "+reading(c.bpKpa())+"  BC "+reading(c.bcKpa())+" kPa  牵引 "+reading(c.tractionKN())+"  制动 "+reading(c.brakeKN())+" kN");
            }
        }
        DeskDisplayRenderer.details(g, rows);
    }
    private static String reading(double value) {
        return Double.isFinite(value) ? String.format(java.util.Locale.ROOT,"%.1f",value) : "—";
    }
    public static void clear() { boundKeys.clear(); boundModules.clear(); detailPage=0; if(data!=null)TrainDynamicsClient.clear(data.cab()); data = null; parking=null; dataLevel = null; CabHudRenderer.clear(); }
    private static boolean fresh() {
        var mc = Minecraft.getInstance();
        return data != null && mc.level != null && mc.level == dataLevel && mc.player != null
                && System.nanoTime() - received < 3_000_000_000L;
    }
    public static boolean current() {
        return fresh() && Minecraft.getInstance().player.isPassenger();
    }
    static CabBindings.Widget widget(Map<String, CabBindings.Widget> layout, String key, int index) {
        return layout.getOrDefault(key, layout.isEmpty() && !DrivingHud.applies(data.rows()) ? defaultWidget(index,key) : defaultWidget(index,key).visibility(true));
    }
    static CabBindings.Widget defaultWidget(int index,String key) {
        var window = Minecraft.getInstance().getWindow();
        int width = window.getGuiScaledWidth(), height = window.getGuiScaledHeight();
        double scale = Math.min(1, Math.max(.5, height / 500.0));
        int cardWidth = CabHudRenderer.width(key), cardHeight = CabHudRenderer.height(key);
        int columns = Math.max(1, (int) ((width - 16) / (cardWidth * scale + 6)));
        int row = index / columns;
        double x = 8 + (index % columns) * (cardWidth * scale + 6);
        double y = height - 10 - (row + 1) * (cardHeight * scale + 6);
        return new CabBindings.Widget(x / Math.max(1, width - cardWidth * scale),
                y / Math.max(1, height - cardHeight * scale), scale, row >= 2 || y < 36);
    }
    static int px(CabBindings.Widget w, int width, String key) { return (int) ((w.x() + (w.anchor() % 3) * .5) * Math.max(0, width - CabHudRenderer.width(key) * w.scale())); }
    static int px(CabBindings.Widget w, int width) { return px(w, width, ""); }
    static int py(CabBindings.Widget w, int height,String key) { return (int) ((w.y() + (w.anchor() / 3) * .5) * Math.max(0, height - CabHudRenderer.height(key) * w.scale())); }
    static CabBindings.Widget at(CabBindings.Widget w, double x, double y, int width, int height,String key) {
        return w.position(x / Math.max(1, width - CabHudRenderer.width(key) * w.scale()) - (w.anchor() % 3) * .5,
                y / Math.max(1, height - CabHudRenderer.height(key) * w.scale()) - (w.anchor() / 3) * .5);
    }
    static List<CabTelemetry.Row> ordered(Map<String, CabBindings.Widget> layout) {
        var rows = new ArrayList<>(data.rows());
        rows.sort(Comparator.comparingInt(r -> layout.getOrDefault(r.key(), defaultWidget(0,r.key())).layer()));
        return rows;
    }
    static void draw(GuiGraphics g, Map<String, CabBindings.Widget> layout, boolean editor, String selected) {
        if (layout.isEmpty() && DrivingHud.applies(data.rows())) {
            DrivingHud.draw(g, data.rows(), DETAILS.getTranslatedKeyMessage().getString());
            return;
        }
        for (var row : ordered(layout)) {
            var w = widget(layout, row.key(), data.rows().indexOf(row)); if (w.hidden()) continue;
            int x = px(w, g.guiWidth(), row.key()), y = py(w, g.guiHeight(),row.key());
            g.pose().pushPose(); g.pose().translate(x, y, 0); g.pose().scale((float) w.scale(), (float) w.scale(), 1);
            g.flush(); g.setColor(1, 1, 1, (float) w.opacity());
            try { CabHudRenderer.draw(g, row, w, editor, row.key().equals(selected)); }
            finally { g.flush(); g.setColor(1, 1, 1, 1); g.pose().popPose(); }
        }
    }
    private static Component text(String key) { return Component.translatable("hud.reverser_addon." + key); }
}
