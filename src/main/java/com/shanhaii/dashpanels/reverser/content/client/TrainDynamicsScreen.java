package com.shanhaii.dashpanels.reverser.content.client;

import com.shanhaii.dashpanels.reverser.content.TrainDynamicsPackets;
import com.shanhaii.omiyadashpanels.cab.client.TrainDynamicsClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** Four time-aligned per-car traces opened from the total-controller monitor. */
public final class TrainDynamicsScreen extends Screen {
    private record Metric(String name, String unit, int field, int color) { }
    private static final Metric[] METRICS = {
            new Metric("牵引力", "kN", 0, 0xffffad62), new Metric("运行阻力（估算）", "kN", 1, 0xffd5bb76),
            new Metric("制动力", "kN", 2, 0xff7cb9f1), new Metric("速度", "km/h", 3, 0xff8de0ac)
    };

    private final UUID token;
    private final TrainControlScreen parent;
    private int left, top, panelWidth, panelHeight, ticks, carScroll, tableTop;

    public TrainDynamicsScreen(UUID token, TrainControlScreen parent) {
        super(Component.literal("全列纵向动态调试"));
        this.token = token;
        this.parent = parent;
    }

    @Override protected void init() {
        panelWidth = Math.min(1080, width - 16);
        panelHeight = Math.min(680, height - 16);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose())
                .bounds(left + panelWidth - 68, top + panelHeight - 26, 60, 20).build());
    }

    @Override public void tick() {
        super.tick();
        if (minecraft == null || minecraft.player == null || minecraft.level == null) {
            onClose();
            return;
        }
        if (++ticks % 2 == 0 && minecraft.getConnection() != null)
            PacketDistributor.sendToServer(new TrainDynamicsPackets.Query(token));
    }

    @Override public void onClose() {
        if (minecraft != null) {
            parent.returnFromDynamics();
            minecraft.setScreen(parent);
        }
    }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partial) { }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        graphics.fill(0, 0, width, height, 0xb012171c);
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xff20272d);
        graphics.fill(left, top, left + panelWidth, top + 26, 0xff303e49);
        graphics.drawString(font, title, left + 9, top + 8, 0xffffffff, false);

        List<TrainDynamicsPackets.Frame> frames = TrainDynamicsClient.history(token);
        TrainDynamicsPackets.Frame latest = frames.isEmpty() ? null : frames.getLast();
        graphics.drawString(font, "横轴：服务器时间 · 10 Hz · 最近 30 秒",
                left + 9, top + 32, 0xffc6d2d8, false);
        if (latest == null) {
            graphics.drawString(font, "等待总控遥测…", left + 14, top + 62, 0xffffc378, false);
            super.render(graphics, mouseX, mouseY, partial);
            return;
        }
        graphics.drawString(font, latest.status() + " · 编组 " + latest.consistSize() + " 节",
                left + 9, top + 45, 0xffb8c7d1, false);

        long startTick = latest.tick() - 600;
        List<TrainDynamicsPackets.Frame> visibleFrames = frames.stream().filter(frame -> frame.tick() >= startTick).toList();
        Map<Long, Map<UUID, TrainDynamicsPackets.Car>> carHistory = new HashMap<>();
        for (TrainDynamicsPackets.Frame frame : visibleFrames) {
            Map<UUID, TrainDynamicsPackets.Car> byBody = new HashMap<>();
            frame.cars().forEach(car -> byBody.put(car.body(), car));
            carHistory.put(frame.tick(), byBody);
        }
        int chartTop = top + 60;
        int chartAreaHeight = Math.max(184, panelHeight - 190);
        int chartHeight = Math.max(46, chartAreaHeight / METRICS.length);
        int plotLeft = left + 94;
        int plotRight = left + panelWidth - 18;
        for (int i = 0; i < METRICS.length; i++) {
            int y = chartTop + i * chartHeight;
            drawChart(graphics, visibleFrames, carHistory, latest, METRICS[i], plotLeft, plotRight, y,
                    chartHeight - 9, latest.tick());
        }

        tableTop = chartTop + chartHeight * METRICS.length + 2;
        drawCarTable(graphics, latest, tableTop);
        super.render(graphics, mouseX, mouseY, partial);
    }

    private void drawChart(GuiGraphics graphics, List<TrainDynamicsPackets.Frame> frames,
                           Map<Long, Map<UUID, TrainDynamicsPackets.Car>> carHistory,
                           TrainDynamicsPackets.Frame latest, Metric metric, int plotLeft, int plotRight,
                           int y, int chartHeight, long endTick) {
        int bottom = y + chartHeight - 20;
        int graphTop = y + 27;
        int plotWidth = Math.max(1, plotRight - plotLeft);
        double scale = maximum(frames, metric.field());
        graphics.fill(left + 7, y, left + panelWidth - 7, bottom + 16, 0xff252f35);
        graphics.drawString(font, metric.name(), left + 12, y + 5, metric.color(), false);
        graphics.drawString(font, metric.unit(), left + 12, y + 18, 0xffaebcc4, false);
        for (int step = 0; step <= 2; step++) {
            double fraction = step / 2.0;
            int gridY = bottom - (int) (fraction * (bottom - graphTop));
            String label = axisValue(scale * fraction);
            graphics.drawString(font, label, plotLeft - 8 - font.width(label), gridY - 3, 0xffc3ced3, false);
            graphics.fill(plotLeft, gridY, plotRight, gridY + 1, step == 0 ? 0xff647078 : 0xff39444b);
        }
        graphics.fill(plotLeft, graphTop, plotLeft + 1, bottom + 1, 0xff87959a);
        for (int seconds = 0; seconds <= 30; seconds += 10) {
            int x = plotRight - (int) (seconds * 20.0 * plotWidth / 600.0);
            if (x < plotLeft || x > plotRight) continue;
            graphics.fill(x, graphTop, x + 1, bottom + 1, 0xff39444b);
            String time = seconds == 0 ? "现在" : "-" + seconds + "s";
            graphics.drawString(font, time, x - font.width(time) / 2, bottom + 4, 0xffaebcc4, false);
        }

        for (TrainDynamicsPackets.Car car : latest.cars()) {
            Integer previousX = null, previousY = null;
            int lineColor = color(car.order());
            for (TrainDynamicsPackets.Frame frame : frames) {
                TrainDynamicsPackets.Car sample = carHistory.getOrDefault(frame.tick(), Map.of()).get(car.body());
                double value = value(sample, metric.field());
                if (!Double.isFinite(value)) continue;
                int x = plotRight - (int) ((endTick - frame.tick()) * (double) plotWidth / 600.0);
                int graphHeight = Math.max(1, bottom - graphTop);
                int pointY = bottom - (int) (Math.clamp(value / scale, 0, 1) * graphHeight);
                if (previousX != null && x > previousX) line(graphics, previousX, previousY, x, pointY, lineColor);
                previousX = x;
                previousY = pointY;
            }
        }
    }

    private static String axisValue(double value) {
        return value >= 100 ? String.format(Locale.ROOT, "%.0f", value)
                : String.format(Locale.ROOT, "%.1f", value);
    }

    private void drawCarTable(GuiGraphics graphics, TrainDynamicsPackets.Frame latest, int y) {
        int bottom = top + panelHeight - 31;
        graphics.drawString(font, "当前各车厢读数", left + 9, y + 2, 0xffe2e8e9, false);
        int firstColumn = left + 142;
        int columnGap = Math.max(78, (panelWidth - 190) / 4);
        String[] headings = {"牵引 kN", "阻力 kN", "制动 kN", "速度 km/h"};
        for (int column = 0; column < headings.length; column++)
            graphics.drawString(font, headings[column], firstColumn + column * columnGap, y + 2, 0xffaebcc4, false);
        int rowTop = y + 15;
        int rows = Math.max(0, (bottom - rowTop) / 13);
        int start = Math.clamp(carScroll, 0, Math.max(0, latest.cars().size() - rows));
        for (int i = 0; i < rows && i + start < latest.cars().size(); i++) {
            TrainDynamicsPackets.Car car = latest.cars().get(i + start);
            int rowY = rowTop + i * 13;
            graphics.fill(left + 8, rowY - 1, left + panelWidth - 8, rowY + 11,
                    i % 2 == 0 ? 0xff283239 : 0xff242d33);
            graphics.fill(left + 12, rowY + 3, left + 18, rowY + 9, color(car.order()));
            graphics.drawString(font, String.format(Locale.ROOT, "车厢 %02d", car.order() + 1), left + 24, rowY + 1, 0xffe4e9e9, false);
            graphics.drawString(font, reading(car.tractionKN(), car.forceAvailable()), firstColumn, rowY + 1, 0xffffbd84, false);
            graphics.drawString(font, reading(car.resistanceKN(), car.resistanceAvailable()), firstColumn + columnGap, rowY + 1, 0xffe1cf96, false);
            graphics.drawString(font, reading(car.brakeKN(), car.forceAvailable()), firstColumn + columnGap * 2, rowY + 1, 0xff9bc9f2, false);
            graphics.drawString(font, reading(car.speedKmh(), Double.isFinite(car.speedKmh())), firstColumn + columnGap * 3, rowY + 1, 0xffa3dfb5, false);
        }
        if (latest.cars().isEmpty()) graphics.drawString(font, "尚未采到车辆数据", left + 12, rowTop + 2, 0xffffc378, false);
    }

    private static String reading(double value, boolean available) {
        return available && Double.isFinite(value) ? String.format(Locale.ROOT, "%.2f", value) : "—";
    }

    private static double maximum(List<TrainDynamicsPackets.Frame> frames, int field) {
        double maximum = 0;
        for (TrainDynamicsPackets.Frame frame : frames) for (TrainDynamicsPackets.Car car : frame.cars()) {
            double value = value(car, field);
            if (Double.isFinite(value)) maximum = Math.max(maximum, value);
        }
        return Math.max(1, maximum * 1.1);
    }

    private static double value(TrainDynamicsPackets.Car car, int field) {
        if (car == null) return Double.NaN;
        return switch (field) {
            case 0 -> car.forceAvailable() ? car.tractionKN() : Double.NaN;
            case 1 -> car.resistanceAvailable() ? car.resistanceKN() : Double.NaN;
            case 2 -> car.forceAvailable() ? car.brakeKN() : Double.NaN;
            default -> car.speedKmh();
        };
    }

    private static int color(int order) {
        int[] palette = {0xffffb36a, 0xff80c9ff, 0xff9ce59e, 0xffe2a7ff,
                0xffff8f9a, 0xfff5dd76, 0xff8de0dc, 0xffb9b7ff};
        return palette[Math.floorMod(order, palette.length)];
    }

    private static void line(GuiGraphics graphics, int x0, int y0, int x1, int y1, int color) {
        int dx = Math.abs(x1 - x0), sx = x0 < x1 ? 1 : -1;
        int dy = -Math.abs(y1 - y0), sy = y0 < y1 ? 1 : -1, error = dx + dy;
        while (true) {
            graphics.fill(x0, y0, x0 + 1, y0 + 1, color);
            if (x0 == x1 && y0 == y1) break;
            int twice = 2 * error;
            if (twice >= dy) { error += dy; x0 += sx; }
            if (twice <= dx) { error += dx; y0 += sy; }
        }
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (y >= tableTop && vertical != 0) {
            carScroll = Math.max(0, carScroll - (int) Math.signum(vertical) * 3);
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override public boolean isPauseScreen() { return false; }
}
