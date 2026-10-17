package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.content.ELControllerBlockEntity;
import com.shanhaii.dashpanels.reverser.content.ELControllerRenderer;
import dev.ryanhcode.sable.companion.SableCompanion;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.api.panel.PanelModulesHitHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * PanelModulesHitHandler compares a player world position with the panel's
 * local sub-level position. Use Sable's conversion-aware distance instead.
 */
@Mixin(PanelModulesHitHandler.class)
public abstract class MixinPanelModulesHitHandler {
    @Inject(method = "clipPanel", at = @At("HEAD"), cancellable = true)
    private static void shanhaii$clipElController(Vec3 eye, Vec3 view,
                                                   AbstractPanelBlockEntity panel, float partialTick,
                                                   CallbackInfoReturnable<Double> cir) {
        if (!(panel instanceof ELControllerBlockEntity elController)) {
            return;
        }

        LocalPlayer player = Minecraft.getInstance().player;
        cir.setReturnValue(ELControllerRenderer.clipPanelDistance(
                elController, eye, view, player, partialTick));
    }

    @Inject(method = "invalid", at = @At("HEAD"), cancellable = true)
    private static void shanhaii$checkSubLevelDistance(AbstractPanelBlockEntity panel,
                                                       CallbackInfoReturnable<Boolean> cir) {
        if (panel.isRemoved()) {
            cir.setReturnValue(true);
            return;
        }

        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            cir.setReturnValue(true);
            return;
        }

        double reach = player.blockInteractionRange() + 2.0d;
        Vec3 eye = SableCompanion.INSTANCE.getEyePositionInterpolated(player, 1.0f);
        Vec3 panelPosition = SableCompanion.INSTANCE.projectOutOfSubLevel(
                player.level(), panel.getBlockPos().getCenter());
        double distance = eye.distanceToSqr(panelPosition);
        cir.setReturnValue(distance > reach * reach);
    }
}
