package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import com.shanhaii.omiyadashpanels.controls.ControlSessions;
import com.shanhaii.dashpanels.reverser.compat.PanelPacketValidation;
import moth.boxxed.panels.api.module.IExternalUpdatable;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.network.packet.DefaultModuleUpdatePacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.network.handling.ServerPayloadContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Handles Dashpanels hold-update packets when the target panel lives in a Sable sublevel. */
@Mixin(DefaultModuleUpdatePacket.class)
public abstract class MixinDefaultModuleUpdatePacket {
    @Inject(method = "handle", at = @At("HEAD"), cancellable = true)
    private void shanhaii$handlePlotUpdate(ServerPayloadContext context, CallbackInfo ci) {
        DefaultModuleUpdatePacket packet = (DefaultModuleUpdatePacket) (Object) this;
        Level level = context.player().level();
        BlockEntity blockEntity = SableDashpanelsAccess.findBlockEntity(level, packet.pos());
        if (!(blockEntity instanceof AbstractPanelBlockEntity panel)) {
            return;
        }

        if (!SableDashpanelsAccess.isWithinInteractionRange(context.player(), packet.pos())) {
            ci.cancel();
            return;
        }

        if (!PanelPacketValidation.isSafeModuleName(packet.moduleName())
                || !PanelPacketValidation.isSafeTag(packet.tag())) {
            ci.cancel();
            return;
        }

        if (!ControlSessions.canOperate(context.player(), panel.getModule(packet.moduleName()))) {
            ci.cancel();
            return;
        }
        if (com.shanhaii.dashpanels.reverser.content.TrainControlNetwork.locked(panel.getModule(packet.moduleName()))
                && !com.shanhaii.dashpanels.reverser.content.TrainControlNetwork.standbyValvePreparation(panel.getModule(packet.moduleName()), packet.tag())) {
            if (panel.getUpdatePacket() != null) context.player().connection.send(panel.getUpdatePacket());
            ci.cancel(); return;
        }
        if (panel.getModule(packet.moduleName()) instanceof IExternalUpdatable updatable) {
            try {
                var module = panel.getModule(packet.moduleName());
                var before = ControlSessions.operationValue(module);
                updatable.update(context.player(), packet.tag(), level.registryAccess());
                ControlSessions.mouseFeedback(context.player(), module, before);
                panel.setChanged();
                panel.blockChanged();
            } catch (RuntimeException ignored) {
                // Malformed client data must not disconnect the server thread.
            }
        }
        ci.cancel();
    }
}
