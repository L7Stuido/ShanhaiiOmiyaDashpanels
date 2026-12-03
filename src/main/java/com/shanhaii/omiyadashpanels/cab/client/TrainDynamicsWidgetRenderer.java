package com.shanhaii.omiyadashpanels.cab.client;

import com.shanhaii.dashpanels.reverser.content.TrainDynamicsPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import java.util.*;

/** High-resolution four-channel time history chart for the editable cab HUD. */
public final class TrainDynamicsWidgetRenderer {
    private record Metric(String label, int color, int field) { }
    private static final Metric[] METRICS = {
            new Metric("牵引", 0xffffad62, 0), new Metric("阻力", 0xffd5bb76, 1),
            new Metric("制动", 0xff7cb9f1, 2), new Metric("速度", 0xff8de0ac, 3)
    };
    private static final int LEFT = 85, RIGHT = 281, ROW_HEIGHT = 36;

    private TrainDynamicsWidgetRenderer() { }

    public static void draw(GuiGraphics graphics, UUID cab) {
        var font = Minecraft.getInstance().font;
        graphics.fill(1, 14, CabHudRenderer.DYNAMICS_WIDTH - 1, CabHudRenderer.DYNAMICS_HEIGHT - 4, 0xb018211d);
        graphics.renderOutline(1, 14, CabHudRenderer.DYNAMICS_WIDTH - 2, CabHudRenderer.DYNAMICS_HEIGHT - 18, 0xff637967);
        graphics.drawString(font, "全列纵向 · 12秒 · 力 kN · 速度 km/h", 4, 3, 0xffe0e1d6, false);
        List<TrainDynamicsPackets.Frame> frames = TrainDynamicsClient.history(cab);
        TrainDynamicsPackets.Frame latest = frames.isEmpty() ? null : frames.getLast();
        if (latest == null || latest.cars().isEmpty()) {
            graphics.drawString(font, latest == null ? "等待总控数据" : latest.status(), 6, 91, 0xffc8a96b, false);
            return;
        }

        long startTick = latest.tick() - 240;
        frames = frames.stream().filter(frame -> frame.tick() >= startTick).toList();
        List<Map<UUID, TrainDynamicsPackets.Car>> carHistory = new ArrayList<>(frames.size());
        for (TrainDynamicsPackets.Frame frame : frames) {
            Map<UUID, TrainDynamicsPackets.Car> byBody = new HashMap<>();
            frame.cars().forEach(car -> byBody.put(car.body(), car));
            carHistory.add(byBody);
        }

        for (int index = 0; index < METRICS.length; index++) {
            drawMetric(graphics, frames, carHistory, latest, METRICS[index], 20 + index * ROW_HEIGHT,
                    startTick, latest.tick());
        }
        drawTimeAxis(graphics);
        String count = latest.cars().size() + "/" + latest.consistSize() + (latest.truncated() ? "节以上" : "节");
        graphics.drawString(font, font.plainSubstrByWidth(count, CabHudRenderer.DYNAMICS_WIDTH - 10), 5, 194, 0xffc4d0c5, false);
        graphics.drawString(font, "颜色区分车厢 · 阻力为估算", 87, 194, 0xffaab9ae, false);
    }

    private static void drawMetric(GuiGraphics graphics, List<TrainDynamicsPackets.Frame> frames,
                                   List<Map<UUID, TrainDynamicsPackets.Car>> carHistory,
                                   TrainDynamicsPackets.Frame latest, Metric metric, int top,
                                   long startTick, long endTick) {
        var font = Minecraft.getInstance().font;
        int bottom = top + 30;
        int plotWidth = RIGHT - LEFT;
        int graphTop = top + 9;
        int graphBottom = bottom - 2;
        double maximum = maximum(frames, metric.field());
        graphics.drawString(font, metric.label(), 4, top + 4, metric.color(), false);
        graphics.fill(LEFT - 1, graphTop, RIGHT + 1, graphBottom + 1, 0x68101814);

        for (int tick = 0; tick <= 2; tick++) {
            double proportion = tick / 2.0;
            int y = graphBottom - (int) (proportion * (graphBottom - graphTop));
            int labelWidth = font.width(axisValue(maximum * proportion));
            graphics.drawString(font, axisValue(maximum * proportion), LEFT - 7 - labelWidth, y - 3, 0xffc2cec4, false);
            graphics.fill(LEFT, y, RIGHT, y + 1, tick == 0 ? 0xff657369 : 0xff39443e);
        }
        graphics.fill(LEFT, graphTop, LEFT + 1, graphBottom + 1, 0xff8e9c91);

        for (TrainDynamicsPackets.Car car : latest.cars()) {
            Integer previousX = null, previousY = null;
            for (int frameIndex = 0; frameIndex < frames.size(); frameIndex++) {
                TrainDynamicsPackets.Frame frame = frames.get(frameIndex);
                TrainDynamicsPackets.Car sample = carHistory.get(frameIndex).get(car.body());
                double value = value(sample, metric.field());
                if (!Double.isFinite(value)) continue;
                int x = LEFT + (int) ((frame.tick() - startTick) * (double) plotWidth / 240.0);
                int y = graphBottom - (int) (Math.clamp(value / maximum, 0, 1) * (graphBottom - graphTop));
                if (previousX != null && x > previousX) line(graphics, previousX, previousY, x, y, color(car.order()));
                previousX = x;
                previousY = y;
            }
        }
    }

    private static void drawTimeAxis(GuiGraphics graphics) {
        var font = Minecraft.getInstance().font;
        int y = 170;
        for (int seconds = 0; seconds <= 12; seconds += 3) {
            int x = RIGHT - (int) (seconds * 20.0 * (RIGHT - LEFT) / 240.0);
            graphics.fill(x, 20, x + 1, y - 3, 0x303e4a42);
            String label = seconds == 0 ? "现在" : "-" + seconds + "s";
            graphics.drawString(font, label, x - font.width(label) / 2, y, 0xffaebbb1, false);
        }
    }

    private static String axisValue(double value) {
        return value >= 100 ? String.format(Locale.ROOT, "%.0f", value)
                : String.format(Locale.ROOT, "%.1f", value);
    }

    private static double maximum(List<TrainDynamicsPackets.Frame> frames, int field) {
        double max = 0;
        for (var frame : frames) for (var car : frame.cars()) {
            double reading = value(car, field);
            if (Double.isFinite(reading)) max = Math.max(max, reading);
        }
        return Math.max(1, max * 1.1);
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
}
