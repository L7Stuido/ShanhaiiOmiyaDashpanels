package com.shanhaii.dashpanels.reverser.content.electronic;

import com.shanhaii.dashpanels.reverser.content.ElectronicDisplayModule;
import moth.boxxed.panels.network.packet.ConfigureModulePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Dedicated editor for image URLs, dimensions, ordering and redstone behavior. */
public final class ElectronicDisplayScreen extends Screen {
    private static final int WIDTH = 420;
    private static final int HEIGHT = 320;
    private static final int MAX_IMAGES = 16;
    private static final int MAX_URL_LENGTH = 100;
    private static final int VISIBLE_URL_ROWS = 7;
    private static final int URL_ROW_TOP = 124;
    private static final int PREVIEW_SIZE = 32;
    private static final int URL_FIELD_WIDTH = 260;

    private final ElectronicDisplayModule module;
    private final BlockPos pos;
    // Keep the size the editor opened with. A later server packet can replace
    // the client module while this screen is open, so this is deliberately not
    // read again when the configuration packet is assembled.
    private final double openedWidth;
    private final double openedHeight;
    private final List<UrlRow> urlRows = new ArrayList<>();
    private EditBox widthBox;
    private EditBox heightBox;
    private EditBox offsetXBox;
    private EditBox offsetYBox;
    private EditBox offsetZBox;
    private EditBox rotationXBox;
    private EditBox rotationYBox;
    private EditBox rotationZBox;
    private EditBox newUrlBox;
    private int urlScroll;

    private static final class UrlRow {
        private final EditBox box;
        private final Button up;
        private final Button down;
        private final Button delete;

        private UrlRow(EditBox box, Button up, Button down, Button delete) {
            this.box = box;
            this.up = up;
            this.down = down;
            this.delete = delete;
        }
    }

    public ElectronicDisplayScreen(ElectronicDisplayModule module, BlockPos pos) {
        super(Component.translatable("screen.reverser_addon.electronic_display"));
        this.module = module;
        this.pos = pos;
        this.openedWidth = module.widthConfig().get();
        this.openedHeight = module.heightConfig().get();
    }

