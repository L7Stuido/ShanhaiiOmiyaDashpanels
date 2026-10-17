package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import com.shanhaii.dashpanels.reverser.compat.PanelPacketValidation;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.network.packet.SelectedModulePacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.ServerPayloadContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps server-side module selection in sync for physical panels. */
@Mixin(SelectedModulePacket.class)
public abstract class MixinSelectedModulePacket {
    @Inject(method = "handle", at = @At("HEAD"), cancellable = true)
    private void shanhaii$handlePlotSelection(ServerPayloadContext context, CallbackInfo ci) {
        SelectedModulePacket packet = (SelectedModulePacket) (Object) this;
        Level level = context.player().level();
        BlockEntity blockEntity = SableDashpanelsAccess.findBlockEntity(level, packet.pos());
        if (!(blockEntity instanceof AbstractPanelBlockEntity panel)) {
            return;
        }

        if (!SableDashpanelsAccess.isWithinInteractionRange(context.player(), packet.pos())) {
            ci.cancel();
            return;
        }

        String moduleName = packet.string();
        Vec3 location = packet.location().orElse(null);
        if (moduleName == null || moduleName.isEmpty()) {
            panel.setSelectedModule(context.player(), null, "");
            ci.cancel();
            return;
        }

        Module module = panel.getModule(moduleName);
        if (!PanelPacketValidation.isSafeModuleName(moduleName)
                || module == null
                || !PanelPacketValidation.isFinite(location)) {
            // Clear stale selection rather than leaving a server-side name
            // that can target a different module on the next click.
            panel.setSelectedModule(context.player(), null, "");
            ci.cancel();
            return;
        }

        panel.setSelectedModule(context.player(), location, moduleName);
        ci.cancel();
    }
}
