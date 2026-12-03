package com.shanhaii.couplingsmoke;

import cn.wanggong.railbrakes.BpHose;
import cn.wanggong.railbrakes.BpConnectorPicking;
import cn.wanggong.railbrakes.BpHosePicking;
import cn.wanggong.railbrakes.PneumaticEndpointPicking;
import cn.wanggong.railbrakes.PneumaticLinkManager;
import cn.wanggong.railbrakes.block.BpConnectorBlock;
import cn.wanggong.railbrakes.block.PneumaticEndpointBlock;
import cn.wanggong.railbrakes.blockentity.BpConnectorBlockEntity;
import cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity;
import cn.wanggong.railbrakes.client.BpConnectorPickingClient;
import cn.wanggong.railbrakes.registry.ModBlocks;
import cn.wanggong.railbrakes.registry.ModItems;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Focused integrated-client regression for BP valves, physical hose heads and BP endpoints. */
@EventBusSubscriber(modid = "coupling_smoke", value = Dist.CLIENT)
public final class BpInteractionPreview {
    private static final BlockPos BP_A = new BlockPos(2, 80, 2);
    private static final BlockPos BP_B = new BlockPos(6, 80, 2);
    private static final BlockPos BP_RAIL = new BlockPos(3, 81, 2);
    private static final BlockPos BP_WRENCH_RAIL = new BlockPos(2, 81, 2);
    private static final BlockPos AIR_A = new BlockPos(2, 80, 8);
    private static final BlockPos AIR_B = new BlockPos(2, 80, 12);
    private static final BlockPos PORT_RAIL = new BlockPos(2, 80, 10);
    private static int stage;
    private static int ticks;
    private static boolean ready;
    private static int serverRightClickCount;
    private static BpConnectorBlockEntity serverPickedHead;

