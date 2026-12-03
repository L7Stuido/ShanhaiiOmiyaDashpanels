package cn.wanggong.railbrakes;

import cn.wanggong.railbrakes.item.CouplerLinkWireItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

@EventBusSubscriber(modid = RailBrakes.MOD_ID)
public final class CouplerLinkInteractionEvents {
    private CouplerLinkInteractionEvents() { }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof ServerPlayer player)
                || !(event.getItemStack().getItem() instanceof CouplerLinkWireItem)) return;
        var target = event.getLevel().getBlockEntity(event.getPos());
        if (!SimurailCouplerLinkManager.isSimurailCoupler(target)) return;

        boolean paired = SimurailCouplerLinkManager.pairWithCoupler(player, target);
        event.setCancellationResult(paired ? InteractionResult.SUCCESS : InteractionResult.FAIL);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SimurailCouplerLinkManager.forgetPlayer(event.getEntity().getUUID());
    }
}
