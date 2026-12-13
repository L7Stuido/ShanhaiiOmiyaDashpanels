package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import com.shanhaii.dashpanels.reverser.compat.PanelPacketValidation;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.network.ModulesNetwork;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.network.packet.PlaceModulePacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.network.handling.ServerPayloadContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Restores server-side module placement on physical panels and checks the held item. */
@Mixin(PlaceModulePacket.class)
public abstract class MixinPlaceModulePacket {
    @Inject(method = "handle", at = @At("HEAD"), cancellable = true)
    private void shanhaii$handlePlotPlacement(ServerPayloadContext context, CallbackInfo ci) {
        PlaceModulePacket packet = (PlaceModulePacket) (Object) this;
        Level level = context.player().level();
        BlockEntity blockEntity = SableDashpanelsAccess.findBlockEntity(level, packet.pos());
        if (!(blockEntity instanceof AbstractPanelBlockEntity panel)) {
            return;
        }

        if (!SableDashpanelsAccess.isWithinInteractionRange(context.player(), packet.pos())) {
            ci.cancel();
            return;
        }

        if (packet.moduleInfo() == null
                || packet.moduleInfo().x() < 0 || packet.moduleInfo().y() < 0
                || packet.moduleInfo().x() > 256 || packet.moduleInfo().y() > 256) {
            ci.cancel();
            return;
        }

        Module module;
        try {
            module = packet.moduleInfo().create(level.registryAccess());
        } catch (RuntimeException ignored) {
            module = null;
        }
        if (module == null) {
            ci.cancel();
            return;
        }

        ItemStack inHandStack = context.player().getMainHandItem();
        module = com.shanhaii.omiyadashpanels.instrument.Workshop.placement(module, inHandStack, packet.moduleInfo().x(), packet.moduleInfo().y(), level.registryAccess());
        if (module == null || inHandStack.isEmpty() || inHandStack.getCount() < 1
                || module.type == null || !inHandStack.is(module.type.associatedItem)
                || !PanelPacketValidation.fitsContentArea(panel, module)
                || panel.collidesWithOther(module)
                || panel.getModules().size() >= 192) {
            ci.cancel();
            return;
        }

        ModulesNetwork network;
        String generatedName;
        try {
            network = panel.getOrCreate();
            generatedName = network == null ? null : network.validateName(null, packet.moduleInfo());
        } catch (RuntimeException ignored) {
            network = null;
            generatedName = null;
        }
        if (network == null || !PanelPacketValidation.isSafeModuleName(generatedName)
                || !panel.tryAddModule(generatedName, module)) {
            ci.cancel();
            return;
        }

        if (!context.player().isCreative()) {
            inHandStack.shrink(1);
        }
        panel.networkUpdate(network);
        panel.reconstructItems();
        panel.setChanged();
        panel.blockChanged();
        ci.cancel();
    }
}
