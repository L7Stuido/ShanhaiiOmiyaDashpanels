package jp.omiyalab.omiyasignals.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.shanhaii.omiyadashpanels.operations.RailwayOperations;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerLevel.class)
abstract class ServerDayLengthMixin {
    @WrapOperation(method = "tickTime", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;advanceDaytime()J"))
    private long omiyasignals$daylight(ServerLevel world, Operation<Long> original) {
        if (world.dimension() == Level.OVERWORLD) {
            var operations = RailwayOperations.get(world.getServer());
            if (operations.hasRealDayLength()) return operations.advanceRealDay(world);
        }
        return original.call(world);
    }
}
