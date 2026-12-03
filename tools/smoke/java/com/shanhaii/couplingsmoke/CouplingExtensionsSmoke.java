package com.shanhaii.couplingsmoke;

import com.mojang.authlib.GameProfile;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import edn.lakeopossmc.drivebysable.cable.CableNetworkManager;
import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("coupling_smoke")
@PrefixGameTestTemplate(false)
public class CouplingExtensionsSmoke {
    static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    static void mode(ServerLevel level, BlockPos source, TrainControlModule controller, int value) {
        level.setBlockAndUpdate(source, (value > 0 ? Blocks.REDSTONE_BLOCK : Blocks.STONE).defaultBlockState());
        CableNetworkManager.createConnection(level, source, controller.getParentPos(), Direction.UP,
            CableNetworkManager.WORLD_CHANNEL, controller.getName() + " - switch");
        CableNetworkManager.trySetSignalAt(level, source, CableNetworkManager.WORLD_CHANNEL, value);
        CableNetworkManager.get(level).flushPendingGraphRebuild(level);
    }
    static void automaticMode(ServerLevel level, BlockPos source, TrainControlModule controller, int value) {
        level.setBlockAndUpdate(source, (value > 0 ? Blocks.REDSTONE_BLOCK : Blocks.STONE).defaultBlockState());
        CableNetworkManager.createConnection(level, source, controller.getParentPos(), Direction.UP,
            CableNetworkManager.WORLD_CHANNEL, controller.getName() + " - auto_mode");
        CableNetworkManager.trySetSignalAt(level, source, CableNetworkManager.WORLD_CHANNEL, value);
        CableNetworkManager.get(level).flushPendingGraphRebuild(level);
    }
    static AbstractPanelBlockEntity panel(dev.ryanhcode.sable.sublevel.ServerSubLevel body, int x) {
        var panel = (AbstractPanelBlockEntity) body.getPlot().getEmbeddedLevelAccessor().getBlockEntity(new BlockPos(x, 0, 0));
        panel.init(); CouplingPanels.observe(panel); return panel;
    }
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void dual_ports_and_transfer(GameTestHelper helper) {
        var level = helper.getLevel(); var body = CouplingSmoke.body(helper, 2); var body2 = CouplingSmoke.body(helper, 4);
        var dual = CouplingSmoke.module(panel(body, 0), ReverserModules.DUAL_COUPLING_SOCKET.get(), "jumper", 0);
        var target = CouplingSmoke.module(panel(body2, 0), ReverserModules.COUPLING_SOCKET.get(), "target", 0);
        dual.tick(level, dual.getParentPos(), dual.parentBlockEntity.getBlockState());
        check(dual.getSize().x == 7 && dual.portCount() == 2, "dual footprint and independent interfaces");
        check(!dual.socketId(0).equals(dual.socketId(1)), "distinct port identities");
        check(dual.linkedEndpoint(0).sameSocket(dual.port(1).reference()), "new module starts with a parked jumper");
        Vec3 beforeA = dual.port(0).worldPoint(), beforeB = dual.port(1).worldPoint();
        ((ModuleConfigValue.Vec3Value) dual.getConfig().getValues().stream().filter(v -> v.getId().equals("socket_b_offset")).findFirst().orElseThrow()).set(new Vec3(.75, .25, 0));
        check(dual.port(0).worldPoint().distanceTo(beforeA) < 1e-6 && dual.port(1).worldPoint().distanceTo(beforeB) > .5,
                "wrench setting moves only the selected interface");
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "PlugOperator"));
        var rival = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "PlugRival"));
        Vec3 point = dual.port(1).worldPoint(); player.setPos(point.x, point.y, point.z); rival.setPos(point.x, point.y, point.z);
        check(CouplingPlugItem.take(dual.port(1), player), "empty hand takes one plug");
        check(CouplingPlugItem.hasHeldPlug(player) && dual.linkedEndpoint(0) == null, "taking opens control circuit and supplies held model");
        check(dual.port(0).holder().equals(player.getUUID()), "fixed end remains reserved and visible");
        check(!CouplingPlugItem.take(dual.port(0), rival), "second player cannot steal reserved end");
        check(!CouplingNetworkSavedData.connect(level, dual.port(0).reference(), target.port(0).reference()), "old cable tool cannot overwrite reservation");
        var counterfeit = player.getMainHandItem().copy(); rival.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, counterfeit);
        point = target.port(0).worldPoint(); player.setPos(point.x, point.y, point.z); rival.setPos(point.x, point.y, point.z);
        check(!CouplingPlugItem.insert(target.port(0), rival), "copied item does not confer ownership");
        check(CouplingPlugItem.insert(target.port(0), player), "plug can move from parked port to another body");
        check(dual.linkedEndpoint(0).sameSocket(target.port(0).reference()) && dual.linkedEndpoint(1) == null
                && player.getMainHandItem().isEmpty(), "moved end topology and item state consistent");
        check(CouplingPlugItem.take(target.port(0), player), "either connected end can be taken again");
        CouplingPlugItem.tick(level); // Fake player is not online: exercise logout/restart reconciliation.
        check(dual.linkedEndpoint(0) != null && target.linkedEndpoint() != null, "offline holder returns cable when home remains free");
        CompoundTag saved = new CompoundTag(); dual.saveData(saved, level.registryAccess());
        var copy = ReverserModules.DUAL_COUPLING_SOCKET.get().create(0, 0); copy.setParentBE(dual.parentBlockEntity); copy.loadData(saved, level.registryAccess());
        check(copy.socketId(1).equals(dual.socketId(1)) && copy.portOffset(1).equals(dual.portOffset(1)), "world save restores both IDs and individual offset");
        var container = dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
        CouplingNetworkSavedData.disconnect(level, dual.port(0).reference());
        container.removeSubLevel(body, dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        container.removeSubLevel(body2, dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        helper.succeed();
    }
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void cable_inertia(GameTestHelper helper) {
        CableMotion motion = new CableMotion();
        Vec3 a = Vec3.ZERO, b = new Vec3(2, 0, 0);
        for (int i = 0; i < 240; i++) motion.step(a, b, 1.0 / 120);
        check(motion.sway().lengthSqr() < 1e-10, "stationary cable has no artificial periodic movement");
        a = a.add(.1, 0, 0); b = b.add(.1, 0, 0); motion.step(a, b, 1.0 / 60);
        check(motion.sway().x < 0, "cable lags an accelerating body");
        check(motion.offset(0).lengthSqr() == 0 && motion.offset(1).lengthSqr() == 0, "both anchors remain fixed");
        for (int i = 0; i < 1200; i++) motion.step(a, b, 1.0 / 120);
        check(motion.sway().length() < 1e-5, "oscillation settles after movement stops");
        motion.step(a.add(100, 0, 0), b.add(100, 0, 0), 1.0 / 60);
        check(motion.sway().lengthSqr() == 0, "teleport resets rather than creating an impulse");
        helper.succeed();
    }
}
