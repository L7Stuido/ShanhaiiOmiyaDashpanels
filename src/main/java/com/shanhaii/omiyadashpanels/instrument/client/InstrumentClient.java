package com.shanhaii.omiyadashpanels.instrument.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.shanhaii.omiyadashpanels.instrument.*;
import com.shanhaii.omiyadashpanels.api.VehicleWiperAccess;
import com.shanhaii.omiyadashpanels.controls.ControlPackets;
import dev.ryanhcode.sable.Sable;
import com.shanhaii.omiyadashpanels.instrument.WorkshopNetwork.*;
import moth.boxxed.panels.api.module.Module;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Main-thread index. Parse models lazily, release materials on disconnect and resource reload. */
public final class InstrumentClient {
    static final Path GAME = FMLPaths.GAMEDIR.get();
    static final Path HOME = GAME.resolve("omiya_instruments");
    static final Map<String, InstrumentPack> library = new LinkedHashMap<>();
    static final Set<String> server = new HashSet<>();
    private static final Set<String> missing = new LinkedHashSet<>();
    private static final Map<String, BbModelDefinition> loaded = new HashMap<>();
    private static final Set<String> failed = new HashSet<>();
    private static final Set<String> loading = new HashSet<>();
    // DashPanels may reconstruct module instances on each block-entity update.
    // Keep the visual timeline across these updates, scoped to this installed module.
    private record Mount(BlockPos pos, UUID module, String hash) {}
    private static final LinkedHashMap<Mount, InstrumentView> views = new LinkedHashMap<>(128, .75f, true);
    private static net.minecraft.client.multiplayer.ClientLevel world;
    private static final Map<String, InstrumentView> instruments = new HashMap<>();
    private static int revision;
    private static Transfer transfer;
    private static Outgoing upload;
    private static long tick, next;
    private static String requested = "";
    private static ControlPackets.CabResources cab;
    private static long cabReceived;

    private static void prepareCab(ControlPackets.CabResources offer) {
        cab = offer;
        cabReceived = tick;
        for (String hash : offer.hashes()) {
            if (!hash.matches("[a-f0-9]{64}")) {
                cab = null;
                return;
            }
            server.add(hash);
            if (!library.containsKey(hash) && !missing.contains(hash) && !load(hash)) missing.add(hash);
            failed.remove(hash);
        }
    }

    private static void checkCab() {
        var mc = Minecraft.getInstance();
        if (cab == null || mc.level == null) return;
        if (tick - cabReceived > 120) {
            cab = null;
            return;
        }
        var body = Sable.HELPER.getContaining(mc.level, cab.seat());
        if (body == null || !body.getUniqueId().equals(cab.body()) || !mc.player.isPassenger()) return;
        int ready = 0;
        for (String hash : cab.hashes()) {
            if (loaded.containsKey(hash)) ready++;
            else if (loading.size() < 2) model(hash);
        }
        if (ready == cab.hashes().size()) {
            PacketDistributor.sendToServer(new ControlPackets.CabReady(cab.body(), cab.request()));
            cab = null;
        } else if ((tick - cabReceived) % 20 == 0) {
            status("正在准备驾驶仪表 " + ready + "/" + cab.hashes().size());
        }
    }

