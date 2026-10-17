package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import com.shanhaii.dashpanels.reverser.content.KeyedReverserModule;
import com.shanhaii.dashpanels.reverser.content.MultiValveModule;
import com.shanhaii.dashpanels.reverser.content.SingleValveModule;
import com.shanhaii.dashpanels.reverser.index.ReverserItems;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.ModuleHitResult;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.index.PanelDataComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/**
 * Restores keyed-module interactions when a physical body's selection packet
 * arrives late or points at a stale global position.
 */
@Mixin(AbstractPanelBlockEntity.class)
public abstract class MixinAbstractPanelBlockEntity {
    @Inject(method = "onItemUse", at = @At("HEAD"), cancellable = true)
    private void shanhaii$tryKeyedModules(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                          Player player, BlockHitResult hitResult,
                                          CallbackInfoReturnable<ItemInteractionResult> cir) {
        if (level.isClientSide() || stack.isEmpty() || player == null || !isKeyedItem(stack)) {
            return;
        }

        AbstractPanelBlockEntity panel = (AbstractPanelBlockEntity) (Object) this;
        if (!SableDashpanelsAccess.isWithinInteractionRange(player, panel.getBlockPos())) {
            cir.setReturnValue(ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION);
            return;
        }

        boolean boundKey = stack.has(PanelDataComponents.BOUND_MODULE.get());
        Module selected = selectedKeyedModule(panel, player, stack);
        if (selected != null) {
            ItemInteractionResult result = tryItemUse(selected, stack, level, player);
            if (result == ItemInteractionResult.SUCCESS) {
                acceptInteraction(panel, player, selected);
                cir.setReturnValue(result);
                return;
            }
        }

        List<Module> candidates = keyedCandidates(panel, stack);
        if (boundKey) {
            // A bound key may be tested against every same-type module; each
            // module still validates its own UUID before accepting it.
            for (Module candidate : candidates) {
                if (candidate == selected) {
                    continue;
                }
                ItemInteractionResult result = tryItemUse(candidate, stack, level, player);
                if (result == ItemInteractionResult.SUCCESS) {
                    acceptInteraction(panel, player, candidate);
                    cir.setReturnValue(result);
                    return;
                }
            }
        } else if (selected == null && candidates.size() == 1) {
            // Never bind a fresh key to an arbitrary first module when several
            // identical modules share a panel.
            ItemInteractionResult result = tryItemUse(candidates.get(0), stack, level, player);
            if (result == ItemInteractionResult.SUCCESS) {
                acceptInteraction(panel, player, candidates.get(0));
                cir.setReturnValue(result);
                return;
            }
        }
    }

    @Inject(method = "onUse", at = @At("HEAD"), cancellable = true)
    private void shanhaii$tryKeyedExtraction(BlockState state, Level level, BlockPos pos, Player player,
                                              BlockHitResult hitResult,
                                              CallbackInfoReturnable<InteractionResult> cir) {
        if (level.isClientSide() || player == null || !player.isShiftKeyDown()) {
            return;
        }

        AbstractPanelBlockEntity panel = (AbstractPanelBlockEntity) (Object) this;
        if (!SableDashpanelsAccess.isWithinInteractionRange(player, panel.getBlockPos())) {
            cir.setReturnValue(InteractionResult.PASS);
            return;
        }

        Module selected = selectedKeyedModule(panel, player, ItemStack.EMPTY);
        if (selected != null) {
            InteractionResult result = tryUse(selected, level, player);
            if (result == InteractionResult.SUCCESS) {
                acceptInteraction(panel, player, selected);
                cir.setReturnValue(result);
                return;
            }
        }

        // A stale selection is common while a Sable body is moving. Fall back
        // only when the panel has one keyed module, avoiding extraction from an
        // unrelated valve on a densely populated panel.
        List<Module> candidates = allKeyedCandidates(panel);
        if (selected == null && candidates.size() == 1) {
            InteractionResult result = tryUse(candidates.get(0), level, player);
            if (result == InteractionResult.SUCCESS) {
                acceptInteraction(panel, player, candidates.get(0));
                cir.setReturnValue(result);
            }
        }
    }

    private static ItemInteractionResult tryItemUse(Module module, ItemStack stack, Level level, Player player) {
        try {
            return module.onItemUse(new ModuleHitResult(Vec3.ZERO), stack, level, player);
        } catch (RuntimeException ignored) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
    }

    private static InteractionResult tryUse(Module module, Level level, Player player) {
        try {
            return module.onUse(new ModuleHitResult(Vec3.ZERO), level, player);
        } catch (RuntimeException ignored) {
            return InteractionResult.PASS;
        }
    }

    private static void acceptInteraction(AbstractPanelBlockEntity panel, Player player, Module module) {
        panel.setSelectedModule(player, Vec3.ZERO, module.getName());
        panel.setChanged();
        panel.blockChanged();
    }

    private static Module selectedKeyedModule(AbstractPanelBlockEntity panel, Player player, ItemStack stack) {
        try {
            String name = panel.getSelectedModule(player);
            Module selected = name == null || name.isEmpty() ? null : panel.getModule(name);
            return selected != null && isKeyedModule(selected)
                    && (stack.isEmpty() || matchesItem(selected, stack)) ? selected : null;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static List<Module> keyedCandidates(AbstractPanelBlockEntity panel, ItemStack stack) {
        List<Module> candidates = new ArrayList<>();
        for (Module module : panel.getModules().values()) {
            if (isKeyedModule(module) && matchesItem(module, stack)) {
                candidates.add(module);
            }
        }
        return candidates;
    }

    private static List<Module> allKeyedCandidates(AbstractPanelBlockEntity panel) {
        List<Module> candidates = new ArrayList<>();
        for (Module module : panel.getModules().values()) {
            if (isKeyedModule(module)) {
                candidates.add(module);
            }
        }
        return candidates;
    }

    private static boolean isKeyedItem(ItemStack stack) {
        return stack.is(ReverserItems.KEYED_REVERSER_KEY.get())
                || stack.is(ReverserItems.SINGLEVALVE_CONTROLLER.get())
                || stack.is(ReverserItems.MULTIVALVE_CONTROLLER.get());
    }

    private static boolean matchesItem(Module module, ItemStack stack) {
        if (module instanceof KeyedReverserModule) {
            return stack.is(ReverserItems.KEYED_REVERSER_KEY.get());
        }
        if (module instanceof SingleValveModule) {
            return stack.is(ReverserItems.SINGLEVALVE_CONTROLLER.get());
        }
        if (module instanceof MultiValveModule) {
            return stack.is(ReverserItems.MULTIVALVE_CONTROLLER.get());
        }
        return false;
    }

    private static boolean isKeyedModule(Module module) {
        return module instanceof KeyedReverserModule
                || module instanceof SingleValveModule
                || module instanceof MultiValveModule;
    }
}
