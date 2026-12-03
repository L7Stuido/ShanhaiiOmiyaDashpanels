package jp.omiyalab.omiyasignals.client;

import jp.omiyalab.omiyasignals.OmiyaSignals;
import jp.omiyalab.omiyasignals.network.WebUiPackets;
import java.net.InetSocketAddress;
import java.net.URI;

import jp.omiyalab.omiyasignals.block.AtsResponderBlockEntity;
import jp.omiyalab.omiyasignals.block.OmiyaBlocks;
import jp.omiyalab.omiyasignals.network.OmiyaNetwork;
import jp.omiyalab.omiyasignals.network.WebUiOpenPayload;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Opens the server-owned dispatch console for every player after login. */
@EventBusSubscriber(value = Dist.CLIENT, modid = "omiyasignals")
public final class OmiyaClientEvents {
    private static boolean opened;
    private static LocalDispatchConsole console;
    private OmiyaClientEvents() {}

    static {
        jp.omiyalab.omiyasignals.network.WaysidePackets.openClient=SignalEditor::open;
        jp.omiyalab.omiyasignals.network.WaysidePackets.receiveCode=SignalEditor::power;
        OmiyaNetwork.webUiClientHandler = OmiyaClientEvents::openWebUi;
        OmiyaNetwork.webReply = packet -> {
            if (console != null) console.reply(packet);
        };
    }

    private static void openWebUi(WebUiOpenPayload packet) {
        if (opened || packet == null) return;
        Minecraft minecraft = Minecraft.getInstance();
        var connection = minecraft.getConnection();
        if (connection == null) return;
        URI backup = null;
        try {
            URI candidate = URI.create(packet.url().replace("__SERVER_HOST__", remoteHost(minecraft)));
            if (("http".equalsIgnoreCase(candidate.getScheme()) || "https".equalsIgnoreCase(candidate.getScheme()))
                    && candidate.getHost() != null && candidate.getRawUserInfo() == null && candidate.getRawFragment() != null
                    && candidate.getRawFragment().matches("token=[A-Za-z0-9_-]+")) backup = candidate;
        } catch (IllegalArgumentException ignored) {}
        URI page = backup;
        if (connection.hasChannel(WebUiPackets.Request.TYPE)
                && connection.hasChannel(WebUiPackets.Reply.TYPE)) {
            try {
                console = new LocalDispatchConsole(request -> {
                    if (!connection.getConnection().isConnected()) throw new IllegalStateException("游戏连接已关闭");
                    connection.send(request);
                }, backup);
                page = console.browserUri();
            } catch (java.io.IOException | RuntimeException failure) {
                OmiyaSignals.LOGGER.warn("Unable to start local dispatch console", failure);
            }
        }
        if (page != null) {
            opened = true;
            Util.getPlatform().openUri(page);
        } else if (minecraft.player != null) {
            minecraft.player.displayClientMessage(net.minecraft.network.chat.Component.literal("调度网页连接失败，请检查本机监听权限和服务端 HTTP 配置。"), false);
        }
    }

    private static String remoteHost(Minecraft minecraft) {
        try {
            if (minecraft.getConnection() != null && minecraft.getConnection().getConnection().getRemoteAddress() instanceof InetSocketAddress address) {
                String host = address.getHostString();
                if (host != null && !host.isBlank()) return host.contains(":") && !host.startsWith("[") ? "[" + host + "]" : host;
            }
        } catch (RuntimeException ignored) {
        }
        return "127.0.0.1";
    }

    @SubscribeEvent
    public static void drawSource(net.neoforged.neoforge.client.event.RenderLevelStageEvent event) {
        if (event.getStage()!=net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        var line=SignalEditor.highlight();
        if (line.isEmpty()) return;
        var camera=event.getCamera().getPosition();
        var stack=event.getPoseStack();
        stack.pushPose();
        stack.translate(-camera.x,.24-camera.y,-camera.z);
        var buffers=Minecraft.getInstance().renderBuffers().bufferSource();
        var layer=net.minecraft.client.renderer.RenderType.lines();
        var vertices=buffers.getBuffer(layer);
        var end=line.getLast();
        net.minecraft.client.renderer.LevelRenderer.renderLineBox(stack,vertices,
                new net.minecraft.world.phys.AABB(end.x()-.12,end.y()-.12,end.z()-.12,end.x()+.12,end.y()+.12,end.z()+.12),1,.82f,.18f,1);
        for(int i=1;i<line.size();i++){
            var a=line.get(i-1);var b=line.get(i);
            var start=new net.minecraft.world.phys.Vec3(a.x(),a.y(),a.z());
            var tip=new net.minecraft.world.phys.Vec3(b.x(),b.y(),b.z());
            drawLine(stack.last(),vertices,start,tip);
            if(i==line.size()-1){
                var dir=tip.subtract(start).normalize();
                var side=new net.minecraft.world.phys.Vec3(dir.z,0,-dir.x).scale(.32);
                var foot=tip.subtract(dir.scale(.8));
                drawLine(stack.last(),vertices,foot.add(side),tip);
                drawLine(stack.last(),vertices,foot.subtract(side),tip);
            }
        }
        buffers.endBatch(layer);
        stack.popPose();
    }

    private static void drawLine(com.mojang.blaze3d.vertex.PoseStack.Pose pose,com.mojang.blaze3d.vertex.VertexConsumer v,
            net.minecraft.world.phys.Vec3 a, net.minecraft.world.phys.Vec3 b) {
        var d=b.subtract(a).normalize();
        for(var p:java.util.List.of(a,b))
            v.addVertex(pose,(float)p.x,(float)p.y,(float)p.z).setColor(80,255,219,255).setNormal(pose,(float)d.x,(float)d.y,(float)d.z);
    }

    /** Opens the ATS-S name editor before vanilla tries to use the held item. */
    @SubscribeEvent
    public static void responderRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().isClientSide
            || !event.getLevel().getBlockState(event.getPos()).is(OmiyaBlocks.ATS_RESPONDER.get())) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        // A right-click can be raised for both hands by vanilla or another
        // interaction hook. The first event opens the editor; ignore a second
        // event for the same target while that editor is already displayed.
        if (minecraft.screen instanceof AtsResponderScreen) {
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
            return;
        }

        String trainName = "";
        String driverName = "";
        String trainNumber = "";
        String color = "";
        boolean active = false;
        if (event.getLevel().getBlockEntity(event.getPos()) instanceof AtsResponderBlockEntity responder) {
            trainName = responder.trainName();
            driverName = responder.driverName();
            trainNumber = responder.trainNumber();
            color = responder.color();
            active = responder.active();
        }

        minecraft.setScreen(new AtsResponderScreen(event.getPos(), trainName, driverName, active, trainNumber, color));
        // Cancel the interaction so a held block/tool is never consumed or placed
        // while the editor is opening. The serverbound interaction is still sent
        // with a successful result, and the save button uses its own payload.
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void loggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        if (console != null) console.close();
        console = null;
        opened = false;
    }
}
