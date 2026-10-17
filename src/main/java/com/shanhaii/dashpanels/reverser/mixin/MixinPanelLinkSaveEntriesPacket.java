package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.dashpanels.reverser.compat.SableDashpanelsAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.network.handling.ServerPayloadContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Method;
import java.util.Map;

/** Keeps the optional Create panel-link packet compatible without a Create compile dependency. */
@Mixin(targets = "moth.boxxed.panels.network.packet.PanelLinkSaveEntriesPacket")
public abstract class MixinPanelLinkSaveEntriesPacket {
    @Inject(method = "handle", at = @At("HEAD"), cancellable = true)
    private void shanhaii$handlePlotEntries(ServerPayloadContext context, CallbackInfo ci) {
        Object packet = this;
        try {
            BlockPos pos = (BlockPos) packet.getClass().getMethod("pos").invoke(packet);
            Level level = context.player().level();
            BlockEntity blockEntity = SableDashpanelsAccess.findBlockEntity(level, pos);
            if (blockEntity == null
                    || !"moth.boxxed.panels.compat.create.panel_link.PanelLinkBlockEntity"
                    .equals(blockEntity.getClass().getName())) {
                return;
            }

            if (!SableDashpanelsAccess.isWithinInteractionRange(context.player(), pos)) {
                ci.cancel();
                return;
            }

            Map<?, ?> entries = (Map<?, ?>) packet.getClass().getMethod("entries").invoke(packet);
            if (entries == null || entries.size() > 256 || entries.values().stream().anyMatch(entry -> entry == null)) {
                ci.cancel();
                return;
            }
            Object moduleEntries = blockEntity.getClass().getMethod("getModuleEntries").invoke(blockEntity);
            moduleEntries.getClass().getMethod("clearAll").invoke(moduleEntries);
            for (Object entry : entries.values()) {
                invokeCompatible(entry, "setPos", pos);
                invokeCompatible(entry, "setBe", blockEntity);
            }
            invokeCompatible(moduleEntries, "addAll", entries);
            Object network = blockEntity.getClass().getMethod("getOrCreate").invoke(blockEntity);
            invokeCompatible(blockEntity, "networkUpdate", network);
            ci.cancel();
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Leave the original handler available if the optional Create implementation changes.
        }
    }

    private static void invokeCompatible(Object target, String name, Object argument)
            throws ReflectiveOperationException {
        for (Method method : target.getClass().getMethods()) {
            if (!method.getName().equals(name) || method.getParameterCount() != 1
                    || !method.getParameterTypes()[0].isAssignableFrom(argument.getClass())) {
                continue;
            }
            method.invoke(target, argument);
            return;
        }
        throw new NoSuchMethodException(name);
    }
}
