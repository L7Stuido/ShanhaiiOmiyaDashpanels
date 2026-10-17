package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.network.packet.SetPanelSkinPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.network.handling.ServerPayloadContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Queue;
import java.util.Set;

/** Keeps paint-brush skin updates working on Sable physical panels. */
@Mixin(SetPanelSkinPacket.class)
public abstract class MixinSetPanelSkinPacket {
    private static final int MAX_CONNECTED_PANELS = 4096;

    @Inject(method = "handle", at = @At("HEAD"), cancellable = true)
    private void shanhaii$handlePlotSkin(ServerPayloadContext context, CallbackInfo ci) {
        SetPanelSkinPacket packet = (SetPanelSkinPacket) (Object) this;
        Level level = context.player().level();
        if (packet.panelType() == null || packet.skin() == null || packet.skinColor() == null) {
            ci.cancel();
            return;
        }
        if (!(findPanel(level, packet.pos(), packet) instanceof AbstractPanelBlockEntity)) {
            return;
        }

        if (!SableDashpanelsAccess.isWithinInteractionRange(context.player(), packet.pos())) {
            ci.cancel();
            return;
        }

        if (packet.applyToAll()) {
            Set<BlockPos> visited = new HashSet<>();
            Queue<BlockPos> queue = new ArrayDeque<>();
            queue.add(packet.pos());
            while (!queue.isEmpty()) {
                if (visited.size() >= MAX_CONNECTED_PANELS) {
                    break;
                }
                BlockPos pos = queue.remove();
                if (!visited.add(pos)) {
                    continue;
                }

                if (applySkin(level, pos, packet)) {
                    for (Direction direction : Direction.values()) {
                        queue.add(pos.relative(direction));
                    }
                }
            }
        } else {
            applySkin(level, packet.pos(), packet);
        }
        ci.cancel();
    }

    private static AbstractPanelBlockEntity findPanel(Level level, BlockPos pos, SetPanelSkinPacket packet) {
        BlockEntity blockEntity = SableDashpanelsAccess.findBlockEntity(level, pos);
        if (blockEntity instanceof AbstractPanelBlockEntity panel
                && panel.getBlockState().is(packet.panelType().block)) {
            return panel;
        }
        return null;
    }

    private static boolean applySkin(Level level, BlockPos pos, SetPanelSkinPacket packet) {
        AbstractPanelBlockEntity panel = findPanel(level, pos, packet);
        if (panel == null) {
            return false;
        }
        panel.setSkin(packet.skin());
        panel.setSkinColor(packet.skinColor().orElse(0xFFFFFFFF));
        return true;
    }
}