    private BpInteractionPreview() { }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post ignored) {
        if (!Boolean.getBoolean("bpInteractionPreview")) return;
        Minecraft mc = Minecraft.getInstance();
        try {
            if (stage == 0 && mc.screen != null && mc.getOverlay() == null) {
                stage = 1;
                ticks = 0;
                mc.options.pauseOnLostFocus = false;
                mc.options.renderDistance().set(4);
                mc.options.guiScale().set(2);
                mc.resizeDisplay();
                mc.createWorldOpenFlows().createFreshLevel(
                        "bp-interaction-" + System.currentTimeMillis(),
                        new LevelSettings("BP interaction", GameType.CREATIVE, false,
                                net.minecraft.world.Difficulty.PEACEFUL, true,
                                new net.minecraft.world.level.GameRules(),
                                net.minecraft.world.level.WorldDataConfiguration.DEFAULT),
                        new WorldOptions(8123, false, false),
                        r -> r.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions(),
                        mc.screen);
                return;
            }
            if (stage == 1 && mc.level != null && mc.player != null && mc.getSingleplayerServer() != null) {
                stage = 2;
                ticks = 0;
                mc.getSingleplayerServer().execute(() -> setup(mc));
                return;
            }
            if (stage == 2 && ++ticks > 50 && ready) {
                beginValveClick(mc);
                stage = 20;
                ticks = 0;
                return;
            }
            if (stage == 20 && ++ticks > 15) {
                checkValveOpened(mc);
                beginBpHeadPickup(mc);
                stage = 30;
                ticks = 0;
                return;
            }
            if (stage == 21 && ++ticks > 15) {
                checkWrenchMenuOpened(mc);
                System.out.println("BP_INTERACTION_CLIENT_PASS valve wrench empty_head hose_item cylinder_item reciprocal_links");
                mc.stop();
                stage = 42;
                return;
            }
            if (stage == 30 && ++ticks > 15) {
                checkBpHeadPickedUp(mc);
                beginBpHeadJoin(mc);
                stage = 31;
                ticks = 0;
                return;
            }
            if (stage == 31 && ++ticks > 15) {
                checkBpHeadsJoined(mc);
                beginCylinderFirstClick(mc);
                stage = 40;
                ticks = 0;
                return;
            }
            if (stage == 40 && ++ticks > 15) {
                checkFirstCylinderClick(mc);
                beginCylinderSecondClick(mc);
                stage = 41;
                ticks = 0;
                return;
            }
            if (stage == 41 && ++ticks > 15) {
                checkCylinderLink(mc);
                beginWrenchClick(mc);
                stage = 21;
                ticks = 0;
            }
        } catch (Throwable failure) {
            System.out.println("BP_INTERACTION_CLIENT_FAIL stage=" + stage);
            failure.printStackTrace();
            mc.stop();
            stage = 99;
        }
    }

    private static void setup(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var level = server.overworld();
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) -> {
            serverRightClickCount++;
            System.out.println("BP_INTERACTION_BLOCK_CLICK client=" + event.getLevel().isClientSide()
                    + " pos=" + event.getPos() + " item=" + event.getItemStack()
                    + " canceled=" + event.isCanceled());
        });
        for (int x = -2; x < 14; x++) for (int z = -2; z < 15; z++)
            level.setBlockAndUpdate(new BlockPos(x, 79, z), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(PORT_RAIL.below(), Blocks.AIR.defaultBlockState());
        var railTrack = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:track"));
        level.setBlockAndUpdate(PORT_RAIL, railTrack.defaultBlockState());
        var north = ModBlocks.BP_CONNECTOR.get().defaultBlockState()
                .setValue(PneumaticEndpointBlock.FACING, Direction.EAST)
                .setValue(BpConnectorBlock.OPEN, false);
        var west = ModBlocks.BP_CONNECTOR.get().defaultBlockState()
                .setValue(PneumaticEndpointBlock.FACING, Direction.WEST)
                .setValue(BpConnectorBlock.OPEN, false);
        level.setBlockAndUpdate(BP_RAIL, Blocks.RAIL.defaultBlockState());
        level.setBlockAndUpdate(BP_A, north);
        level.setBlockAndUpdate(BP_B, west);
        level.setBlockAndUpdate(AIR_A, ModBlocks.C_AIR_CI.get().defaultBlockState()
                .setValue(PneumaticEndpointBlock.FACING, Direction.SOUTH));
        level.setBlockAndUpdate(AIR_B, ModBlocks.C_AIR_CI.get().defaultBlockState()
                .setValue(PneumaticEndpointBlock.FACING, Direction.NORTH));
        for (BlockPos pos : new BlockPos[]{BP_A, BP_B, AIR_A, AIR_B})
            ((PneumaticEndpointBlockEntity) level.getBlockEntity(pos)).onLoad();
        ((BpConnectorBlockEntity) level.getBlockEntity(BP_A)).setHoseLength(128);
        ((BpConnectorBlockEntity) level.getBlockEntity(BP_B)).setHoseLength(128);
        var player = server.getPlayerList().getPlayer(mc.player.getUUID());
        player.teleportTo(4.5, 81.0, 0.5);
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        player.getInventory().clearContent();
        ready = true;
    }

    private static void beginValveClick(Minecraft mc) {
        mc.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        teleportPlayer(mc, 3.5, 81.0, 0.5);
        Vec3 target = new Vec3(2.90, 80.68, 2.56);
        aim(mc, target);
        var raw = mc.level.clip(new ClipContext(mc.player.getEyePosition(), target,
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        check(raw.getType() == HitResult.Type.BLOCK && raw.getBlockPos().equals(BP_RAIL),
                "vanilla valve ray is blocked by the rail raw=" + raw.getType() + "/" + raw.getBlockPos()
                        + "/" + raw.getLocation());
        mc.gameRenderer.pick(1);
        System.out.println("BP_INTERACTION_PICK valve hit=" + mc.hitResult
                + " selectedHead=" + BpConnectorPickingClient.selectedHead
                + " selectedEndpoint=" + BpConnectorPickingClient.selectedEndpoint);
        checkBlockHit(mc, BP_A, "empty hand valve target");
        check(BpConnectorPickingClient.selectedHead == null, "valve handle click does not select hose head");
        postUse(mc);
    }

    private static void checkValveOpened(Minecraft mc) {
        check(mc.level.getBlockState(BP_A).getValue(BpConnectorBlock.OPEN)
                        && mc.getSingleplayerServer().overworld().getBlockState(BP_A).getValue(BpConnectorBlock.OPEN),
                "empty-hand valve click toggles BPConnector and syncs client");
    }

    private static void beginWrenchClick(Minecraft mc) {
        mc.getSingleplayerServer().execute(() -> mc.getSingleplayerServer().getPlayerList()
                .getPlayer(mc.player.getUUID()).setItemInHand(InteractionHand.MAIN_HAND,
                        new ItemStack(moth.boxxed.panels.index.PanelItems.WRENCH.get())));
        mc.player.setItemInHand(InteractionHand.MAIN_HAND,
                new ItemStack(moth.boxxed.panels.index.PanelItems.WRENCH.get()));
        teleportPlayer(mc, 3.5, 81.0, 0.5);
        mc.level.setBlockAndUpdate(BP_WRENCH_RAIL, Blocks.RAIL.defaultBlockState());
        mc.getSingleplayerServer().execute(() -> mc.getSingleplayerServer().overworld()
                .setBlockAndUpdate(BP_WRENCH_RAIL, Blocks.RAIL.defaultBlockState()));
        Vec3 target = new Vec3(2.50, 80.50, 2.50);
        aim(mc, target);
        var raw = mc.level.clip(new ClipContext(mc.player.getEyePosition(), target,
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        check(raw.getType() == HitResult.Type.BLOCK && raw.getBlockPos().equals(BP_WRENCH_RAIL),
                "vanilla wrench ray is blocked by the rail raw=" + raw.getType() + "/" + raw.getBlockPos()
                        + "/" + raw.getLocation());
        mc.gameRenderer.pick(1);
        checkBlockHit(mc, BP_A, "wrench-path BPConnector target");
        postUse(mc);
    }

    private static void checkWrenchMenuOpened(Minecraft mc) {
        check(mc.player.containerMenu instanceof cn.wanggong.railbrakes.menu.BpConnectorMenu,
                "wrench interaction opens BPConnector editor on client");
        if (mc.screen != null) mc.screen.onClose();
        mc.player.closeContainer();
        mc.player.getInventory().clearContent();
        var cleared = new CountDownLatch(1);
        var playerId = mc.player.getUUID();
        mc.getSingleplayerServer().execute(() -> {
            var serverPlayer = mc.getSingleplayerServer().getPlayerList().getPlayer(playerId);
            serverPlayer.closeContainer();
            serverPlayer.getInventory().clearContent();
            serverPlayer.inventoryMenu.broadcastChanges();
            cleared.countDown();
        });
        try {
            check(cleared.await(2, TimeUnit.SECONDS), "server test inventory is cleared before hose pickup");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while clearing test inventory", interrupted);
        }
    }

    private static void beginBpHeadPickup(Minecraft mc) {
        mc.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        teleportPlayer(mc, 3.5, 80.0, 3.0);
        Vec3 head = BpHose.head(bp(mc, BP_A), 1);
        aim(mc, head);
        mc.gameRenderer.pick(1);
        var serverDiagnostic = new AtomicReference<String>();
        var diagnosticReady = new CountDownLatch(1);
        var playerId = mc.player.getUUID();
        mc.getSingleplayerServer().execute(() -> {
            try {
                var serverPlayer = mc.getSingleplayerServer().getPlayerList().getPlayer(playerId);
                Vec3 eye = serverPlayer.getEyePosition();
                Vec3 end = eye.add(serverPlayer.getLookAngle().scale(serverPlayer.blockInteractionRange()));
                var obstacle = serverPlayer.serverLevel().clip(new ClipContext(eye, end,
                        ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, serverPlayer));
                var picked = BpHosePicking.select(serverPlayer, eye, end, obstacle, 1);
                serverPickedHead = picked == null ? null : picked.connector();
                var alreadyHeld = BpHose.held(serverPlayer);
                serverDiagnostic.set("client=" + BpConnectorPickingClient.selectedHead
                        + " serverPos=" + (picked == null ? null : picked.connector().getBlockPos())
                        + " selectedHolder=" + (serverPickedHead == null ? null : serverPickedHead.hoseState().holder)
                        + " alreadyHeld=" + (alreadyHeld == null ? null : alreadyHeld.getBlockPos())
                        + " hands=" + serverPlayer.getMainHandItem() + "/" + serverPlayer.getOffhandItem()
                        + " slot=" + serverPlayer.getInventory().selected
                        + " eye=" + eye + " view=" + serverPlayer.getLookAngle()
                        + " raw=" + obstacle.getType() + "/" + obstacle.getLocation()
                        + " expected=" + head);
            } finally {
                diagnosticReady.countDown();
            }
        });
        try {
            check(diagnosticReady.await(2, TimeUnit.SECONDS), "server hose-head pick diagnostic completes");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while reading server hose-head pick", interrupted);
        }
        System.out.println("BP_INTERACTION_HEAD_DIAGNOSTIC " + serverDiagnostic.get());
        check(BpConnectorPickingClient.selectedHead != null
                        && BpConnectorPickingClient.selectedHead.connector().getBlockPos().equals(BP_A),
                "empty hand selects BPConnector physical hose head");
        System.out.println("BP_INTERACTION_HEAD_PRE_CLICK_HANDS main=" + mc.player.getMainHandItem()
                + " off=" + mc.player.getOffhandItem() + " slot=" + mc.player.getInventory().selected);
        postUse(mc);
    }

    private static void checkBpHeadPickedUp(Minecraft mc) {
        System.out.println("BP_INTERACTION_CLIENT_HANDS main=" + mc.player.getMainHandItem()
                + " off=" + mc.player.getOffhandItem() + " slot=" + mc.player.getInventory().selected);
        System.out.println("BP_INTERACTION_HOLDER_DIAGNOSTIC client=" + bp(mc, BP_A).hoseState().holder
                + " server=" + (serverPickedHead == null ? null : serverPickedHead.hoseState().holder)
                + " player=" + mc.player.getUUID());
        check(mc.player.getUUID().equals(bp(mc, BP_A).hoseState().holder),
                "empty-hand BP head click starts hose pickup and syncs holder to client");
    }

    private static void beginBpHeadJoin(Minecraft mc) {
        mc.getSingleplayerServer().execute(() -> mc.getSingleplayerServer().getPlayerList()
                .getPlayer(mc.player.getUUID()).setItemInHand(InteractionHand.MAIN_HAND,
                        new ItemStack(ModItems.BRAKE_PIPE.get())));
        mc.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.BRAKE_PIPE.get()));
        teleportPlayer(mc, 5.5, 80.0, 3.0);
        Vec3 secondPort = PneumaticEndpointBlock.cablePortPosition(bp(mc, BP_B),
                PneumaticEndpointBlock.getFront(bp(mc, BP_B).getBlockState()));
        aim(mc, secondPort);
        mc.gameRenderer.pick(1);
        checkBlockHit(mc, BP_B, "hose item selects second BPConnector port");
        postUse(mc);
    }

    private static void checkBpHeadsJoined(Minecraft mc) {
        check(BpHose.peer(bp(mc, BP_A)) == bp(mc, BP_B),
                "hose item joins both BPConnector heads on client");
    }

    private static void beginCylinderFirstClick(Minecraft mc) {
        // Exercise the real client pick event and the registered server interaction packet.
        mc.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.BRAKE_PIPE.get()));
        teleportPlayer(mc, 2.5, 78.28, 10.5);
        var first = bpEndpoint(mc, AIR_A);
        Vec3 target = PneumaticEndpointBlock.cablePortPosition(first,
                PneumaticEndpointBlock.getFront(first.getBlockState()));
        aim(mc, target);
        var raw = mc.level.clip(new ClipContext(mc.player.getEyePosition(), target,
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        check(raw.getType() == HitResult.Type.BLOCK && raw.getBlockPos().equals(PORT_RAIL),
                "vanilla ray is blocked by the rail before the first brake-cylinder port"
                        + " eye=" + mc.player.getEyePosition() + " target=" + target
                        + " raw=" + raw.getType() + "/" + raw.getBlockPos() + "/" + raw.getLocation()
                        + " rail=" + mc.level.getBlockState(PORT_RAIL)
                        + " shape=" + mc.level.getBlockState(PORT_RAIL).getShape(mc.level, PORT_RAIL).toAabbs());
        Vec3 eye = mc.player.getEyePosition();
        Vec3 end = eye.add(mc.player.getViewVector(1).scale(mc.player.blockInteractionRange()));
        var direct = PneumaticEndpointPicking.trackOccludedPort(mc.player, eye, end, raw, 1, endpoint -> null);
        System.out.println("BP_INTERACTION_TRACK_DIAGNOSTIC endpoints=" + PneumaticLinkManager.getEndpoints(mc.level).stream()
                .filter(endpoint -> endpoint.getBlockPos().equals(AIR_A)).count()
                + " target=" + target + " direct=" + direct + " previous=" + raw.getLocation());
        BlockPos solidOccluder = new BlockPos(2, 80, 9);
        mc.level.setBlockAndUpdate(solidOccluder, Blocks.STONE.defaultBlockState());
        check(PneumaticEndpointPicking.trackOccludedPort(mc.player, eye, end, raw, 1, endpoint -> null) == null,
                "rail priority still rejects a solid block behind the track");
        mc.level.setBlockAndUpdate(solidOccluder, Blocks.AIR.defaultBlockState());
        mc.gameRenderer.pick(1);
        check(BpConnectorPickingClient.selectedEndpoint != null
                        && BpConnectorPickingClient.selectedEndpoint.endpoint().getBlockPos().equals(AIR_A),
                "client retargets the rail-occluded brake-cylinder port");
        checkBlockHit(mc, AIR_A, "rail-occluded first brake-cylinder hose face");
        postUse(mc);
    }

    private static void checkFirstCylinderClick(Minecraft mc) {
        Direction firstFace = PneumaticEndpointBlock.getFront(bpEndpoint(mc, AIR_A).getBlockState());
        check(bpEndpoint(mc, AIR_A).getLink(firstFace) == null,
                "first cylinder click waits for second endpoint");
    }

    private static void beginCylinderSecondClick(Minecraft mc) {
        // Keep the camera below the track head so this click exercises the
        // rail-occluded port picker instead of falling back to a direct hit.
        BlockPos cameraClearance = new BlockPos(2, 79, 9);
        mc.level.setBlockAndUpdate(cameraClearance, Blocks.AIR.defaultBlockState());
        mc.getSingleplayerServer().execute(() -> mc.getSingleplayerServer().overworld()
                .setBlockAndUpdate(cameraClearance, Blocks.AIR.defaultBlockState()));
        teleportPlayer(mc, 2.5, 78.63, 9.5);
        var second = bpEndpoint(mc, AIR_B);
        Vec3 target = PneumaticEndpointBlock.cablePortPosition(second,
                PneumaticEndpointBlock.getFront(second.getBlockState()));
        aim(mc, target);
        Vec3 eye = mc.player.getEyePosition();
        var raw = mc.level.clip(new ClipContext(eye, target,
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        check(raw.getType() == HitResult.Type.BLOCK && raw.getBlockPos().equals(PORT_RAIL),
                "vanilla ray is blocked by the rail before the second brake-cylinder port"
                        + " eye=" + eye + " target=" + target + " raw=" + raw.getType()
                        + "/" + raw.getBlockPos() + "/" + raw.getLocation());
        mc.gameRenderer.pick(1);
        String hit = mc.hitResult instanceof BlockHitResult blockHit
                ? blockHit.getBlockPos() + "/" + blockHit.getLocation()
                        + "/" + mc.level.getBlockState(blockHit.getBlockPos())
                : String.valueOf(mc.hitResult);
        System.out.println("BP_INTERACTION_SECOND_CYLINDER_PICK selected=" + BpConnectorPickingClient.selectedEndpoint
                + " hit=" + hit + " target=" + target + " eye=" + eye
                + " view=" + mc.player.getViewVector(1));
        check(BpConnectorPickingClient.selectedEndpoint != null
                        && BpConnectorPickingClient.selectedEndpoint.endpoint().getBlockPos().equals(AIR_B),
                "client selects the second brake-cylinder port");
        checkBlockHit(mc, AIR_B, "second brake-cylinder hose face");
        postUse(mc);
    }

    private static void checkCylinderLink(Minecraft mc) {
        var first = bpEndpoint(mc, AIR_A);
        var second = bpEndpoint(mc, AIR_B);
        Direction firstFace = PneumaticEndpointBlock.getFront(first.getBlockState());
        Direction secondFace = PneumaticEndpointBlock.getFront(second.getBlockState());
        var serverEndpoints = PneumaticLinkManager.getEndpoints(mc.getSingleplayerServer().overworld());
        var serverFirst = serverEndpoints.stream().filter(endpoint -> endpoint.getBlockPos().equals(AIR_A)).findFirst().orElse(null);
        var serverSecond = serverEndpoints.stream().filter(endpoint -> endpoint.getBlockPos().equals(AIR_B)).findFirst().orElse(null);
        System.out.println("BP_INTERACTION_SERVER_CYLINDERS first="
                + (serverFirst == null ? "missing" : serverFirst.getLink(firstFace)) + " second="
                + (serverSecond == null ? "missing" : serverSecond.getLink(secondFace))
                + " serverItem=" + mc.getSingleplayerServer().getPlayerList()
                .getPlayer(mc.player.getUUID()).getMainHandItem()
                + " serverRightClickCount=" + serverRightClickCount);
        check(serverFirst != null && serverSecond != null && serverFirst.getLink(firstFace) != null
                        && serverFirst.getLink(firstFace).matches(serverSecond),
                "server stores first reciprocal BP link");
        check(serverFirst != null && serverSecond != null && serverSecond.getLink(secondFace) != null
                        && serverSecond.getLink(secondFace).matches(serverFirst),
                "server stores second reciprocal BP link");
        check(first.getLink(firstFace) != null && first.getLink(firstFace).matches(second),
                "first cylinder stores reciprocal BP link on client");
        check(second.getLink(secondFace) != null && second.getLink(secondFace).matches(first),
                "second cylinder stores reciprocal BP link on client");
    }

    private static BpConnectorBlockEntity bp(Minecraft mc, BlockPos pos) {
        return (BpConnectorBlockEntity) mc.level.getBlockEntity(pos);
    }

    private static PneumaticEndpointBlockEntity bpEndpoint(Minecraft mc, BlockPos pos) {
        return (PneumaticEndpointBlockEntity) mc.level.getBlockEntity(pos);
    }

    private static void postUse(Minecraft mc) {
        var event = new InputEvent.InteractionKeyMappingTriggered(1, mc.options.keyUse, InteractionHand.MAIN_HAND);
        NeoForge.EVENT_BUS.post(event);
        check(event.isCanceled(), "custom BP interaction packet is consumed");
    }

    private static void teleportPlayer(Minecraft mc, double x, double y, double z) {
        mc.player.setPos(x, y, z);
        mc.getSingleplayerServer().execute(() -> {
            var player = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
            if (player != null) player.setPos(x, y, z);
        });
    }

    private static void checkBlockHit(Minecraft mc, BlockPos expected, String label) {
        String detail = mc.hitResult instanceof BlockHitResult hit
                ? "pos=" + hit.getBlockPos() + " loc=" + hit.getLocation()
                        + " state=" + mc.level.getBlockState(hit.getBlockPos())
                        + " eye=" + mc.player.getEyePosition()
                        + " view=" + mc.player.getViewVector(1)
                : String.valueOf(mc.hitResult);
        check(mc.hitResult instanceof BlockHitResult hit && hit.getBlockPos().equals(expected),
                label + " " + detail);
    }

    private static void aim(Minecraft mc, Vec3 target) {
        Vec3 delta = target.subtract(mc.player.getEyePosition());
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(delta.y,
                Math.hypot(delta.x, delta.z)));
        mc.player.setYRot(yaw);
        mc.player.setXRot(pitch);
        var server = mc.getSingleplayerServer();
        if (server != null && mc.player != null) {
            var playerId = mc.player.getUUID();
            var applied = new java.util.concurrent.CountDownLatch(1);
            server.execute(() -> {
                var serverPlayer = server.getPlayerList().getPlayer(playerId);
                if (serverPlayer != null) {
                    serverPlayer.setYRot(yaw);
                    serverPlayer.setXRot(pitch);
                }
                applied.countDown();
            });
            try {
                if (!applied.await(2, java.util.concurrent.TimeUnit.SECONDS))
                    throw new AssertionError("server did not receive test aim in time");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError("interrupted while syncing test aim", interrupted);
            }
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        System.out.println("BP_INTERACTION_CHECK " + message);
    }
}
