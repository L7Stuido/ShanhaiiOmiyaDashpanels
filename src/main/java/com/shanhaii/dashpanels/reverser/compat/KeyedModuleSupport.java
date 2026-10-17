package com.shanhaii.dashpanels.reverser.compat;

import moth.boxxed.panels.content.modules.key_switch.BoundModule;
import moth.boxxed.panels.index.PanelDataComponents;
import moth.boxxed.panels.util.ShortUUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Shared binding rules for the add-on's movable key modules. */
public final class KeyedModuleSupport {
    private KeyedModuleSupport() {
    }

    /**
     * UUID is the stable identity. The position fallback only repairs old data that lost key_id
     * while the key was still at its original panel position.
     */
    public static ShortUUID matchOrRecover(ShortUUID currentId, ItemStack stack, BlockPos currentPos) {
        BoundModule boundModule = getBoundModule(stack);
        if (boundModule == null || currentPos == null) {
            return null;
        }
        if (currentId != null) {
            return currentId.equals(boundModule.uuid()) ? currentId : null;
        }
        return boundModule.pos().equals(currentPos) ? boundModule.uuid() : null;
    }

    public static void updateBoundPosition(ItemStack stack, BlockPos currentPos) {
        BoundModule boundModule = getBoundModule(stack);
        if (boundModule != null && currentPos != null && !boundModule.pos().equals(currentPos)) {
            stack.set(
                    PanelDataComponents.BOUND_MODULE.get(),
                    new BoundModule(currentPos, boundModule.uuid())
            );
        }
    }

    /** Returns the Dashpanels binding only when its payload is complete. */
    public static BoundModule getBoundModule(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        BoundModule boundModule = stack.get(PanelDataComponents.BOUND_MODULE.get());
        if (boundModule == null || boundModule.pos() == null || boundModule.uuid() == null) {
            return null;
        }
        return boundModule;
    }

    /**
     * Delivers an item without silently deleting it when the inventory is full.
     * Inventory.add mutates the supplied stack to contain any remainder.
     */
    public static void giveToPlayer(Player player, ItemStack stack) {
        if (player == null || stack == null || stack.isEmpty()) {
            return;
        }

        ItemStack remaining = stack.copy();
        player.getInventory().add(remaining);
        if (!remaining.isEmpty()) {
            player.drop(remaining, false);
        }
    }
}
