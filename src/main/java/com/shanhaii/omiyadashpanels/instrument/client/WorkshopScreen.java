package com.shanhaii.omiyadashpanels.instrument.client;

import com.mojang.math.Axis;
import com.shanhaii.omiyadashpanels.instrument.*;
import com.shanhaii.omiyadashpanels.trainpack.VehiclePack;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import static com.shanhaii.omiyadashpanels.instrument.client.InstrumentClient.*;
import static java.nio.charset.StandardCharsets.UTF_8;

public final class WorkshopScreen extends Screen {
    private static final int TEXT = 0xffe3e7ef, MUTED = 0xff9eaab9, BLUE = 0xff7ec0ff, PANEL = 0xff202328;
    private static final String[] TABS = {"基本", "通道", "灯光", "区域", "文字"};
    private final BlockPos pos;
    private Instrument draft = new Instrument();
    private BbModelDefinition model;
    private byte[] bytes;
    private Path source;
    private long modified;
    private int ticks, left, right, tab, channel, lamp, box, scroll, listScroll, row, rows, listCount;
    private int mouseX, mouseY;
    private boolean hierarchy, sliding, orbit, playing;
    private String filter = "", loaded = "";
    String status = "拖入 .bbmodel 或仪表包 ZIP";
    private final Set<String> selected = new LinkedHashSet<>();
    private final double[] inputs = new double[16];
    private InstrumentView view = new InstrumentView();
    private final List<Hit> hits = new ArrayList<>();
    private final Deque<Project> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private EditBox edit;
    private Consumer<String> commit;
    private float pitch = 77, yaw = 8, zoom = 1;
    private record Project(Instrument definition, byte[] bytes, Path source, String hash) {}
    private record Hit(int x, int y, int width, int height, Runnable click) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + width && my >= y && my < y + height; }
    }
    @FunctionalInterface private interface Task { void run() throws Exception; }

    public static void open(BlockPos pos) {
        Minecraft.getInstance().setScreen(new WorkshopScreen(pos));
    }
    private WorkshopScreen(BlockPos pos) {
        super(Component.literal("仪表制作台"));
        this.pos = pos.immutable();
        refresh();
    }
    @Override protected void init() {
        left = Math.clamp(width / 5, 78, 175);
        right = width - Math.clamp(width / 4, 114, 215);
        edit = null;
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void removed() { if (model != null) model.close(); }
    private void attempt(Task task) {
        try { task.run(); }
        catch (Exception e) { status = Objects.toString(e.getMessage(), "输入无效"); }
    }
    private Project snapshot() { return new Project(draft.copy(), bytes, source, loaded); }
    private void remember() {
        undo.push(snapshot());
        selected.clear();
        while (undo.size() > 40) undo.removeLast();
        redo.clear();
        loaded = "";
    }
    private void history(Deque<Project> from, Deque<Project> to) {
        if (from.isEmpty()) return;
        attempt(() -> {
            var project = from.getFirst();
            var current = snapshot();
            if (project.bytes != bytes) setModel(project.bytes, project.source);
            to.push(current);
            draft = from.pop().definition;
            loaded = project.hash;
            resetSelection();
        });
    }
    private void resetSelection() {
        scroll = channel = lamp = box = 0;
        view = new InstrumentView();
        Arrays.fill(inputs, 0);
    }
    private void setModel(byte[] raw, Path file) throws IOException {
        long stamp = file == null || !Files.exists(file) ? 0 : Files.getLastModifiedTime(file).toMillis();
        var next = raw == null ? null : BbModelDefinition.parse(new String(raw, UTF_8));
        if (model != null) model.close();
        model = next;
        source = file;
        modified = stamp;
        bytes = raw;
        view = new InstrumentView();
    }
    private void load(InstrumentPack pack) throws IOException {
        if (pack == null) return;
        remember();
        setModel(pack.model(), null);
        draft = pack.definition().copy();
        loaded = pack.hash();
        resetSelection();
        status = draft.id + "  ·  " + loaded.substring(0, 12);
    }
    private void importFile(Path path) throws IOException {
        var name = path.getFileName().toString();
        if (name.toLowerCase(Locale.ROOT).endsWith(".bbmodel")) {
            var data = InstrumentPack.importModel(path);
            remember();
            setModel(data, path);
            if (draft.name.equals("新仪表")) {
                draft.name = name.substring(0, name.length() - 8);
                draft.id = "local:" + VehiclePack.hash(data).substring(0, 12);
            }
            hierarchy = true;
            listScroll = 0;
            status = "监视 BB 保存  ·  " + name;
        } else {
            var packs = InstrumentPack.decode(VehiclePack.readFile(path, VehiclePack.MAX_ZIP));
            InstrumentPack.install(GAME, packs);
            selected.clear();
            packs.forEach(pack -> library.put(pack.hash(), pack));
            load(packs.getFirst());
            packs.forEach(p -> selected.add(p.hash()));
            hierarchy = false;
            listScroll = 0;
            status = "本地已导入 " + packs.size() + " 个元件，点击安装同步到服务器";
        }
    }
    @Override public void onFilesDrop(List<Path> paths) {
        for (Path path : paths) attempt(() -> importFile(path));
    }
    private void choose() throws IOException {
        Files.createDirectories(HOME);
        try (var stack = MemoryStack.stackPush()) {
            var extensions = stack.pointers(stack.UTF8("*.bbmodel"), stack.UTF8("*.zip"));
            String file = TinyFileDialogs.tinyfd_openFileDialog("导入模型或仪表包", HOME.toString(), extensions, "Blockbench / ZIP", false);
            if (file != null) importFile(Path.of(file));
        }
    }
    private InstrumentPack pack() throws IOException {
        if (model == null) throw new IOException("请导入 BB 模型");
        for (var c : draft.channels) checkNode(c.visible);
        for (var l : draft.lamps) {
            checkNode(l.node);
            checkNode(l.surface);
        }
        if (!loaded.isEmpty() && library.containsKey(loaded)) return library.get(loaded);
        return InstrumentPack.create(draft, bytes);
    }
    private void checkNode(String key) throws IOException {
        if (!key.isBlank() && !model.hasAlias(key)) throw new IOException("模型缺少节点 " + key);
    }
    private List<InstrumentPack> selection() throws IOException {
        if (selected.isEmpty()) return List.of(pack());
        return selected.stream().map(library::get).filter(Objects::nonNull).toList();
    }
    private void save(boolean export) throws IOException {
        var packs = export ? selection() : List.of(pack());
        String name = export ? "instruments-" + System.currentTimeMillis() : "draft-" + packs.getFirst().hash().substring(0, 12);
        Path dir = HOME.resolve(export ? "exports" : "drafts");
        Files.createDirectories(dir);
        var target = dir.resolve(name + ".zip");
        Files.write(target, InstrumentPack.encode(name, packs));
        status = "已保存 " + dir.getFileName() + "/" + target.getFileName();
        if (export) Util.getPlatform().openPath(dir);
    }
    @Override public void tick() {
        if (++ticks % 12 == 0 && source != null && Files.isRegularFile(source)) attempt(() -> {
            if (Files.getLastModifiedTime(source).toMillis() != modified) {
                setModel(InstrumentPack.importModel(source), source);
                loaded = "";
                status = "已热载 " + source.getFileName();
            }
        });
        if (playing) inputs[channel] = .5 - .5 * Math.cos(ticks * Math.PI / 40);
    }
    private void button(GuiGraphics g, int x, int y, int w, String label, boolean active, Runnable action) {
        var hit = new Hit(x, y, w, 15, action);
        hits.add(hit);
        boolean hover = hit.contains(mouseX, mouseY);
        g.fill(x, y, x+w, y+15, hover ? 0xff404a56 : active ? 0xff28486a : 0xff2b2e34);
        label(g, label, x + 4, y + 4, w - 7, active ? BLUE : TEXT);
    }
    private void label(GuiGraphics g, String value, int x, int y, int w, int color) {
        if (w > 0) g.drawString(font, font.plainSubstrByWidth(value, w), x, y, color, false);
    }
    private void toolbar(GuiGraphics g) {
        int x = 4;
        String[] labels = {"新建","导入","存稿","撤销","重做","刷新","安装","导出","生成元件"};
        Task[] tasks = {
            () -> { remember(); setModel(null, null); draft = new Instrument(); resetSelection(); selected.clear(); },
            this::choose, () -> save(false), () -> history(undo, redo), () -> history(redo, undo),
            () -> { refresh(); if (source != null) setModel(InstrumentPack.importModel(source), source); status = "已刷新仪表库"; },
            () -> publish(pos, selection(), false), () -> save(true), () -> publish(pos, List.of(pack()), true)
        };
        for (int i = 0; i < tasks.length; i++) {
            int w = font.width(labels[i]) + 10;
            Task task = tasks[i];
            button(g, x, 3, w, labels[i], i == tasks.length - 1, () -> attempt(task));
            x += w + 2;
        }
        label(g, draft.name, x + 6, 7, width - x - 10, MUTED);
    }
    private void sidebar(GuiGraphics g) {
        int mid = left / 2;
        button(g, 3, 24, mid - 4, "元件库", !hierarchy, () -> { hierarchy = false; listScroll = 0; });
        button(g, mid + 1, 24, left - mid - 4, "骨骼", hierarchy, () -> { hierarchy = true; listScroll = 0; });
        listCount = 0;
        if (hierarchy) {
            if (model == null) return;
            for (var clip : model.animations()) entry(g, "▶ " + clip.name(), draft.channels.get(channel).clip.equals(clip.id()), () -> {
                remember(); draft.channels.get(channel).clip = clip.id(); tab = 1; scroll = 0;
                status = clip.unsupported().isBlank() ? clip.name() + "  ·  " + clip.seconds() + " s" : clip.unsupported();
            });
            for (var bone : model.nodes()) entry(g, bone.label(), false, () -> {
                remember();
                if (tab == 2 && !draft.lamps.isEmpty()) {
                    if (hasShiftDown()) draft.lamps.get(lamp).surface = bone.id();
                    else draft.lamps.get(lamp).node = bone.id();
                } else {
                    draft.channels.get(channel).visible = bone.id();
                    tab = 1;
                }
                status = bone.label() + "  ·  " + bone.id();
            });
            return;
        }
        button(g, 3, 42, left - 6, filter.isEmpty() ? "搜索…" : filter, false,
                () -> begin(3, 42, left - 6, filter, value -> { filter = value; listScroll = 0; }));
        for (var pack : library.values()) {
            var d = pack.definition();
            String key = pack.hash();
            if (!(d.name + d.id + d.author + d.category + key).toLowerCase(Locale.ROOT).contains(filter.toLowerCase(Locale.ROOT))) continue;
            String name = (selected.contains(key) ? "✓ " : server.contains(key) ? "● " : "○ ") + d.name + " " + d.version;
            entry(g, name, loaded.equals(key), () -> {
                if (hasControlDown()) { if (!selected.add(key)) selected.remove(key); }
                else { selected.clear(); attempt(() -> load(pack)); }
            });
        }
        button(g, 3, height - 34, left - 6, selected.isEmpty() ? "Ctrl 多选" : "清除选择 " + selected.size(), false, selected::clear);
    }
    private void entry(GuiGraphics g, String name, boolean active, Runnable task) {
        int y = (hierarchy ? 42 : 60) + (listCount++ - listScroll) * 16;
        if (y >= (hierarchy ? 42 : 60) && y < height - 50) button(g, 3, y, left - 6, name, active, task);
    }

    private void properties(GuiGraphics g) {
        int w = (width - right - 4) / TABS.length;
        for (int i = 0; i < TABS.length; i++) {
            int index = i;
            button(g, right + 2 + w*i, 24, w - 1, TABS[i], tab == i, () -> { tab = index; scroll = 0; });
        }
        row = 0;
        switch (tab) {
            case 0 -> fields(g, draft, "模板 template 名称 name 型号 id 版本 version 分类 category 作者 author 描述 description 宽度 width 高度 height 厚度 depth 比例 scale 偏移X x 偏移Y y 偏移Z z 俯仰 pitch 偏航 yaw 翻滚 roll 档位 outputs 回弹 spring 脉冲刻 pulseTicks 操作声 sound 循环声 loopSound");
            case 1 -> {
                select(g, draft.channels, channel, Instrument.Channel::new, v -> channel = v, 16);
                fields(g, draft.channels.get(channel), "名称 name 类型 type 信号源 source 最小 min 最大 max 动画 clip 驱动 mode 增益 gain 偏置 bias 起点 start 终点 end 平滑 smooth 阈值 threshold 速率 rate 条件号 condition 显隐 visible");
            }
            case 2 -> {
                select(g, draft.lamps, lamp, Instrument.Lamp::new, v -> lamp = v, 16);
                if (!draft.lamps.isEmpty()) fields(g, draft.lamps.get(lamp), "光型 kind 灯心 node 发光面 surface 颜色 color 通道号 channel 亮度 intensity 半径 radius 偏移X x 偏移Y y 偏移Z z 偏航 yaw 俯仰 pitch 锥角 cone 边长 area 渐变 fade 昼夜 daylight 跨车 external 辉光 bloom");
            }
            case 3 -> {
                select(g, draft.boxes, box, Instrument.Box::new, v -> box = v, 32);
                if (!draft.boxes.isEmpty()) fields(g, draft.boxes.get(box), "左 left 上 top 右 right 下 bottom 深度 depth 通道号 action");
            }
            case 4 -> fields(g, draft, "文字 text 字号 textSize 单位 showUnit 偏移X textX 偏移Y textY 偏移Z textZ");
        }
        rows = row;
        label(g, switch(tab) {
            case 1 -> "骨骼栏选择动画，编号从 0 开始";
            case 2 -> "点选灯心，Shift 选发光面";
            case 3 -> "通道 -1 用默认动作";
            case 4 -> "{0} 为首个通道读数";
            default -> "滚轮浏览 · 回车确认";
        }, right+4, height-29, width-right-6, MUTED);
    }
    private <T> void select(GuiGraphics g, List<T> list, int index, java.util.function.Supplier<T> make,
                            Consumer<Integer> choose, int limit) {
        row++;
        int w = (width - right - 4) / 4;
        button(g, right+2, 43, 2*w-1, list.isEmpty() ? "新增 →" : "#" + index + " / " + list.size(), true, () -> {
            if (!list.isEmpty()) choose.accept((index + 1) % list.size());
        });
        button(g, right+2+2*w, 43, w-1, "+", false, () -> {
            if (list.size() >= limit) return;
            remember();
            var item = make.get();
            if (item instanceof Instrument.Channel c) c.name = "CH" + list.size();
            list.add(item);
            choose.accept(list.size() - 1);
            scroll = 0;
        });
        button(g, right+2+3*w, 43, w-1, "−", false, () -> {
            if (list.isEmpty() || tab == 1 && list.size() == 1) return;
            remember();
            list.remove(index);
            if (tab == 1) {
                for (var c : draft.channels) c.condition = remap(c.condition, index, 0);
                for (var b : draft.boxes) b.action = remap(b.action, index, -1);
                for (var light : draft.lamps) light.channel = remap(light.channel, index, -1);
            }
            choose.accept(Math.max(0, index-1));
            scroll = 0;
        });
    }
    private int remap(int value, int removed, int fallback) {
        return value > removed ? value-1 : value == removed ? fallback : value;
    }
    private void fields(GuiGraphics g, Object owner, String pairs) {
        String[] keys = pairs.split(" ");
        for (int i = 0; i < keys.length; i += 2) {
            int y = 43 + (row++ - scroll) * 17;
            if (y < (tab >= 1 && tab <= 3 ? 60 : 43) || y > height-50) continue;
            int x = right + Math.min(53, (width-right)*2/5);
            label(g, keys[i], right + 5, y + 4, x-right-6, MUTED);
            try {
                Field field = owner.getClass().getField(keys[i+1]);
                Object value = field.get(owner);
                String raw = value.toString();
                String shown = value instanceof Boolean b ? b ? "开启" : "关闭"
                        : value instanceof Instrument.Template t ? t.label : raw;
                int w = width-x-4;
                button(g, x, y, w, shown.isEmpty() ? "—" : shown, false, () -> {
                    if (value instanceof Boolean b) assign(owner, field, !b);
                    else if (value instanceof Enum<?> e) {
                        var options = e.getDeclaringClass().getEnumConstants();
                        assign(owner, field, options[Math.floorMod(e.ordinal() + (hasShiftDown() ? -1 : 1), options.length)]);
                    } else begin(x, y, w, raw, text -> {
                        Object next = text;
                        if (value instanceof Integer) next = Integer.parseInt(text.trim());
                        if (value instanceof Float) {
                            float f = Float.parseFloat(text.trim());
                            if (!Float.isFinite(f)) throw new IllegalArgumentException("请填写有限数值");
                            next = f;
                        }
                        assign(owner, field, next);
                    });
                });
            } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
        }
    }
    private void assign(Object owner, Field field, Object next) {
        attempt(() -> {
            remember();
            Object old = field.get(owner);
            field.set(owner, next);
            try {
                draft.validate();
            } catch (Exception e) {
                field.set(owner, old);
                undo.pop();
                throw e;
            }
            status = field.getName() + "  ·  " + next;
        });
    }
    private void begin(int x, int y, int w, String raw, Consumer<String> action) {
        edit = new EditBox(font, x, y, w, 15, Component.empty());
        edit.setMaxLength(1024);
        edit.setValue(raw);
        edit.setFocused(true);
        edit.setHighlightPos(0);
        commit = action;
    }
    private void endEdit() {
        if (edit == null) return;
        String raw = edit.getValue();
        edit = null;
        attempt(() -> commit.accept(raw));
    }
    private void viewport(GuiGraphics g, float partial) {
        int w = right-left, h = height-82;
        g.fill(left, 21, right, height-16, 0xff15181c);
        g.enableScissor(left, 21, right, height-59);
        int cx = left+w/2, cy = 21+h/2;
        for (int x = cx % 16; x < right; x += 16) g.vLine(x, 21, height-59, 0xff21252b);
        for (int y = cy % 16; y < height-59; y += 16) g.hLine(left, right, y, 0xff21252b);
        if (model != null) {
            var stack = g.pose();
            stack.pushPose();
            stack.translate(cx, cy, 150);
            float factor = zoom * .66f * Math.min(w * 16f / draft.width, h * 16f / draft.height);
            stack.scale(factor, -factor, factor);
            stack.mulPose(Axis.XP.rotationDegrees(pitch));
            stack.mulPose(Axis.YP.rotationDegrees(yaw));
            stack.translate(-draft.width/32f, 0, -draft.height/32f);
            view.sample(draft, model, ticks + partial, i -> inputs[i]);
            view.draw(stack, g.bufferSource(), LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            stack.popPose();
            g.flush();
        } else {
            button(g, cx - 36, cy-8, 72, "导入 BB 模型", true, () -> attempt(this::choose));
        }
        g.disableScissor();
        label(g, "3D   " + Math.round(zoom*100) + "%", left+6, 28, w-10, MUTED);
        int bottom = height-54;
        button(g, left+4, bottom, 32, playing ? "暂停" : "测试", playing, () -> playing = !playing);
        var c = draft.channels.get(channel);
        button(g, left+38, bottom, w-42, "#" + channel + "  " + c.name + "  "
                + String.format(Locale.ROOT,"%.2f", c.min + inputs[channel]*(c.max-c.min)), false,
                () -> channel = (channel+1) % draft.channels.size());
        int point = left + 9 + (int)((w-18)*inputs[channel]);
        g.fill(left+9, bottom+25, right-9, bottom+28, 0xff414750);
        g.fill(left+9, bottom+25, point, bottom+28, BLUE);
        g.fill(point-2, bottom+21, point+2, bottom+32, TEXT);
    }
    @Override public void render(GuiGraphics g, int x, int y, float partial) {
        hits.clear();
        mouseX = x;
        mouseY = y;
        g.fill(0, 0, width, height, PANEL);
        g.fill(0, 0, width, 21, 0xff17191c);
        toolbar(g);
        sidebar(g);
        properties(g);
        viewport(g, partial);
        g.fill(0, height-16, width, height, 0xff17191c);
        label(g, status, 6, height-12, width-10, BLUE);
        if (edit != null) edit.render(g, x, y, partial);
    }
    private void slider(double x) {
        playing = false;
        inputs[channel] = Math.clamp((x-left-9)/(right-left-18), 0, 1);
    }
    @Override public boolean mouseClicked(double x, double y, int btn) {
        if (edit != null && edit.isMouseOver(x, y)) return edit.mouseClicked(x, y, btn);
        endEdit();
        for (Hit h : hits) if (h.contains(x, y)) { h.click.run(); return true; }
        if (x >= left && x < right && y > 20 && y < height - 16) {
            if (y >= height - 37) { sliding = true; slider(x); }
            else if (btn == 1) { pitch = 77; yaw = 8; zoom = 1; }
            else orbit = true;
            return true;
        }
        return false;
    }
    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (sliding) slider(x);
        if (orbit) { yaw += (float)dx; pitch += (float)dy; }
        return sliding || orbit;
    }
    @Override public boolean mouseReleased(double x, double y, int b) {
        sliding = orbit = false;
        return true;
    }
    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        endEdit();
        int delta = (int)Math.signum(vertical);
        if (x < left) listScroll = Math.clamp(listScroll-delta, 0, Math.max(0,listCount-Math.max(1,(height-105)/16)));
        else if (x >= right) scroll = Math.clamp(scroll-delta, 0, Math.max(0,rows-Math.max(1,(height-85)/17)));
        else zoom = Math.clamp(zoom * (float)Math.pow(1.12,vertical), .01f, 30);
        return true;
    }
    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (edit != null) {
            if (key == 256) edit = null;
            else if (key == 257 || key == 335) endEdit();
            else edit.keyPressed(key, scan, mods);
            return true;
        }
        if (hasControlDown()) {
            if (key == 90) history(undo, redo);
            else if (key == 89) history(redo, undo);
            else if (key == 83) attempt(() -> save(false));
            else return super.keyPressed(key, scan, mods);
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }
    @Override public boolean charTyped(char ch, int mods) { return edit != null && edit.charTyped(ch, mods); }
}
