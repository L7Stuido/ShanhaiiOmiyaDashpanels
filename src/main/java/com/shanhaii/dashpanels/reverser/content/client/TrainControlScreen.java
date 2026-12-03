package com.shanhaii.dashpanels.reverser.content.client;

import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.content.TrainControlPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.UUID;
import static com.shanhaii.dashpanels.reverser.content.CouplingModuleStatus.text;

/** Read-only live monitor; all world lookup and matching information comes from the server. */
@EventBusSubscriber(modid = ReverserAddon.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class TrainControlScreen extends Screen {
    private final UUID token;
    private TrainControlPackets.Data data;
    private EditBox search;
    private Button previous, next, sourceButton, localButton, panelsButton, dynamicsButton;
    private final java.util.List<Button> disconnectButtons = new java.util.ArrayList<>();
    private int left, top, panelWidth, panelHeight, rows, page, generation, ticks;
    private boolean sourceTab;
    private boolean panelTab;
    private boolean keepSession;
    void vehicleReturn(boolean source){keepSession=false;sourceTab=source;panelTab=false;}

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {TrainControlPackets.clientHandler = TrainControlScreen::receive;
            com.shanhaii.dashpanels.reverser.traction.TractionPackets.clientSettings=TrainVehicleScreen::receive;});
    }
    private static void receive(TrainControlPackets.Data data) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        if (data.open()) mc.setScreen(new TrainControlScreen(data));
        else if (mc.screen instanceof TrainControlScreen screen && screen.token.equals(data.token())
                && screen.generation == data.generation()) {
            screen.data = data; screen.page = data.page(); screen.updateButtons();
        }
    }
    public TrainControlScreen(TrainControlPackets.Data data) {
        super(text("title")); this.data = data; token = data.token();
    }
    @Override protected void init() {
        String filter = search == null ? "" : search.getValue();
        panelWidth = Math.min(760, width - 16); panelHeight = Math.min(460, height - 16);
        left = (width - panelWidth) / 2; top = (height - panelHeight) / 2;
        rows = Math.clamp((panelHeight - 150) / 28, 1, TrainControlPackets.MAX_ROWS);
        localButton = addRenderableWidget(Button.builder(text("local_tab"), button -> selectTab(false))
                .bounds(left + 8, top + 61, 76, 20).build());
        sourceButton = addRenderableWidget(Button.builder(text("source_tab"), button -> selectTab(true))
                .bounds(left + 88, top + 61, 76, 20).build());
        panelsButton = addRenderableWidget(Button.builder(text("panels_tab"), button -> selectPanels())
                .bounds(left + 168, top + 61, 94, 20).build());
        addRenderableWidget(Button.builder(Component.literal("车辆参数 / 音效"),button->{keepSession=true;minecraft.setScreen(new TrainVehicleScreen(token,this));})
                .bounds(left+270,top+61,110,20).build());
        search = new EditBox(font, left + 388, top + 62, Math.max(30,panelWidth - 398), 18, text("search"));
        search.setMaxLength(128); search.setHint(text("search")); search.setValue(filter);
        search.setResponder(value -> { page = 0; changed(); }); addRenderableWidget(search);
        previous = addRenderableWidget(Button.builder(Component.literal("<"), button -> { page--; changed(); })
                .bounds(left + 8, top + panelHeight - 27, 30, 20).build());
        next = addRenderableWidget(Button.builder(Component.literal(">"), button -> { page++; changed(); })
                .bounds(left + 42, top + panelHeight - 27, 30, 20).build());
        dynamicsButton = addRenderableWidget(Button.builder(Component.literal("纵向调试"), button -> openDynamics())
                .bounds(left + panelWidth - 190, top + panelHeight - 27, 110, 20).build());
        disconnectButtons.clear();
        for (int i = 0; i < rows; i++) {
            int index = i;
            disconnectButtons.add(addRenderableWidget(Button.builder(text("disconnect"), button -> disconnect(index))
                    .bounds(left + panelWidth - 86, top + 108 + i * 28, 76, 20).build()));
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose())
                .bounds(left + panelWidth - 65, top + panelHeight - 27, 57, 20).build());
        page = 0; changed();
    }
    private void selectTab(boolean source) { sourceTab = source; panelTab = false; page = 0; changed(); }
    private void selectPanels() { panelTab = true; page = 0; changed(); }
    private void changed() { generation++; request(); updateButtons(); }
    private void request() {
        if (minecraft == null || minecraft.getConnection() == null || !data.valid()) return;
        PacketDistributor.sendToServer(new TrainControlPackets.Query(token, generation, sourceTab, page, rows,
                search == null ? "" : search.getValue(), false, panelTab));
        ticks = 0;
    }
    private boolean current() { return data.generation() == generation; }
    private void updateButtons() {
        if (previous == null) return;
        previous.active = data.valid() && page > 0;
        next.active = data.valid() && current() && (page + 1) * rows < data.total();
        dynamicsButton.active = data.valid() && current();
        localButton.active = (sourceTab || panelTab) && data.valid();
        sourceButton.active = (!sourceTab || panelTab) && data.valid() && !data.sourceLabel().isEmpty();
        panelsButton.active = !panelTab && data.valid();
        for (int i = 0; i < disconnectButtons.size(); i++) {
            Button button = disconnectButtons.get(i);
            button.visible = panelTab && current() && i < data.panelRows().size();
            button.active = panelTab && data.valid() && current() && i < data.panelRows().size();
        }
    }
    @Override public void tick() {
        super.tick();
        if (minecraft == null || minecraft.player == null || minecraft.level == null) { onClose(); return; }
        if (++ticks >= 10) request();
    }
    private int[] columns() {
        int w = panelWidth - 16;
        return new int[] {left + 8, left + 8 + w * 32 / 100, left + 8 + w * 55 / 100,
                left + 8 + w * 78 / 100, left + panelWidth - 8};
    }
    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        // This screen paints its own dimming layer and opaque panel below.
        // NeoForge calls this from super.render(), after our table was drawn;
        // the default blur would therefore blur the table but leave widgets sharp.
    }
    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        graphics.fill(0, 0, width, height, 0xB012171C);
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xFF20272D);
        graphics.fill(left, top, left + panelWidth, top + 25, 0xFF303E49);
        graphics.drawString(font, title, left + 9, top + 8, 0xFFFFFF, false);
        int statusColor = data.status() == 3 ? 0xFF5555 : data.status() == 2 ? 0x63F38B : (data.status() == 1 || data.status()==4) ? 0xFFE25A : 0xAAB4BC;
        Component status = Component.translatable("tooltip.reverser_addon.train_status." + data.status());
        graphics.drawString(font, status, left + panelWidth - font.width(status) - 9, top + 8, statusColor, false);
        clipped(graphics, text("local_label", data.localLabel()), left + 8, top + 30, panelWidth - 16, 0xCAD3D9);
        clipped(graphics, text("source_label", data.sourceLabel().isEmpty() ? text("no_transmitter") : data.sourceLabel(), data.vehicles()),
                left + 8, top + 44, panelWidth - 16, 0xCAD3D9);
        int[] cols = columns();
        graphics.fill(left + 7, top + 87, left + panelWidth - 7, top + 103, 0xFF35424B);
        String[] headers = {"name_type", sourceTab ? "source_state" : "local_state",
                sourceTab ? "local_peer" : "source_peer", "matching"};
        for (int i = 0; i < 4; i++) clipped(graphics, text(headers[i]), cols[i] + 3, top + 91, cols[i+1] - cols[i] - 6, 0xFFFFFF);
        if (!data.valid()) {
            clipped(graphics, text("expired"), left + 12, top + 118, panelWidth - 24, 0xFF8888);
        } else if (panelTab) {
            graphics.fill(left + 7, top + 87, left + panelWidth - 7, top + 103, 0xFF35424B);
            clipped(graphics, text("panel_name_header"), cols[0] + 3, top + 91, cols[2] - cols[0] - 6, 0xFFFFFF);
            clipped(graphics, text("panel_location_header"), cols[2] + 3, top + 91, cols[3] - cols[2] - 6, 0xFFFFFF);
            if (data.panelRows().isEmpty()) clipped(graphics, text("no_panels"), left + 12, top + 118, panelWidth - 24, 0xBBBBBB);
            for (int i = 0; i < data.panelRows().size(); i++) {
                var row = data.panelRows().get(i); int y = top + 105 + i * 28;
                graphics.fill(left + 7, y, left + panelWidth - 7, y + 27, i % 2 == 0 ? 0xFF283239 : 0xFF242D33);
                clipped(graphics, panelName(row), cols[0] + 3, y + 9, cols[2] - cols[0] - 6, 0xFFFFFF);
                clipped(graphics, Component.literal(row.location()), cols[2] + 3, y + 9, cols[3] - cols[2] - 6, 0xB5CFDF);
            }
        } else if (!current()) {
            graphics.drawString(font, text("loading"), left + 12, top + 118, 0xBBBBBB, false);
        } else if (data.rows().isEmpty()) {
            clipped(graphics, text(sourceTab && data.sourceLabel().isEmpty() ? "no_transmitter" : "empty"),
                    left + 12, top + 118, panelWidth - 24, 0xBBBBBB);
        } else {
            for (int i = 0; i < data.rows().size(); i++) {
                var row = data.rows().get(i); int y = top + 105 + i * 28;
                graphics.fill(left + 7, y, left + panelWidth - 7, y + 27, i % 2 == 0 ? 0xFF283239 : 0xFF242D33);
                boolean otherCab = row.match().equals("other_cab") || row.match().equals("standby");
                int nameColor = otherCab ? 0x77838B : 0xFFFFFF;
                int typeColor = otherCab ? 0x66727A : 0x96A8B5;
                int stateColor = otherCab ? 0x77838B : 0xE4E9EC;
                int peerColor = otherCab ? 0x66727A : 0xB5CFDF;
                clipped(graphics, Component.literal(row.name()), cols[0] + 3, y + 3, cols[1] - cols[0] - 6, nameColor);
                clipped(graphics, row.typeName(), cols[0] + 3, y + 15, cols[1] - cols[0] - 6, typeColor);
                clipped(graphics, row.state(), cols[1] + 3, y + 9, cols[2] - cols[1] - 6, stateColor);
                clipped(graphics, row.peer(), cols[2] + 3, y + 9, cols[3] - cols[2] - 6, peerColor);
                int matchColor = otherCab ? 0x77838B : row.match().equals("controlled") || row.match().equals("source") ? 0x78DB98 : 0xDFCB98;
                clipped(graphics, text(row.match()), cols[3] + 3, y + 9, cols[4] - cols[3] - 6, matchColor);
            }
        }
        clipped(graphics, text("footer", page + 1, Math.max(1, (data.total() + rows - 1) / rows), data.total()),
                left + 80, top + panelHeight - 21, panelWidth - 153, 0xB8C7D1);
        super.render(graphics, mouseX, mouseY, partial);
        if (current() && !panelTab && mouseX >= cols[0] && mouseX < cols[4]) {
            int index = (mouseY - top - 105) / 28;
            if (mouseY >= top + 105 && index >= 0 && index < data.rows().size()) {
                var row = data.rows().get(index);
                Component tooltip = Component.literal(row.name()).append(" · ").append(row.typeName())
                        .append("\n").append(text("location", row.location())).append("\n")
                        .append(text(sourceTab ? "source_state" : "local_state")).append(": ").append(row.state())
                        .append("\n").append(text(sourceTab ? "local_peer" : "source_peer")).append(": ").append(row.peer())
                        .append("\n").append(text(row.match()));
                graphics.renderTooltip(font, font.split(tooltip, Math.min(360, width - 30)), mouseX, mouseY);
            }
        }
        if (current() && panelTab && mouseX >= cols[0] && mouseX < cols[4]) {
            int index = (mouseY - top - 105) / 28;
            if (mouseY >= top + 105 && index >= 0 && index < data.panelRows().size()) {
                var row = data.panelRows().get(index);
                graphics.renderTooltip(font, Component.literal(panelName(row).getString()).append("\n").append(row.location()), mouseX, mouseY);
            }
        }
    }
    private void disconnect(int index) {
        if (!panelTab || !data.valid() || !current() || index < 0 || index >= data.panelRows().size()) return;
        PacketDistributor.sendToServer(new TrainControlPackets.Disconnect(token, generation, data.panelRows().get(index).id()));
    }
    private void openDynamics() {
        if (!data.valid() || !current()) return;
        keepSession = true;
        minecraft.setScreen(new TrainDynamicsScreen(token, this));
    }
    void returnFromDynamics() { keepSession = false; }
    private void clipped(GuiGraphics graphics, Component value, int x, int y, int maxWidth, int color) {
        String content = value.getString();
        if (font.width(content) > maxWidth) content = font.plainSubstrByWidth(content, Math.max(0, maxWidth - font.width("…"))) + "…";
        graphics.drawString(font, content, x, y, color, false);
    }
    private Component panelName(TrainControlPackets.Panel row) {
        return row.name().isBlank() ? text("default_panel_name") : Component.literal(row.name());
    }
    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical > 0 && previous.active) { page--; changed(); return true; }
        if (vertical < 0 && next.active) { page++; changed(); return true; }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }
    @Override public void removed() {
        if (!keepSession) {
            if (minecraft != null && minecraft.getConnection() != null)
                PacketDistributor.sendToServer(new TrainControlPackets.Query(token, generation, sourceTab, 0, 1, "", true, panelTab));
            com.shanhaii.omiyadashpanels.cab.client.TrainDynamicsClient.clear(token);
        }
        super.removed();
    }
    @Override public boolean isPauseScreen() { return false; }
}
