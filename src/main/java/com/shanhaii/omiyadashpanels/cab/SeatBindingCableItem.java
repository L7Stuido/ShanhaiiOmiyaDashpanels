package com.shanhaii.omiyadashpanels.cab;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import java.util.*;

/** Server-side selection; never trusts position tags on copied item stacks. */
public final class SeatBindingCableItem extends Item {
    private record Pending(ServerLevel level, BlockPos pos, UUID body, boolean seat, long expires) {}
    private static final Map<UUID, Pending> PENDING = new HashMap<>();
    public SeatBindingCableItem(Properties properties) { super(properties.stacksTo(1)); }
    public static void clear() { PENDING.clear(); }
    public static void forget(UUID player) { PENDING.remove(player); }
    static void forgetMoved(ServerLevel level, Set<BlockPos> positions) {
        PENDING.values().removeIf(p -> p.level == level && positions.contains(p.pos));
    }
    public static void interact(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getItemStack().getItem() instanceof SeatBindingCableItem)) return;
        event.setCanceled(true); event.setCancellationResult(InteractionResult.SUCCESS);
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var player = event.getEntity(); BlockPos pos = event.getPos().immutable();
        if (!player.mayBuild() || !SableDashpanelsAccess.isWithinInteractionRange(player, pos)) return;
        boolean seat = CabBindings.isSeat(level, pos);
        boolean panel = SableDashpanelsAccess.findBlockEntity(level, pos) instanceof AbstractPanelBlockEntity;
        if (!seat && !panel) return;
        PENDING.values().removeIf(p -> p.level.getGameTime() > p.expires);
        if (player.isShiftKeyDown()) {
            CabBindings.get(level).remove(pos); PENDING.remove(player.getUUID()); message(player, "removed"); return;
        }
        Pending pending = PENDING.remove(player.getUUID());
        if (pending == null || pending.level != level || pending.seat == seat) {
            PENDING.put(player.getUUID(), new Pending(level, pos, CabBindings.bodyId(level, pos), seat, level.getGameTime() + 1200)); message(player, "selected"); return;
        }
        if (!Objects.equals(pending.body, CabBindings.bodyId(level, pending.pos))
                || (pending.seat ? !CabBindings.isSeat(level, pending.pos)
                    : !(SableDashpanelsAccess.findBlockEntity(level, pending.pos) instanceof AbstractPanelBlockEntity))) {
            message(player, "failed"); return;
        }
        boolean success = CabBindings.get(level).bind(level, seat ? pos : pending.pos, seat ? pending.pos : pos);
        if(success){var cab=CabBindings.get(level).at(seat?pos:pending.pos);if(cab!=null&&cab.editors.isEmpty()){cab.editors.add(player.getUUID());CabBindings.get(level).setDirty();}}
        message(player, success ? "bound" : "failed");
    }
    private static void message(net.minecraft.world.entity.player.Player player, String id) {
        player.displayClientMessage(Component.translatable("cab.reverser_addon." + id), true);
    }
}
