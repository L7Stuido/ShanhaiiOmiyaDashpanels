package com.shanhaii.dashpanels.reverser.content;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import java.util.*;

/** A server-owned, expiring two-click selection for each player. */
public final class CouplingCableItem extends Item {
    private record Pending(CouplingEndpointReference endpoint, ServerLevel level, long expires) { }
    private static final Map<UUID, Pending> PENDING = new HashMap<>();
    public CouplingCableItem(Properties properties) { super(properties.stacksTo(1)); }

    /**
     * NeoForge otherwise suppresses block use while the player is sneaking with
     * an item in hand.  The cable's sneak action is deliberately the disconnect
     * action, so let the panel block receive the click.
     */
    @Override
    public boolean doesSneakBypassUse(net.minecraft.world.item.ItemStack stack, LevelReader level,
                                      BlockPos pos, Player player) {
        return true;
    }
    @Override
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, TooltipContext context,
                                List<Component> lines, net.minecraft.world.item.TooltipFlag flag) {
        lines.add(Component.translatable("tooltip.reverser_addon.coupling_cable"));
    }
    public static void clear() { PENDING.clear(); }
    public static void forget(UUID player) { PENDING.remove(player); }
    public static ItemInteractionResult selectOrConnect(CouplingSocketModule socket, Level ignored, Player player) {
        return selectOrConnect(socket.port(0), ignored, player);
    }
    public static ItemInteractionResult selectOrConnect(CouplingPort port, Level ignored, Player player) {
        var socket = port.module();
        if (player.level().isClientSide()) return ItemInteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer serverPlayer) || !player.isAlive() || player.isSpectator()
                || !player.mayBuild() || !SableDashpanelsAccess.isWithinInteractionRange(player, socket.getParentPos())
                || CouplingPanels.root(socket) != serverPlayer.serverLevel()) return ItemInteractionResult.FAIL;
        ServerLevel level = serverPlayer.serverLevel();
        var current = port.reference();
        if (player.isShiftKeyDown()) {
            PENDING.remove(player.getUUID());
            CouplingPlugItem.cancelAt(level, current);
            CouplingNetworkSavedData.disconnect(level, current);
            message(player, "coupling_disconnected"); return ItemInteractionResult.SUCCESS;
        }
        if (!socket.isCoverOpen()) { message(player, "coupling_closed"); return ItemInteractionResult.FAIL; }
        PENDING.values().removeIf(p -> p.level().getGameTime() > p.expires());
        Pending pending = PENDING.remove(player.getUUID());
        if (pending == null || pending.level() != level) {
            PENDING.put(player.getUUID(), new Pending(current, level, level.getGameTime() + 1200));
            message(player, "coupling_start"); return ItemInteractionResult.SUCCESS;
        }
        if (pending.endpoint().sameSocket(current)) {
            message(player, "coupling_cancelled"); return ItemInteractionResult.SUCCESS;
        }
        var result = CouplingNetworkSavedData.install(level, pending.endpoint(), current);
        message(player, "coupling_" + result.name().toLowerCase(Locale.ROOT));
        // Consume rejected second clicks too, so the other hand cannot start a new selection.
        return ItemInteractionResult.SUCCESS;
    }
    private static void message(Player player, String key) {
        player.displayClientMessage(Component.translatable("message.reverser_addon." + key), true);
    }
}
