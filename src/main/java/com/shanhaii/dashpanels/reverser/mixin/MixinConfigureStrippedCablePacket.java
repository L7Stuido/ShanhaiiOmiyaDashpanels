package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import moth.boxxed.panels.content.cable.stripped.StrippedCableBlockEntity;
import moth.boxxed.panels.network.packet.ConfigureStrippedCablePacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.network.handling.ServerPayloadContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Resolves stripped-cable configuration in Sable physical levels. */
@Mixin(ConfigureStrippedCablePacket.class)
public abstract class MixinConfigureStrippedCablePacket {
    @Inject(method = "handle", at = @At("HEAD"), cancellable = true)
    private void shanhaii$handlePlotCable(ServerPayloadContext context, CallbackInfo ci) {
        ConfigureStrippedCablePacket packet = (ConfigureStrippedCablePacket) (Object) this;
        Level level = context.player().level();
        BlockEntity blockEntity = SableDashpanelsAccess.findBlockEntity(level, packet.pos());
        if (!(blockEntity instanceof StrippedCableBlockEntity cable) || packet.module() == null) {
            return;
        }

        if (!SableDashpanelsAccess.isWithinInteractionRange(context.player(), packet.pos())) {
            ci.cancel();
            return;
        }

        cable.setConfig(packet.module());
        ci.cancel();
    }
}
