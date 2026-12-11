package jp.omiyalab.omiyasignals;

import jp.omiyalab.omiyasignals.network.WebUiPackets;
import net.minecraft.server.level.ServerPlayer;
import jp.omiyalab.omiyasignals.block.OmiyaBlocks;
import net.minecraft.world.InteractionResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid = OmiyaSignals.MOD_ID)
public final class OmiyaEvents {
    private static OmiyaServerRuntime runtime;
    public static jp.omiyalab.omiyasignals.rail.RailSnapshotService snapshotsFor(net.minecraft.server.MinecraftServer server) {
        return runtime == null ? null : runtime.snapshotsFor(server);
    }

    public static void webRequest(ServerPlayer player, WebUiPackets.Request packet) {
        if (runtime != null) runtime.webRequest(player, packet);
    }

    public static void goggles(ServerPlayer player, jp.omiyalab.omiyasignals.network.GogglesPackets.Request request) {
        if (runtime != null) runtime.goggles(player, request);
    }

    private OmiyaEvents() {
    }

    @SubscribeEvent
    public static void serverStarted(ServerStartedEvent event) {
        runtime = new OmiyaServerRuntime(event.getServer());
        runtime.start();
    }

    @SubscribeEvent
    public static void serverTick(ServerTickEvent.Post event) {
        if (runtime != null) {
            runtime.tick();
        }
    }

    @SubscribeEvent
    public static void playerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (runtime != null && event.getEntity() instanceof ServerPlayer player) {
            runtime.openWebUi(player);
        }
    }

    @SubscribeEvent
    public static void playerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (runtime != null && event.getEntity() instanceof ServerPlayer player) {
            runtime.closeWebUi(player);
        }
    }

    /**
     * The client opens the responder editor and cancels its local interaction,
     * but vanilla still sends the predicted use packet to the server. Cancel
     * the matching server event as well so a held item's onItemUseFirst/useOn
     * hook cannot run before the responder GUI payload is submitted. This is
     * intentionally common-side and applies to both main and off hand.
     */
    @SubscribeEvent
    public static void responderRightClick(PlayerInteractEvent.RightClickBlock event) {
        if(event.getLevel().getBlockState(event.getPos()).is(OmiyaBlocks.OMIYA_SIGNAL.get())
                && jp.omiyalab.omiyasignals.network.WaysidePackets.wrench(event.getItemStack())){
            event.setCancellationResult(InteractionResult.SUCCESS);event.setCanceled(true);
            if(event.getEntity() instanceof ServerPlayer player)jp.omiyalab.omiyasignals.network.WaysidePackets.open(player,event.getPos());
            return;
        }
        if (event.getLevel().isClientSide
            || !event.getLevel().getBlockState(event.getPos()).is(OmiyaBlocks.ATS_RESPONDER.get())) {
            return;
        }
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void serverStopping(ServerStoppingEvent event) {
        if (runtime != null) {
            runtime.stop();
            runtime = null;
        }
    }
}
