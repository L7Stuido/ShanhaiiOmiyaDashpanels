package com.shanhaii.couplingsmoke;

import com.mojang.authlib.GameProfile;
import com.shanhaii.dashpanels.reverser.content.MNotchControllerModule;
import com.shanhaii.dashpanels.reverser.index.ReverserBlocks;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.mixin.CouplingMomentaryAccess;
import com.shanhaii.omiyadashpanels.controls.ControlPackets;
import com.shanhaii.omiyadashpanels.controls.ControlSessions;
import com.shanhaii.omiyadashpanels.controls.ModuleBindings;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlock;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.index.PanelBlocks;
import moth.boxxed.panels.index.PanelModules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("coupling_smoke")
@PrefixGameTestTemplate(false)
public class ControlDirectionSmoke {
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void directional_controls(GameTestHelper helper) {
        com.shanhaii.omiyadashpanels.cab.CabConfig.LEGACY_SHIFT_CONTROL.set(true);
        for (Direction facing : Direction.Plane.HORIZONTAL) verifyDirection(helper, facing);
        helper.succeed();
    }

    private static void verifyDirection(GameTestHelper helper, Direction facing) {
        var body = CouplingSmoke.body(helper, 2);
        var otherBody = CouplingSmoke.body(helper, 8);
        var player = new FakePlayer(helper.getLevel(), new GameProfile(UUID.randomUUID(), "FacingTest"));
        var otherPlayer = new FakePlayer(helper.getLevel(), new GameProfile(UUID.randomUUID(), "OtherOperator"));
        try {
            var front = panel(body, 0, PanelBlocks.CONTROL_PANEL.get(), facing);
            var wall = panel(body, 1, PanelBlocks.WALL_CONTROL_PANEL.get(), facing);
            var rear = panel(body, 2, PanelBlocks.CONTROL_PANEL.get(), facing.getOpposite());
            var side = panel(body, 3, PanelBlocks.CONTROL_PANEL.get(), facing.getClockWise());
            var cab = panel(body, 4, ReverserBlocks.ELCONTROLLER.get(), facing);
            var ceiling = panel(body, 5, PanelBlocks.CEILING_CONTROL_PANEL.get(), facing);
            var foreign = panel(otherBody, 0, PanelBlocks.CONTROL_PANEL.get(), facing);
            var frontPower = throttle(front);
            var wallPower = throttle(wall);
            var rearPower = throttle(rear);
            var sidePower = throttle(side);
            var cabPower = throttle(cab);
            var ceilingPower = throttle(ceiling);
            var foreignPower = throttle(foreign);
            var frontHorn = horn(front);
            var rearHorn = horn(rear);
            var tick = new ServerTickEvent.Post(() -> true, helper.getLevel().getServer());

            standAt(player, front);
            ControlSessions.select(player, front.getBlockPos());
            ControlSessions.receive(player, new ControlPackets.Frame(new int[]{65, 66},
                    List.of(axis(rearPower, 1), axis(sidePower, 1), axis(foreignPower, 1)), false));
            ControlSessions.tick(tick);
            check(frontPower.getPosition() == 1 && wallPower.getPosition() == 1
                    && cabPower.getPosition() == 1 && ceilingPower.getPosition() == 1,
                    facing + ": all same-facing panel types respond to the keyboard");
            check(rearPower.getPosition() == 0 && sidePower.getPosition() == 0 && foreignPower.getPosition() == 0,
                    facing + ": opposite/perpendicular/other-body keyboard and hardware targets stay idle");
            check(pressed(frontHorn) && !pressed(rearHorn), facing + ": only selected cab horn is pressed");

            body.logicalPose().orientation().rotateY(.73);
            body.updateLastPose();
            standAt(player, front);
            player.setYRot(player.getYRot() + 180);
            ControlSessions.tick(tick);
            ControlSessions.tick(tick);
            check(frontPower.getPosition() == 2 && wallPower.getPosition() == 2 && rearPower.getPosition() == 0,
                    facing + ": rotating the train or looking away does not switch the selected direction");

            ControlSessions.receive(player, new ControlPackets.Frame(new int[0], List.of(), false));
            ControlSessions.tick(tick);
            check(!pressed(frontHorn), facing + ": key release clears momentary controls");
            standAt(otherPlayer, rear);
            ControlSessions.select(otherPlayer, rear.getBlockPos());
            ControlSessions.receive(otherPlayer, new ControlPackets.Frame(new int[]{65}, List.of(), false));
            ControlSessions.tick(tick);
            check(rearPower.getPosition() == 0, facing + ": second operator cannot take the other cab on an occupied body");

            ControlSessions.receive(player, new ControlPackets.Frame(new int[]{66}, List.of(), false));
            ControlSessions.tick(tick);
            check(pressed(frontHorn), facing + ": old cab has a held input before switching");
            standAt(player, rear);
            ControlSessions.select(player, rear.getBlockPos());
            check(!pressed(frontHorn), facing + ": switching cabs immediately releases old momentary inputs");
            ControlSessions.receive(player, new ControlPackets.Frame(new int[]{65, 66},
                    List.of(axis(frontPower, 1)), false));
            ControlSessions.tick(tick);
            check(rearPower.getPosition() == 1 && pressed(rearHorn)
                    && frontPower.getPosition() == 2 && wallPower.getPosition() == 2 && !pressed(frontHorn),
                    facing + ": reselecting the opposite cab moves control to that direction only");
            ControlSessions.receive(player, new ControlPackets.Frame(new int[]{66}, List.of(axis(rearPower, .5F)), false));
            ControlSessions.tick(tick);
            check(rearPower.getPosition() == 4, facing + ": hardware input works for selected-facing targets");

            body.getPlot().getEmbeddedLevelAccessor().setBlock(new BlockPos(2, 0, 0),
                    rear.getBlockState().setValue(AbstractPanelBlock.FACING, facing), 3);
            ControlSessions.tick(tick);
            check(!pressed(rearHorn), facing + ": rotating the anchor ends the session and releases held inputs");
            ControlSessions.receive(player, new ControlPackets.Frame(new int[]{65, 66}, List.of(), false));
            ControlSessions.tick(tick);
            check(frontPower.getPosition() == 2 && rearPower.getPosition() == 4,
                    facing + ": an invalidated session cannot silently activate a different direction");
        } finally {
            ControlSessions.logout(new PlayerEvent.PlayerLoggedOutEvent(player));
            ControlSessions.logout(new PlayerEvent.PlayerLoggedOutEvent(otherPlayer));
            var container = dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(helper.getLevel());
            container.removeSubLevel(body, dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
            container.removeSubLevel(otherBody, dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        }
    }

    private static AbstractPanelBlockEntity panel(ServerSubLevel body, int x, Block block, Direction facing) {
        var accessor = body.getPlot().getEmbeddedLevelAccessor();
        var pos = new BlockPos(x, 0, 0);
        accessor.setBlock(pos, block.defaultBlockState().setValue(AbstractPanelBlock.FACING, facing), 3);
        var panel = (AbstractPanelBlockEntity) accessor.getBlockEntity(pos);
        panel.init();
        return panel;
    }

    private static MNotchControllerModule throttle(AbstractPanelBlockEntity panel) {
        var module = CouplingSmoke.module(panel, ReverserModules.M_THROTTLE_CONTROLLER.get(), "power", 0);
        ((ModuleBindings) (Object) module).controls$bindings().get("increase").set(65);
        return module;
    }

    private static Module horn(AbstractPanelBlockEntity panel) {
        var module = CouplingSmoke.module(panel, PanelModules.MOMENTARY_SWITCH.get(), "horn", 6);
        ((ModuleBindings) module).controls$bindings().get("press").set(66);
        return module;
    }

    private static boolean pressed(Module horn) { return ((CouplingMomentaryAccess) horn).coupling$getPressed(); }

    private static ControlPackets.TargetInput axis(Module module, float value) {
        return new ControlPackets.TargetInput(module.getParentPos(), module.getName(), "axis", value);
    }

    private static void standAt(ServerPlayer player, AbstractPanelBlockEntity panel) {
        var point = SableCompanion.INSTANCE.projectOutOfSubLevel(player.level(), panel.getBlockPos().getCenter());
        player.setPos(point.x, point.y, point.z);
        player.setShiftKeyDown(true);
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