    public static void register(IEventBus bus) {
        NeoForge.EVENT_BUS.addListener((RenderFrameEvent.Pre e) -> {
            var mc=Minecraft.getInstance();
            VehicleWiperAccess.beginFrame(mc.level,mc.getTimer().getGameTimeDeltaPartialTick(false),
                    System.nanoTime(),mc.isPaused());
        });
        ControlPackets.clientResourcesHandler = InstrumentClient::prepareCab;
        bus.addListener(InstrumentMaterials::register);
        bus.addListener((RegisterClientReloadListenersEvent e) -> e.registerReloadListener(
                (net.minecraft.server.packs.resources.ResourceManagerReloadListener) manager -> Minecraft.getInstance().execute(InstrumentClient::clearModels)));
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            VehicleWiperAccess.beginFrame(null,0,0,true);
            clearModels();
            cab = null;
            server.clear();
            missing.clear();
            library.clear();
            transfer = null;
            upload = null;
            requested = "";
            next = 0;
        });
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> {
            tick++;
            if (Minecraft.getInstance().player == null) return;
            checkCab();
            if (upload != null) {
                boolean complete = upload.sendBatch(PacketDistributor::sendToServer);
                if (Minecraft.getInstance().screen instanceof WorkshopScreen editor)
                    editor.status = complete ? "服务器正在安装仪表包…" : "上传仪表包 " + upload.percent() + "%";
                if (complete) upload = null;
            }
            if (tick < next || missing.isEmpty()) return;
            if (transfer != null && !transfer.expired()) return;
            requested = cab == null ? missing.iterator().next()
                    : cab.hashes().stream().filter(missing::contains).findFirst().orElseGet(() -> missing.iterator().next());
            PacketDistributor.sendToServer(new Packet(Action.FETCH, BlockPos.ZERO, requested));
            next = tick + 160;
        });
    }
    private static void clearModels() {
        revision++;
        loaded.values().forEach(BbModelDefinition::close);
        loaded.clear();
        loading.clear();
        failed.clear();
        views.clear();
        world = null;
        instruments.clear();
    }
    public static void refresh() {
        clearModels();
        for (String hash : WorkshopNetwork.hashes(GAME)) load(hash);
    }
    private static boolean load(String hash) {
        try {
            library.put(hash, InstrumentPack.load(GAME, hash));
            missing.remove(hash);
            return true;
        } catch (IOException e) { return false; }
    }
    static void status(String message) {
        var mc = Minecraft.getInstance();
        if (mc.screen instanceof WorkshopScreen editor) editor.status = Objects.toString(message, "仪表包无效");
        else if (mc.player != null) mc.player.displayClientMessage(Component.literal(message), true);
    }
    public static void receive(Packet p) {
        try {
            switch (p.action()) {
                case INDEX -> {
                    if (!p.key().matches("[a-f0-9]{64}")) return;
                    server.add(p.key());
                    if (!library.containsKey(p.key()) && !load(p.key())) missing.add(p.key());
                }
                case DOWNLOAD -> {
                    if (!p.key().equals(requested) || !server.contains(p.key())) return;
                    if (p.offset() == 0) transfer = new Transfer(p);
                    if (transfer == null) return;
                    var bytes = transfer.accept(p);
                    if (bytes == null) return;
                    transfer = null;
                    var packs = InstrumentPack.decode(bytes);
                    if (packs.size() != 1 || !packs.getFirst().hash().equals(requested)) throw new IOException("仪表下载校验失败");
                    // A corrupt or read-only cache must not strand a valid, verified download.
                    try {
                        InstrumentPack.install(GAME, packs);
                    } catch (IOException error) {
                        com.mojang.logging.LogUtils.getLogger().warn("仪表缓存写入失败，本次使用内存副本 {}", requested, error);
                    }
                    library.put(requested, packs.getFirst());
                    missing.remove(requested);
                    failed.remove(requested);
                    next = tick + 5;
                }
                case STATUS -> status(p.key());
                default -> { }
            }
        } catch (IOException e) {
            transfer = null;
            missing.remove(requested);
            next = tick + 5;
            status(e.getMessage());
        }
    }
    static void publish(BlockPos pos, Collection<InstrumentPack> packs, boolean issue) throws IOException {
        if (upload != null) throw new IOException("仪表包正在上传");
        var bytes = InstrumentPack.encode("workshop", packs);
        InstrumentPack.install(GAME, List.copyOf(packs));
        packs.forEach(p -> library.put(p.hash(), p));
        String key = issue ? packs.iterator().next().hash() : "";
        if (issue && server.contains(key)) PacketDistributor.sendToServer(new Packet(Action.ISSUE, pos, key));
        else upload = new Outgoing(Action.INSTALL, pos, key, bytes);
    }
    private static BbModelDefinition model(String hash) {
        var pack = library.get(hash);
        if (pack != null && !loaded.containsKey(hash) && !failed.contains(hash) && loading.add(hash)) {
            int generation = revision;
            CompletableFuture.supplyAsync(() -> {
                try { return BbModelDefinition.parse(new String(pack.model(), UTF_8)); }
                catch (IOException e) { throw new UncheckedIOException(e); }
            }).whenCompleteAsync((parsed, error) -> {
                if (generation != revision) {
                    if (parsed != null) parsed.close();
                    return;
                }
                loading.remove(hash);
                if (error == null) loaded.put(hash, parsed);
                else {
                    failed.add(hash);
                    com.mojang.logging.LogUtils.getLogger().warn("仪表模型加载失败 {}", hash, error);
                }
            }, Minecraft.getInstance());
        }
        return loaded.get(hash);
    }
    static InstrumentView sample(Module module, InstrumentState state, float partial) {
        var mc = Minecraft.getInstance();
        if (world != mc.level) {
            views.clear();
            world = mc.level;
        }
        var identity = (com.shanhaii.dashpanels.reverser.content.ModuleIdentity) module;
        var mount = new Mount(module.getParentPos(), identity.moduleId(), state.hash);
        var view = views.computeIfAbsent(mount, k -> new InstrumentView());
        if (views.size() > 2048) views.pollFirstEntry();
        double time = mc.level == null ? tick : (double) mc.level.getGameTime() + partial;
        double brightness = 1;
        if (state.definition.id.startsWith("omiya:jnr101_") && !state.definition.lamps.isEmpty()) {
            for (var item : module.parentBlockEntity.getModules().values()) {
                if (item instanceof Instruments.Control control && "omiya:jnr101_dim".equals(control.instrument().definition.id)) {
                    brightness = .25 + .75 * control.instrument().values[0];
                    break;
                }
            }
        }
        view.sample(state.definition, model(state.hash), time, i -> {
            var channel=state.definition.channels.get(i);
            if (state.definition.template.receiver() && WiperMotion.channel(channel.source)
                    && module.parentBlockEntity!=null) {
                boolean rear=VehicleWiperAccess.reverse(module.parentBlockEntity,channel.source);
                var motor=VehicleWiperAccess.sample(module.parentBlockEntity,rear,partial);
                if (motor!=null) return motor[1];
            }
            return state.value(module,i);
        }, brightness);
        return view;
    }
    public static void hud(net.minecraft.client.gui.GuiGraphics graphics,
                           com.shanhaii.omiyadashpanels.cab.CabTelemetry.Row row) {
        var pack = library.get(row.imageUrl());
        if (pack == null) return;
        var d = pack.definition();
        if (instruments.size() >= 256) instruments.clear();
        var view = instruments.computeIfAbsent(row.key() + pack.hash(), k -> new InstrumentView());
        view.sample(d, model(pack.hash()), tick + (double) Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false), i -> {
            if (i == 0) return row.appearance().first();
            if (i == 1) return row.appearance().second();
            if (i >= row.readings().size()) return 0;
            var reading = row.readings().get(i);
            return (reading.value() - reading.min()) / (reading.max() - reading.min());
        });
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(52, 49, 110);
        float factor = Math.min(80f/d.width, 54f/d.height) * 16;
        pose.scale(factor, -factor, factor);
        // Positive-pitch wall packs face the driver from the opposite panel normal.
        pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(d.pitch > 0 ? -90 : 90));
        pose.translate(-d.width / 32f, 0, -d.height / 32f);
        view.draw(pose, graphics.bufferSource(), net.minecraft.client.renderer.LightTexture.FULL_BRIGHT,
                net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
        pose.popPose();
        graphics.flush();
    }

    public static void render(Module module, InstrumentState state, PoseStack stack, float partial,
                              MultiBufferSource buffers, int light, int overlay) {
        var view = sample(module, state, partial);
        view.draw(stack, buffers, light, overlay);
        view.sound(module);
    }
}
