package com.shanhaii.couplingsmoke;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.index.ReverserItems;
import com.shanhaii.dashpanels.reverser.mixin.*;
import edn.lakeopossmc.drivebysable.cable.CableNetworkManager;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.ModuleType;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.index.PanelBlocks;
import moth.boxxed.panels.index.PanelModules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.util.*;

@Mod("coupling_smoke")
@GameTestHolder("coupling_smoke")
@PrefixGameTestTemplate(false)
public class CouplingSmoke {
    private static int nextFixtureSlot = 32;
    static dev.ryanhcode.sable.sublevel.ServerSubLevel body(GameTestHelper helper, int x) {
        var pose = new dev.ryanhcode.sable.companion.math.Pose3d();
        BlockPos world = helper.absolutePos(new BlockPos(x, 3, 3));
        pose.position().set(world.getX(), world.getY(), world.getZ());
        // Keep each fixture in a fresh plot; same-tick remove/reallocate retains Sable chunk caches.
        var container = dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(helper.getLevel());
        int side = 1 << container.getLogSideLength();
        while (container.getSubLevel(nextFixtureSlot % side, nextFixtureSlot / side) != null) nextFixtureSlot++;
        int slot = nextFixtureSlot++;
        var body = (dev.ryanhcode.sable.sublevel.ServerSubLevel) container.allocateSubLevel(
                UUID.randomUUID(), slot % side, slot / side, pose);
        var plot = body.getPlot();
        plot.newEmptyChunk(plot.getCenterChunk());
        var accessor = plot.getEmbeddedLevelAccessor();
        accessor.setBlock(BlockPos.ZERO, PanelBlocks.CONTROL_PANEL.get().defaultBlockState(), 3);
        accessor.setBlock(new BlockPos(1, 0, 0), PanelBlocks.CONTROL_PANEL.get().defaultBlockState(), 3);
        body.updateLastPose();
        return body;
    }
    private static AbstractPanelBlockEntity bodyPanel(dev.ryanhcode.sable.sublevel.ServerSubLevel body, int x) {
        var panel = (AbstractPanelBlockEntity) body.getPlot().getEmbeddedLevelAccessor().getBlockEntity(new BlockPos(x, 0, 0));
        panel.init(); CouplingPanels.observe(panel); return panel;
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void physical_bodies(GameTestHelper helper) {
        var aBody = body(helper, 2); var bBody = body(helper, 8);
        var pa = bodyPanel(aBody, 0); var pa2 = bodyPanel(aBody, 1);
        var pb = bodyPanel(bBody, 0); var pb2 = bodyPanel(bBody, 1);
        var a = module(pa, ReverserModules.COUPLING_SOCKET.get(), "socket", 0);
        var b = module(pb, ReverserModules.COUPLING_SOCKET.get(), "socket", 0);
        var tx = module(pa, ReverserModules.TRAIN_CONTROL.get(), "master", 6);
        module(pb, ReverserModules.TRAIN_CONTROL.get(), "master", 6);
        var source = module(pa2, ReverserModules.M_THROTTLE_CONTROLLER.get(), "power", 0);
        var target = module(pb2, ReverserModules.M_THROTTLE_CONTROLLER.get(), "power", 0);
        var mode = module(pa, PanelModules.SWITCH.get(), "mode", 13);
        ((CouplingSwitchAccess) mode).coupling$setSwitchState(true);
        CompoundTag sourceTag = new CompoundTag(); source.saveData(sourceTag, helper.getLevel().registryAccess());
        sourceTag.putInt("position", 6); source.loadData(sourceTag, helper.getLevel().registryAccess());
        check(CouplingPanels.root(a) == helper.getLevel(), "plot resolves to host server level");
        check(CouplingPanels.vehicle(a).equals(CouplingPanels.vehicle(source)), "panels on same body discovered together");
        check(!CouplingPanels.vehicle(a).equals(CouplingPanels.vehicle(b)), "separate bodies remain separate vehicles");
        check(Math.abs(CouplingPanels.worldPoint(a).distanceTo(CouplingPanels.worldPoint(b)) - 6) < .001, "plot positions project into world");
        check(CouplingNetworkSavedData.connect(helper.getLevel(), CouplingEndpointReference.of(a), CouplingEndpointReference.of(b)), "cross-body cable connected");
        CableNetworkManager.createConnection(helper.getLevel(), pa.getBlockPos(), pa.getBlockPos(), Direction.UP, "mode", "master - switch");
        CableNetworkManager.trySetSignalAt(helper.getLevel(), pa.getBlockPos(), "mode", 15);
        CableNetworkManager.get(helper.getLevel()).flushPendingGraphRebuild(helper.getLevel());
        TrainControlNetwork.tick(helper.getLevel());
        check(tx.isTransmitter() && target.getPosition() == 5, "Drive mode and commands work inside distinct Sable plots");
        var previous = CouplingPanels.worldPoint(b);
        bBody.logicalPose().position().add(2, 0, 0);
        check(Math.abs(CouplingPanels.worldPoint(b).distanceTo(previous) - 2) < .001, "wire endpoint follows moving body");
        CouplingNetworkSavedData.tick(helper.getLevel());
        check(a.linkedEndpoint() != null, "normal vehicle motion retains cable");
        CouplingNetworkSavedData.disconnect(helper.getLevel(), CouplingEndpointReference.of(a));
        TrainControlNetwork.tick(helper.getLevel());
        check(target.getPosition() == 0, "physical receiver releases traction on disconnect");
        var container = dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(helper.getLevel());
        container.removeSubLevel(aBody, dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        container.removeSubLevel(bBody, dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        helper.succeed();
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void monitor_and_names(GameTestHelper helper) {
        var aBody = body(helper, 2); var bBody = body(helper, 8);
        var pa = bodyPanel(aBody, 0); var pa2 = bodyPanel(aBody, 1);
        var pb = bodyPanel(bBody, 0); var pb2 = bodyPanel(bBody, 1);
        var a = module(pa, ReverserModules.COUPLING_SOCKET.get(), "socket", 0);
        var b = module(pb, ReverserModules.COUPLING_SOCKET.get(), "socket", 0);
        var tx = module(pa, ReverserModules.TRAIN_CONTROL.get(), "master", 6);
        var rx = module(pb, ReverserModules.TRAIN_CONTROL.get(), "master", 6);
        var source = module(pa2, PanelModules.SWITCH.get(), "lights", 0);
        var target = module(pb2, ReverserModules.BLACKSWITCH.get(), "lights", 0);
        var target2 = module(pb, PanelModules.MOMENTARY_SWITCH.get(), "lights", 13);
        var mode = module(pa, PanelModules.SWITCH.get(), "mode", 13);
        ((CouplingSwitchAccess) mode).coupling$setSwitchState(true);
        ((CouplingSwitchAccess) source).coupling$setSwitchState(true);
        var gauge = module(pb2, ReverserModules.SPEEDMETER.get(), "speed", 4);
        gauge.setAnalog(7);
        check(CouplingNetworkSavedData.connect(helper.getLevel(), CouplingEndpointReference.of(a), CouplingEndpointReference.of(b)), "monitor network connected");
        CableNetworkManager.createConnection(helper.getLevel(), pa.getBlockPos(), pa.getBlockPos(), Direction.UP, "mode", "master - switch");
        CableNetworkManager.trySetSignalAt(helper.getLevel(), pa.getBlockPos(), "mode", 15);
        CableNetworkManager.get(helper.getLevel()).flushPendingGraphRebuild(helper.getLevel());
        TrainControlNetwork.tick(helper.getLevel());
        check(target.getAnalog() > 0 && ((CouplingMomentaryAccess) target2).coupling$getPressed(), "same name controls multiple boolean module types across panels");
        check(TrainControlNetwork.locked(target) && TrainControlNetwork.locked(target2), "both same-name receivers owned");
        UUID token = UUID.randomUUID();
        var data = TrainControlMonitor.page(rx, token, false, 4, false, 0, 12, "");
        check(data.status() == TrainControlModule.RECEIVING && tx.status() == TrainControlModule.TRANSMITTING, "TX/RX lamp states");
        check(data.vehicles() == 2 && !data.sourceLabel().isEmpty(), "monitor identifies remote transmitting vehicle");
        check(data.rows().stream().filter(r -> r.name().equals("lights") && r.match().equals("controlled")).count() == 2, "monitor shows every same-name receiver");
        var gaugeRow = data.rows().stream().filter(r -> r.name().equals("speed")).findFirst().orElseThrow();
        check(gaugeRow.match().equals("display_only") && gaugeRow.state().equals(CouplingModuleStatus.describe(gauge)), "instrument readings included without remote mutation");
        var bulb = new moth.boxxed.panels.content.modules.IndicatorBulbModule(0, 0);
        bulb.setAnalog(15);
        check(CouplingModuleStatus.describe(bulb).equals(CouplingModuleStatus.text("lit")), "native indicator state readable on dedicated server");
        var digits = new moth.boxxed.panels.content.modules.SevenSegmentModule(0, 0);
        digits.display = "42";
        check(CouplingModuleStatus.describe(digits).equals(net.minecraft.network.chat.Component.literal("42")), "native numeric display readable");
        var sourcePage = TrainControlMonitor.page(rx, token, false, 4, true, 0, 12, "mode");
        check(sourcePage.rows().size() == 1 && sourcePage.rows().getFirst().match().equals("mode_local"), "source page and name filter preserve local mode selector");
        var clamped = TrainControlMonitor.page(rx, token, false, 4, false, Integer.MAX_VALUE, 1, "lights");
        check(clamped.page() == 1 && clamped.rows().size() == 1 && clamped.total() == 2, "bounded pagination still exposes duplicate names");
        var buffer = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), helper.getLevel().registryAccess());
        try {
            TrainControlPackets.Data.CODEC.encode(buffer, data);
            check(TrainControlPackets.Data.CODEC.decode(buffer).equals(data), "monitor page survives wire serialization");
            var query = new TrainControlPackets.Query(token, 7, true, 2, 8, "lights", false);
            TrainControlPackets.Query.CODEC.encode(buffer, query);
            check(TrainControlPackets.Query.CODEC.decode(buffer).equals(query), "monitor query survives wire serialization");
        } finally { buffer.release(); }
        var player = new net.minecraft.server.level.ServerPlayer(helper.getLevel().getServer(), helper.getLevel(),
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "MonitorTest"), net.minecraft.server.level.ClientInformation.createDefault());
        var point = CouplingPanels.worldPoint(rx);
        player.setPos(point.x, point.y, point.z);
        check(TrainControlMonitor.canView(player, rx), "nearby player can view a real Sable controller");
        player.setPos(point.x + 100, point.y, point.z);
        check(!TrainControlMonitor.canView(player, rx), "remote player cannot keep reading controller");
        TrainControlMonitor.query(player, new TrainControlPackets.Query(UUID.randomUUID(), 1, false, 0, 12, "", false));
        var duplicate = module(pa, ReverserModules.BLACKSWITCH.get(), "lights", 3);
        TrainControlNetwork.tick(helper.getLevel());
        check(!TrainControlNetwork.locked(target) && !((CouplingMomentaryAccess) target2).coupling$getPressed(), "disagreeing source names pause the group and release momentary state");
        check(TrainControlMonitor.page(rx, token, false, 4, false, 0, 12, "lights").rows().stream()
                .allMatch(r -> r.match().equals("name_conflict")), "source name conflict explained in monitor");
        check(CouplingControls.copy(source, duplicate), "agreeing source prepared");
        TrainControlNetwork.tick(helper.getLevel());
        check(TrainControlNetwork.locked(target2), "agreeing sources recover name group");
        pb2.renameModule("lights", "different");
        TrainControlNetwork.tick(helper.getLevel());
        check(!TrainControlNetwork.locked(target) && TrainControlNetwork.locked(target2), "different names remain independent");
        var brake = module(pb2, ReverserModules.M_BRAKE_CONTROLLER.get(), "lights", 8);
        TrainControlNetwork.tick(helper.getLevel());
        check(!TrainControlNetwork.locked(brake) && TrainControlMonitor.page(rx, token, false, 4, false, 0, 12, "lights")
                .rows().stream().anyMatch(r -> r.match().equals("incompatible")), "same-name incompatible values are reported");
        CouplingNetworkSavedData.disconnect(helper.getLevel(), CouplingEndpointReference.of(a));
        TrainControlNetwork.tick(helper.getLevel());
        var disconnected = TrainControlMonitor.page(rx, token, false, 4, true, 0, 12, "");
        check(disconnected.rows().isEmpty() && disconnected.sourceLabel().isEmpty(), "disconnect removes stale remote monitor data");
        var container = dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(helper.getLevel());
        container.removeSubLevel(aBody, dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        container.removeSubLevel(bBody, dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        helper.succeed();
    }
    private static AbstractPanelBlockEntity panel(GameTestHelper helper, int x) {
        BlockPos pos = helper.absolutePos(new BlockPos(x, 2, 1));
        helper.getLevel().setBlockAndUpdate(pos, PanelBlocks.CONTROL_PANEL.get().defaultBlockState());
        var panel = (AbstractPanelBlockEntity) helper.getLevel().getBlockEntity(pos);
        panel.init();
        CouplingPanels.observe(panel);
        return panel;
    }
    static <T extends Module> T module(AbstractPanelBlockEntity panel, ModuleType<T> type, String name, int x) {
        T module = type.create(x, 0);
        module.setParentBE(panel);
        CompoundTag tag = new CompoundTag();
        tag.putString("name", name); tag.putInt("pos_x", x);
        if (module instanceof MNotchControllerModule) tag.putInt("pos_y", 6);
        if (module instanceof CouplingSocketModule) tag.putBoolean("cover_open", true);
        module.loadData(tag, panel.getLevel().registryAccess());
        panel.addModule(name, module);
        return module;
    }
    private static void power(ServerLevel level, BlockPos source, TrainControlModule control, int value) {
        level.setBlockAndUpdate(source, (value>0?Blocks.REDSTONE_BLOCK:Blocks.STONE).defaultBlockState());
        String channel = control.getName() + " - switch";
        CableNetworkManager.createConnection(level, source, control.getParentPos(), Direction.UP,
                CableNetworkManager.WORLD_CHANNEL, channel);
        CableNetworkManager.trySetSignalAt(level, source, CableNetworkManager.WORLD_CHANNEL, value);
        CableNetworkManager.get(level).flushPendingGraphRebuild(level);
        control.refreshSwitch(level);
        check(control.isTransmitter() == (value > 0), "Drive switch must control transmit mode: input="+value+", actual="+control.isTransmitter());
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void sockets_and_control(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var pa = panel(helper, 1); var pb = panel(helper, 5); var pc = panel(helper, 9);
        var a = module(pa, ReverserModules.COUPLING_SOCKET.get(), "socket", 0);
        var b = module(pb, ReverserModules.COUPLING_SOCKET.get(), "socket", 0);
        var b2 = module(pb, ReverserModules.COUPLING_SOCKET.get(), "socket2", 3);
        var c = module(pc, ReverserModules.COUPLING_SOCKET.get(), "socket", 0);
        var tx = module(pa, ReverserModules.TRAIN_CONTROL.get(), "master", 6);
        var rx = module(pb, ReverserModules.TRAIN_CONTROL.get(), "master", 6);
        var rx2 = module(pc, ReverserModules.TRAIN_CONTROL.get(), "master", 6);
        var ta = module(pa, ReverserModules.M_THROTTLE_CONTROLLER.get(), "A端牵引", 0);
        var tb = module(pb, ReverserModules.M_THROTTLE_CONTROLLER.get(), "B端牵引", 0);
        var tc = module(pc, ReverserModules.M_THROTTLE_CONTROLLER.get(), "C端牵引", 0);
        var ba = module(pa, ReverserModules.M_BRAKE_CONTROLLER.get(), "A端制动", 2);
        var bb = module(pb, ReverserModules.M_BRAKE_CONTROLLER.get(), "B端制动", 2);
        var ra = module(pa, ReverserModules.KEYED_REVERSER.get(), "A端换向器", 4);
        var rb = module(pb, ReverserModules.KEYED_REVERSER.get(), "B端换向器", 4);
        ra.setItem(0, ReverserItems.KEYED_REVERSER_KEY.get().getDefaultInstance());
        rb.setItem(0, ReverserItems.KEYED_REVERSER_KEY.get().getDefaultInstance());
        CompoundTag notch = new CompoundTag(); ta.saveData(notch, level.registryAccess());
        notch.putInt("position", 7); ta.loadData(notch, level.registryAccess());
        CompoundTag brake = new CompoundTag(); ba.saveData(brake, level.registryAccess());
        brake.putInt("position", 8); ba.loadData(brake, level.registryAccess());
        CouplingControls.command(ra, -1);
        check(ta.getPosition() == 5, "source notch prepared");
        check(CouplingNetworkSavedData.connect(level, CouplingEndpointReference.of(a), CouplingEndpointReference.of(b)), "first link");
        check(!CouplingNetworkSavedData.connect(level, CouplingEndpointReference.of(a), CouplingEndpointReference.of(c)), "occupied socket rejected");
        check(CouplingNetworkSavedData.connect(level, CouplingEndpointReference.of(b2), CouplingEndpointReference.of(c)), "second link");
        power(level, helper.absolutePos(new BlockPos(1, 2, 4)), tx, 15);
        TrainControlNetwork.tick(level);
        check(tb.getPosition() == 5 && tc.getPosition() == 5
                && bb.getPosition() == 8 && rb.getPosition() == -1, "three-vehicle forwarding also matches renamed driving roles");
        check(!rx.isTransmitter() && rx.status() == TrainControlModule.RECEIVING
                && !rx2.isTransmitter() && rx2.status() == TrainControlModule.RECEIVING,
                "receiver controllers accept remote output without a local lead/MU switch");
        check(TrainControlNetwork.locked(tb) && !TrainControlNetwork.locked(ta), "receiver ownership");
        var ma = module(pa, PanelModules.SWITCH.get(), "mode", 13);
        var mb = module(pb, PanelModules.SWITCH.get(), "mode", 13);
        ((CouplingSwitchAccess) ma).coupling$setSwitchState(true);
        CableNetworkManager.createConnection(level, pa.getBlockPos(), pa.getBlockPos(), Direction.UP, "mode", "master - switch");
        CableNetworkManager.createConnection(level, pb.getBlockPos(), pb.getBlockPos(), Direction.UP, "mode", "master - switch");
        TrainControlNetwork.tick(level);
        check(!((CouplingSwitchAccess) mb).coupling$getSwitchState() && !TrainControlNetwork.locked(mb), "mode selector remains local");
        var leadMode = module(pa, PanelModules.SWITCH.get(), "本务开关", 15);
        var remoteLeadMode = module(pb, PanelModules.SWITCH.get(), "本务开关", 15);
        ((CouplingSwitchAccess) leadMode).coupling$setSwitchState(true);
        TrainControlNetwork.tick(level);
        check(!((CouplingSwitchAccess) remoteLeadMode).coupling$getSwitchState()
                && !TrainControlNetwork.locked(remoteLeadMode), "named lead switch remains local without a controller cable");
        pa.renameModule("socket", "renamed");
        CouplingNetworkSavedData.tick(level);
        check(b.linkedEndpoint().module().equals("renamed"), "socket rename preserves connection");
        CompoundTag saved = CouplingNetworkSavedData.get(level).save(new CompoundTag(), level.registryAccess());
        check(saved.getList("links", 10).size() >= 2, "links persisted");
        power(level, helper.absolutePos(new BlockPos(9, 2, 4)), rx2, 15);
        TrainControlNetwork.tick(level);
        check(tb.getPosition() == 0 && tc.getPosition() == 0, "conflict removes traction");
        check(!TrainControlNetwork.locked(tb), "conflict releases ownership");
        power(level, helper.absolutePos(new BlockPos(9, 2, 4)), rx2, 0);
        TrainControlNetwork.tick(level);
        check(tb.getPosition() == 5 && tc.getPosition() == 5, "recovery after conflict");
        int links = CouplingNetworkSavedData.links(level).size();
        CouplingPanels.forgetLevel(level);
        CouplingPanels.observe(pa);
        CouplingNetworkSavedData.tick(level);
        check(CouplingNetworkSavedData.links(level).size() == links, "unloaded endpoints preserve wiring");
        CouplingPanels.observe(pb); CouplingPanels.observe(pc);
        CouplingNetworkSavedData.disconnect(level, CouplingEndpointReference.of(b2));
        TrainControlNetwork.tick(level);
        check(tb.getPosition() == 5 && tc.getPosition() == 0, "split affects only disconnected component");
        CouplingNetworkSavedData.disconnect(level, CouplingEndpointReference.of(a));
        TrainControlNetwork.tick(level);
        check(tb.getPosition() == 0, "disconnect removes traction");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void graph_and_rejections(GameTestHelper helper) {
        Map<String, Set<String>> graph = new LinkedHashMap<>();
        graph.put("a", Set.of("b", "c")); graph.put("b", Set.of("a", "c"));
        graph.put("c", Set.of("a", "b", "d")); graph.put("d", Set.of("c"));
        graph.put("isolated", Set.of());
        var components = CouplingGraph.components(graph);
        check(components.size() == 2 && components.getFirst().size() == 4, "cycle, branch and isolated vehicle");
        check(CouplingGraph.canTransmit(1, false) && !CouplingGraph.canTransmit(2, false)
                && !CouplingGraph.canTransmit(0, false) && !CouplingGraph.canTransmit(1, true), "authority policy");
        var pa = panel(helper, 1); var pb = panel(helper, 5);
        var a = module(pa, ReverserModules.COUPLING_SOCKET.get(), "socket", 0);
        var b = module(pb, ReverserModules.COUPLING_SOCKET.get(), "socket", 0);
        CompoundTag closed = new CompoundTag(); b.saveData(closed, helper.getLevel().registryAccess());
        closed.putBoolean("cover_open", false); b.loadData(closed, helper.getLevel().registryAccess());
        check(!CouplingNetworkSavedData.connect(helper.getLevel(), CouplingEndpointReference.of(a), CouplingEndpointReference.of(b)), "closed cover rejected");
        closed.putBoolean("cover_open", true); b.loadData(closed, helper.getLevel().registryAccess());
        check(!CouplingNetworkSavedData.connect(helper.getLevel(), CouplingEndpointReference.of(a), CouplingEndpointReference.of(a)), "self connection rejected");
        check(CouplingNetworkSavedData.connect(helper.getLevel(), CouplingEndpointReference.of(a), CouplingEndpointReference.of(b)), "valid covers accepted");
        b.offsetConfig().set(new net.minecraft.world.phys.Vec3(50, 0, 0));
        CouplingNetworkSavedData.tick(helper.getLevel());
        check(a.linkedEndpoint() == null && b.linkedEndpoint() == null, "stretched cable disconnects both ends");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void native_adapters_and_config(GameTestHelper helper) {
        var pa = panel(helper, 1); var pb = panel(helper, 5);
        var types = List.of(PanelModules.SWITCH.get(), PanelModules.MOMENTARY_SWITCH.get(),
                PanelModules.KEY_SWITCH.get(), PanelModules.KNOB.get(), PanelModules.CONTROL_LEVER.get(),
                PanelModules.PUSH_BUTTON.get(), PanelModules.JOYSTICK.get());
        int i = 0;
        for (var type : types) {
            Module source = module(pa, type, "source" + i, 0), target = module(pb, type, "target" + i++, 0);
            check(CouplingControls.supported(source), "native adapter loaded: " + type);
            // Keyed controls require a real inserted key; no inventory copying is allowed.
            if (source instanceof moth.boxxed.panels.content.modules.key_switch.KeySwitchModule)
                check(!CouplingControls.copy(source, target), "missing key rejected");
            else check(CouplingControls.copy(source, target), "native copy: " + type);
            if (source instanceof moth.boxxed.panels.content.modules.SwitchModule) {
                ((CouplingSwitchAccess) source).coupling$setSwitchState(true);
                check(CouplingControls.copy(source, target) && ((CouplingSwitchAccess) target).coupling$getSwitchState(), "switch propagated");
            }
            if (source instanceof moth.boxxed.panels.content.modules.PushButtonModule) {
                ((CouplingPushAccess) target).coupling$setSelectedButton(0);
                check(CouplingControls.copy(source, target) && ((CouplingPushAccess) target).coupling$getSelectedButton() == null, "nullable button selection cleared");
            }
        }
        var socket = module(pa, ReverserModules.COUPLING_SOCKET.get(), "cover", 0);
        var color = socket.getConfig().getValues().stream().filter(v -> v.getId().equals("socket_cover_color")).findFirst().orElseThrow();
        check(color instanceof SocketColorValue, "native wrench color config");
        ((SocketColorValue) color).set(15);
        CompoundTag saved = new CompoundTag(); socket.saveData(saved, helper.getLevel().registryAccess());
        var restored = ReverserModules.COUPLING_SOCKET.get().create(0, 0);
        restored.setParentBE(pa); restored.loadData(saved, helper.getLevel().registryAccess());
        check(restored.socketId().equals(socket.socketId()) && restored.isCoverOpen(), "socket identity/cover persisted");
        check(restored.getConfig().getValues().stream().anyMatch(v -> v instanceof SocketColorValue c && c.get() == 15), "cover color persisted");
        var before = CouplingGeometry.localPort(socket);
        var leadBefore = CouplingGeometry.localLeadEnd(socket).subtract(before);
        check(Math.abs(leadBefore.length() - 3.0 / 16) < 1e-5, "plug lead has three-pixel clearance");
        socket.offsetConfig().set(new net.minecraft.world.phys.Vec3(1, 0, 0));
        check(Math.abs(before.distanceTo(CouplingGeometry.localPort(socket)) - 1) < 1e-5, "wire port follows free offset");
        var leadMoved = CouplingGeometry.localLeadEnd(socket).subtract(CouplingGeometry.localPort(socket));
        check(leadMoved.distanceTo(leadBefore) < 1e-5, "offset preserves plug exit direction");
        socket.rotationConfig().set(new net.minecraft.world.phys.Vec3(90, 0, 0));
        var leadRotated = CouplingGeometry.localLeadEnd(socket).subtract(CouplingGeometry.localPort(socket));
        check(Math.abs(leadRotated.length() - leadBefore.length()) < 1e-5
                && Math.abs(leadRotated.dot(leadBefore)) < 1e-5, "free rotation turns plug exit and retains clearance");
        helper.succeed();
    }
}
