package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import com.shanhaii.omiyadashpanels.controls.ControlSessions;
import com.shanhaii.dashpanels.reverser.content.KeyedReverserModule;
import com.shanhaii.dashpanels.reverser.content.CouplingSocketModule;
import com.shanhaii.dashpanels.reverser.content.PanelGeometry;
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
public abstract class MixinAbstractPanelBlockEntity implements com.shanhaii.dashpanels.reverser.content.PanelTransformAccess,
        com.shanhaii.dashpanels.reverser.content.PanelNameAccess {
    @org.spongepowered.asm.mixin.Unique
    private com.shanhaii.dashpanels.reverser.content.PanelTransform sorr$transform = com.shanhaii.dashpanels.reverser.content.PanelTransform.IDENTITY;
    @Override public com.shanhaii.dashpanels.reverser.content.PanelTransform panelTransform() { return sorr$transform; }
    @Override public void panelTransform(com.shanhaii.dashpanels.reverser.content.PanelTransform value) { sorr$transform = value; }
    @org.spongepowered.asm.mixin.Unique
    private String sorr$panelName = "";
    @Override public String panelName() { return sorr$panelName; }
    @Override public void panelName(String value) {
        if (value == null) value = "";
        sorr$panelName = value.strip().substring(0, Math.min(128, value.strip().length()));
    }
    @Inject(method = "saveExternal", at = @At("TAIL"))
    private void sorr$saveTransform(net.minecraft.nbt.CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries,
                                    org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        tag.put("sorr_panel_transform", sorr$transform.save());
        tag.putString("sorr_panel_name", sorr$panelName);
    }
    @Inject(method = "loadAdditional", at = @At("TAIL"))
    private void sorr$loadTransform(net.minecraft.nbt.CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries,
                                    org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        sorr$transform = com.shanhaii.dashpanels.reverser.content.PanelTransform.load(tag.getCompound("sorr_panel_transform"));
        panelName(tag.getString("sorr_panel_name"));
    }
    /** Include displaced socket geometry in normal block-entity frustum tests. */
    public net.minecraft.world.phys.AABB getRenderBoundingBox() {
        var panel=(AbstractPanelBlockEntity)(Object)this;
        var bounds=com.shanhaii.dashpanels.reverser.content.PanelGeometry.bounds(panel);
        return panel.getLevel()!=null&&panel.getLevel().isClientSide()
                ?com.shanhaii.dashpanels.reverser.content.client.CouplingCableRenderer.renderBounds(panel,bounds):bounds;
    }

    @Inject(method = "onItemUse", at = @At("HEAD"), cancellable = true)
    private void shanhaii$tryKeyedModules(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                          Player player, BlockHitResult hitResult,
                                          CallbackInfoReturnable<ItemInteractionResult> cir) {
        if (player instanceof net.minecraft.server.level.ServerPlayer server
                && (stack.is(ReverserItems.COUPLING_CABLE.get()) || stack.is(ReverserItems.COUPLING_PLUG.get()))) {
            var socket = sorr$aimedSocket(server);
            if (socket != null) {
                cir.setReturnValue(socket.onItemUse(new ModuleHitResult(Vec3.ZERO), stack, level, player));
                return;
            }
        }
        if (level.isClientSide() && moth.boxxed.panels.api.module.ModuleType.isRegisteredModule(stack.getItem())) {
            cir.setReturnValue(moth.boxxed.panels.api.module.PlacementManager.tryPlaceModule()
                    ? ItemInteractionResult.SUCCESS : ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION);
            return;
        }
        if (!level.isClientSide() && player != null && !isKeyedItem(stack)
                && !stack.is(moth.boxxed.panels.index.PanelTags.Items.WRENCH) && couplingLocked(player, false)) {
            cir.setReturnValue(ItemInteractionResult.FAIL); return;
        }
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
        // Do not fall through to the native selected-module path after a lock
        // rejected the item; that path does not apply our authority checks.
        cir.setReturnValue(ItemInteractionResult.FAIL);
    }

    @Inject(method = "onUse", at = @At("HEAD"), cancellable = true)
    private void shanhaii$tryKeyedExtraction(BlockState state, Level level, BlockPos pos, Player player,
                                              BlockHitResult hitResult,
                                              CallbackInfoReturnable<InteractionResult> cir) {
        if (player instanceof net.minecraft.server.level.ServerPlayer server && player.getMainHandItem().isEmpty()) {
            var socket = sorr$aimedSocket(server);
            if (socket != null) {
                cir.setReturnValue(socket.onUse(new ModuleHitResult(Vec3.ZERO), level, player));
                return;
            }
        }
        if (!level.isClientSide() && player != null && couplingLocked(player, player.isShiftKeyDown())) {
            cir.setReturnValue(InteractionResult.FAIL); return;
        }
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

    @org.spongepowered.asm.mixin.injection.Redirect(method = "onUse", at = @At(value = "INVOKE",
            target = "Lmoth/boxxed/panels/api/module/Module;onUse(Lmoth/boxxed/panels/api/module/ModuleHitResult;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;)Lnet/minecraft/world/InteractionResult;"))
    private InteractionResult sorr$use(Module module, ModuleHitResult hit, Level level, Player player) {
        if (!(player instanceof net.minecraft.server.level.ServerPlayer server)) return module.onUse(hit, level, player);
        if (!ControlSessions.canOperate(server, module)) return InteractionResult.FAIL;
        var before = ControlSessions.operationValue(module);
        var result = module.onUse(hit, level, player);
        if (result.consumesAction()) ControlSessions.mouseFeedback(server, module, before);
        return result;
    }

    // The selection packet can lag behind the first right click, particularly
    // at the edge of a Sable plot. Reconstruct the nearest actual module.
    @org.spongepowered.asm.mixin.Unique
    private CouplingSocketModule sorr$aimedSocket(net.minecraft.server.level.ServerPlayer server) {
        var panel = (AbstractPanelBlockEntity) (Object) this;
        if (panel.getModules().values().stream().noneMatch(CouplingSocketModule.class::isInstance)) return null;
        Module nearest = null;
        double distance = Double.POSITIVE_INFINITY;
        for (var module : panel.getModules().values()) {
            var hit = PanelGeometry.serverHit(server, module);
            if (hit != null && hit.distanceSquared() < distance) {
                nearest = module;
                distance = hit.distanceSquared();
            }
        }
        // Exterior sockets can share a cab-bound panel with the desk. Socket
        // use validates reach, build permission and plug ownership independently.
        return nearest instanceof CouplingSocketModule socket ? socket : null;
    }

    private boolean couplingLocked(Player player, boolean keyInteraction) {
        AbstractPanelBlockEntity panel = (AbstractPanelBlockEntity) (Object) this;
        String selected = panel.getSelectedModule(player);
        Module module = selected == null ? null : panel.getModule(selected);
        if (!(keyInteraction ? com.shanhaii.dashpanels.reverser.content.TrainControlNetwork.keyInteractionLocked(module)
                : com.shanhaii.dashpanels.reverser.content.TrainControlNetwork.locked(module))) return false;
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.reverser_addon.coupling_locked"), true);
        // Undo predicted local button/lever movement, even if the authoritative value has not changed.
        if (player instanceof net.minecraft.server.level.ServerPlayer server && panel.getUpdatePacket() != null)
            server.connection.send(panel.getUpdatePacket());
        return true;
    }

    private static ItemInteractionResult tryItemUse(Module module, ItemStack stack, Level level, Player player) {
        if (com.shanhaii.dashpanels.reverser.content.TrainControlNetwork.keyInteractionLocked(module)) return ItemInteractionResult.FAIL;
        try {
            return module.onItemUse(new ModuleHitResult(Vec3.ZERO), stack, level, player);
        } catch (RuntimeException ignored) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
    }

    private static InteractionResult tryUse(Module module, Level level, Player player) {
        if (com.shanhaii.dashpanels.reverser.content.TrainControlNetwork.keyInteractionLocked(module)) return InteractionResult.FAIL;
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