    @Override
    protected void init() {
        int left = (this.width - WIDTH) / 2;
        int top = (this.height - HEIGHT) / 2;

        widthBox = new EditBox(this.font, left + 76, top + 24, 42, 18,
                Component.translatable("screen.reverser_addon.electronic_display.width"));
        widthBox.setValue(formatSize(module.widthConfig().get()));
        widthBox.setFilter(ElectronicDisplayScreen::isSizeValue);
        addRenderableWidget(widthBox);

        heightBox = new EditBox(this.font, left + 184, top + 24, 42, 18,
                Component.translatable("screen.reverser_addon.electronic_display.height"));
        heightBox.setValue(formatSize(module.heightConfig().get()));
        heightBox.setFilter(ElectronicDisplayScreen::isSizeValue);
        addRenderableWidget(heightBox);

        offsetXBox = vectorBox(left + 48, top + 48, module.offsetConfig().get().x());
        offsetYBox = vectorBox(left + 112, top + 48, module.offsetConfig().get().y());
        offsetZBox = vectorBox(left + 176, top + 48, module.offsetConfig().get().z());
        offsetXBox.setResponder(value -> previewVectorAxis(false, 0, value));
        offsetYBox.setResponder(value -> previewVectorAxis(false, 1, value));
        offsetZBox.setResponder(value -> previewVectorAxis(false, 2, value));
        addRenderableWidget(offsetXBox);
        addRenderableWidget(offsetYBox);
        addRenderableWidget(offsetZBox);

        rotationXBox = vectorBox(left + 48, top + 72, module.rotationConfig().get().x());
        rotationYBox = vectorBox(left + 112, top + 72, module.rotationConfig().get().y());
        rotationZBox = vectorBox(left + 176, top + 72, module.rotationConfig().get().z());
        rotationXBox.setResponder(value -> previewVectorAxis(true, 0, value));
        rotationYBox.setResponder(value -> previewVectorAxis(true, 1, value));
        rotationZBox.setResponder(value -> previewVectorAxis(true, 2, value));
        addRenderableWidget(rotationXBox);
        addRenderableWidget(rotationYBox);
        addRenderableWidget(rotationZBox);

        addRenderableWidget(Button.builder(directionText(), button -> {
            module.slideDirectionConfig().set(module.slideDirectionConfig().get()
                    == ElectronicDisplayModule.SlideDirection.HORIZONTAL
                    ? ElectronicDisplayModule.SlideDirection.VERTICAL
                    : ElectronicDisplayModule.SlideDirection.HORIZONTAL);
            button.setMessage(directionText());
        }).bounds(left + 240, top + 24, 108, 18).build());
        addRenderableWidget(Button.builder(orderText(), button -> {
            module.playbackOrderConfig().set(module.playbackOrderConfig().get()
                    == ElectronicDisplayModule.PlaybackOrder.NORMAL
                    ? ElectronicDisplayModule.PlaybackOrder.REVERSED
                    : ElectronicDisplayModule.PlaybackOrder.NORMAL);
            button.setMessage(orderText());
        }).bounds(left + 240, top + 48, 108, 18).build());
        addRenderableWidget(Button.builder(edgeText(), button -> {
            module.risingEdgeScrollConfig().set(!module.risingEdgeScrollConfig().get());
            button.setMessage(edgeText());
        }).bounds(left + 240, top + 72, 108, 18).build());
        addRenderableWidget(Button.builder(renderText(), button -> {
            module.emissiveRenderConfig().set(!module.emissiveRenderConfig().get());
            button.setMessage(renderText());
        }).bounds(left + 240, top + 96, 108, 18).build());

        for (String value : rawUrls()) {
            addUrlRow(value);
        }
        refreshUrlRows(left, top);

        newUrlBox = new EditBox(this.font, left + 8, top + HEIGHT - 42, URL_FIELD_WIDTH,
                18, Component.translatable("screen.reverser_addon.electronic_display.new_url"));
        newUrlBox.setMaxLength(MAX_URL_LENGTH);
        newUrlBox.setFilter(s -> s.length() <= MAX_URL_LENGTH);
        addRenderableWidget(newUrlBox);
        addRenderableWidget(Button.builder(Component.literal("+"), button -> {
            String value = newUrlBox.getValue().trim();
            int emptyRow = -1;
            for (int index = 0; index < urlRows.size(); index++) {
                if (urlRows.get(index).box.getValue().isBlank()) {
                    emptyRow = index;
                    break;
                }
            }
            if (isUrl(value) && (urlRows.size() < MAX_IMAGES || emptyRow >= 0)) {
                if (emptyRow >= 0) {
                    urlRows.get(emptyRow).box.setValue(value);
                } else {
                    addUrlRow(value);
                }
                urlScroll = Math.max(0, urlRows.size() - VISIBLE_URL_ROWS);
                refreshUrlRows(left, top);
                newUrlBox.setValue("");
            }
        }).bounds(left + 312, top + HEIGHT - 42, 28, 18).build());

        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose())
                .bounds(left + 344, top + HEIGHT - 42, 64, 18).build());
    }

    private void addUrlRow(String value) {
        EditBox box = new EditBox(this.font, 0, 0, URL_FIELD_WIDTH, 18,
                Component.translatable("screen.reverser_addon.electronic_display.url"));
        box.setMaxLength(MAX_URL_LENGTH);
        box.setValue(value);
        box.setFilter(s -> s.length() <= MAX_URL_LENGTH);
        int index = urlRows.size();
        Button up = Button.builder(Component.literal("^"), button -> moveUrl(index, -1))
                .bounds(0, 0, 22, 18).build();
        Button down = Button.builder(Component.literal("v"), button -> moveUrl(index, 1))
                .bounds(0, 0, 22, 18).build();
        Button delete = Button.builder(Component.literal("x"), button -> box.setValue(""))
                .bounds(0, 0, 40, 18).build();
        urlRows.add(new UrlRow(box, up, down, delete));
        addRenderableWidget(box);
        addRenderableWidget(up);
        addRenderableWidget(down);
        addRenderableWidget(delete);
    }

    private EditBox vectorBox(int x, int y, double value) {
        EditBox box = new EditBox(this.font, x, y, 48, 18, Component.literal("0.00"));
        box.setMaxLength(12);
        box.setValue(formatVectorValue(value));
        box.setFilter(ElectronicDisplayScreen::isVectorValue);
        return box;
    }

    private static boolean isVectorValue(String value) {
        return value.isEmpty() || value.equals("-") || value.equals(".") || value.equals("-.")
                || value.matches("-?\\d{0,8}(?:\\.\\d{0,2})?");
    }

    private static String formatVectorValue(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static double readVectorValue(EditBox box, double fallback) {
        try {
            double value = Double.parseDouble(box.getValue());
            if (Double.isFinite(value)) {
                return Math.round(value * 100.0) / 100.0;
            }
        } catch (NumberFormatException ignored) {
        }
        return fallback;
    }

    private void previewVectorAxis(boolean rotation, int axis, String text) {
        var config = rotation ? module.rotationConfig() : module.offsetConfig();
        Vec3 current = config.get();
        double value = readVectorValue(text, axis == 0 ? current.x() : axis == 1 ? current.y() : current.z());
        if ((axis == 0 ? current.x() : axis == 1 ? current.y() : current.z()) == value) {
            return;
        }
        config.set(axis == 0 ? new Vec3(value, current.y(), current.z())
                : axis == 1 ? new Vec3(current.x(), value, current.z())
                : new Vec3(current.x(), current.y(), value));
    }

    private static double readVectorValue(String text, double fallback) {
        try {
            double value = Double.parseDouble(text);
            if (Double.isFinite(value)) {
                return Math.round(value * 100.0) / 100.0;
            }
        } catch (NumberFormatException ignored) {
        }
        return fallback;
    }

    private void refreshUrlRows(int left, int top) {
        int maxScroll = Math.max(0, urlRows.size() - VISIBLE_URL_ROWS);
        urlScroll = Math.clamp(urlScroll, 0, maxScroll);
        for (int index = 0; index < urlRows.size(); index++) {
            UrlRow row = urlRows.get(index);
            boolean visible = index >= urlScroll && index < urlScroll + VISIBLE_URL_ROWS;
            row.box.visible = visible;
            row.up.visible = visible;
            row.down.visible = visible;
            row.delete.visible = visible;
            if (!visible) {
                continue;
            }
            int y = top + URL_ROW_TOP + (index - urlScroll) * 20;
            row.box.setX(left + 44);
            row.box.setY(y);
            row.up.setX(left + 312);
            row.up.setY(y);
            row.down.setX(left + 336);
            row.down.setY(y);
            row.delete.setX(left + 360);
            row.delete.setY(y);
        }
    }

    private void moveUrl(int index, int delta) {
        int target = index + delta;
        if (index < 0 || target < 0 || target >= urlRows.size()) {
            return;
        }
        String value = urlRows.get(index).box.getValue();
        urlRows.get(index).box.setValue(urlRows.get(target).box.getValue());
        urlRows.get(target).box.setValue(value);
    }

    private List<String> rawUrls() {
        return Arrays.stream(module.imageUrlsConfig().get().split("(?:\\R|,)"))
                .map(String::trim)
                .filter(this::isUrl)
                .limit(MAX_IMAGES)
                .toList();
    }

    private boolean isUrl(String value) {
        return value.length() <= MAX_URL_LENGTH
                && (value.startsWith("http://") || value.startsWith("https://"));
    }

    private Component directionText() {
        return Component.translatable("screen.reverser_addon.electronic_display.direction",
                module.slideDirectionConfig().get() == ElectronicDisplayModule.SlideDirection.HORIZONTAL
                        ? "LR" : "UD");
    }

    private Component orderText() {
        return Component.translatable("screen.reverser_addon.electronic_display.order",
                module.playbackOrderConfig().get() == ElectronicDisplayModule.PlaybackOrder.NORMAL
                        ? "1-2-3" : "3-2-1");
    }

    private Component edgeText() {
        return Component.translatable("screen.reverser_addon.electronic_display.trigger",
                module.risingEdgeScrollConfig().get() ? "pulse" : "level");
    }

    private Component renderText() {
        return Component.translatable("screen.reverser_addon.electronic_display.render",
                module.emissiveRenderConfig().get() ? "emissive" : "normal");
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int left = (this.width - WIDTH) / 2;
        int top = (this.height - HEIGHT) / 2;
        if (mouseX >= left && mouseX <= left + WIDTH
                && mouseY >= top + URL_ROW_TOP - 4 && mouseY <= top + HEIGHT - 50
                && urlRows.size() > VISIBLE_URL_ROWS && scrollY != 0) {
            urlScroll = Math.clamp(urlScroll - (int) Math.signum(scrollY),
                    0, urlRows.size() - VISIBLE_URL_ROWS);
            refreshUrlRows(left, top);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int left = (this.width - WIDTH) / 2;
        int top = (this.height - HEIGHT) / 2;
        graphics.fill(0, 0, this.width, this.height, 0xFF101418);
        graphics.fill(left, top, left + WIDTH, top + HEIGHT, 0xFF20252B);
        super.render(graphics, mouseX, mouseY, partialTick);
        renderUrlPreviews(graphics, left, top);
        graphics.drawString(this.font, this.title, left + 8, top + 8, 0xFFFFFF);
        graphics.drawString(this.font,
                Component.translatable("screen.reverser_addon.electronic_display.width"),
                left + 8, top + 29, 0xBFC7D5);
        graphics.drawString(this.font,
                Component.translatable("screen.reverser_addon.electronic_display.height"),
                left + 116, top + 29, 0xBFC7D5);
        graphics.drawString(this.font,
                Component.translatable("screen.reverser_addon.electronic_display.offset_short"),
                left + 8, top + 53, 0xBFC7D5);
        graphics.drawString(this.font, Component.literal("X"), left + 36, top + 53, 0xBFC7D5);
        graphics.drawString(this.font, Component.literal("Y"), left + 100, top + 53, 0xBFC7D5);
        graphics.drawString(this.font, Component.literal("Z"), left + 164, top + 53, 0xBFC7D5);
        graphics.drawString(this.font,
                Component.translatable("screen.reverser_addon.electronic_display.rotation_short"),
                left + 8, top + 77, 0xBFC7D5);
        graphics.drawString(this.font, Component.literal("X"), left + 36, top + 77, 0xBFC7D5);
        graphics.drawString(this.font, Component.literal("Y"), left + 100, top + 77, 0xBFC7D5);
        graphics.drawString(this.font, Component.literal("Z"), left + 164, top + 77, 0xBFC7D5);
        graphics.drawString(this.font,
                Component.translatable("screen.reverser_addon.electronic_display.urls"),
                left + 8, top + 108, 0xBFC7D5);
    }

    private void renderUrlPreviews(GuiGraphics graphics, int left, int top) {
        for (int index = urlScroll; index < Math.min(urlRows.size(), urlScroll + VISIBLE_URL_ROWS); index++) {
            UrlRow row = urlRows.get(index);
            int y = top + URL_ROW_TOP + (index - urlScroll) * 20;
            int previewY = y - 7;
            graphics.fill(left + 8, previewY, left + 8 + PREVIEW_SIZE, previewY + PREVIEW_SIZE, 0xFF0B0D0F);
            String url = row.box.getValue().trim();
            var texture = DisplayTextureManager.textureFor(url);
            if (texture != null) {
                graphics.blit(texture, left + 8, previewY, PREVIEW_SIZE, PREVIEW_SIZE,
                        0, 0, 1, 1, 1, 1);
            } else if (isUrl(url)) {
                graphics.blit(DisplayTextureManager.missingTexture(), left + 8, previewY,
                        PREVIEW_SIZE, PREVIEW_SIZE, 0, 0, 16, 16, 16, 16);
            }
            graphics.renderOutline(left + 8, previewY, PREVIEW_SIZE, PREVIEW_SIZE, 0xFF8A929B);
        }
    }

    @Override
    public void onClose() {
        Double requestedWidth = null;
        Double requestedHeight = null;
        try {
            double width = clampSize(Double.parseDouble(widthBox.getValue()), 1.0D, 16.0D);
            if (Double.compare(width, openedWidth) != 0) {
                requestedWidth = width;
            }
        } catch (NumberFormatException ignored) {
        }
        try {
            double height = clampSize(Double.parseDouble(heightBox.getValue()), 1.0D, 12.0D);
            if (Double.compare(height, openedHeight) != 0) {
                requestedHeight = height;
            }
        } catch (NumberFormatException ignored) {
        }

        Vec3 currentOffset = module.offsetConfig().get();
        module.offsetConfig().set(new Vec3(
                readVectorValue(offsetXBox, currentOffset.x()),
                readVectorValue(offsetYBox, currentOffset.y()),
                readVectorValue(offsetZBox, currentOffset.z())));
        Vec3 currentRotation = module.rotationConfig().get();
        module.rotationConfig().set(new Vec3(
                readVectorValue(rotationXBox, currentRotation.x()),
                readVectorValue(rotationYBox, currentRotation.y()),
                readVectorValue(rotationZBox, currentRotation.z())));

        String urls = urlRows.stream()
                .map(row -> row.box.getValue().trim())
                .filter(this::isUrl)
                .limit(MAX_IMAGES)
                .reduce((a, b) -> a + "\n" + b)
                .orElse("");
        module.imageUrlsConfig().set(urls);
        if (Minecraft.getInstance().level != null) {
            RegistryAccess registries = Minecraft.getInstance().level.registryAccess();
            Map<String, CompoundTag> config = new HashMap<>();
            for (var value : module.getConfig().getValues()) {
                // Size is layout state, unlike the visual settings edited by
                // this screen. Sending an unchanged client snapshot here can
                // overwrite a newer server size and cause the whole packet to
                // be rejected. Serialize an explicit user resize directly;
                // wait for the server BE update before changing local size.
                if ("width".equals(value.getId())) {
                    if (requestedWidth == null) {
                        continue;
                    }
                    CompoundTag tag = new CompoundTag();
                    tag.putDouble("value", requestedWidth);
                    config.put(value.getId(), tag);
                    continue;
                }
                if ("height".equals(value.getId())) {
                    if (requestedHeight == null) {
                        continue;
                    }
                    CompoundTag tag = new CompoundTag();
                    tag.putDouble("value", requestedHeight);
                    config.put(value.getId(), tag);
                    continue;
                }
                CompoundTag tag = new CompoundTag();
                value.save(tag, registries);
                config.put(value.getId(), tag);
            }
            PacketDistributor.sendToServer(new ConfigureModulePacket(pos, module.getName(), module.getPos().x,
                    module.getPos().y, config));
        }
        super.onClose();
    }

    private static boolean isSizeValue(String value) {
        return value.isEmpty() || value.matches("\\d{0,2}(?:\\.\\d{0,2})?");
    }

    private static double clampSize(double value, double min, double max) {
        if (!Double.isFinite(value)) {
            return min;
        }
        value = Math.clamp(value, min, max);
        return Math.round(value * 100.0D) / 100.0D;
    }

    private static String formatSize(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
