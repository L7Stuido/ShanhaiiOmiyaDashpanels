package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.omiyadashpanels.api.TelemetryNetworkSavedData;
import com.shanhaii.omiyadashpanels.controls.ControlSessions;
import com.shanhaii.dashpanels.reverser.content.CouplingNetworkSavedData;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = SubLevelAssemblyHelper.class, remap = false)
public abstract class MixinSubLevelAssemblyHelper {
    @Inject(method = "moveBlocks(Lnet/minecraft/server/level/ServerLevel;Ldev/ryanhcode/sable/api/SubLevelAssemblyHelper$AssemblyTransform;Ljava/lang/Iterable;)V", at = @At("HEAD"))
    private static void markTelemetryPending(ServerLevel originLevel,
                                             SubLevelAssemblyHelper.AssemblyTransform transform,
                                             Iterable<BlockPos> movedBlocks, CallbackInfo ci) {
        ControlSessions.beforeAssembly(originLevel, movedBlocks);
        com.shanhaii.omiyadashpanels.operations.VehicleEndAssembly.before(originLevel,movedBlocks);
        TelemetryNetworkSavedData.markPendingAssembly(originLevel, movedBlocks);
    }

    @Inject(method = "moveBlocks(Lnet/minecraft/server/level/ServerLevel;Ldev/ryanhcode/sable/api/SubLevelAssemblyHelper$AssemblyTransform;Ljava/lang/Iterable;)V", at = @At("RETURN"))
    private static void remapTelemetry(ServerLevel originLevel,
                                       SubLevelAssemblyHelper.AssemblyTransform transform,
                                       Iterable<BlockPos> movedBlocks, CallbackInfo ci) {
        ServerLevel resultingLevel = transform.getLevel();
        com.shanhaii.omiyadashpanels.operations.VehicleEndAssembly.after(transform);
        com.shanhaii.omiyadashpanels.operations.RailwayOperations.remapAssembly(transform,movedBlocks);
        com.shanhaii.omiyadashpanels.cab.CabBindings.remapAssembly(originLevel, transform, movedBlocks);
        for (BlockPos oldPos : movedBlocks) {
            TelemetryNetworkSavedData.remapMovedBlock(originLevel, resultingLevel, oldPos, transform);
            CouplingNetworkSavedData.remapMovedBlock(originLevel, resultingLevel, oldPos, transform);
        }
    }
}
