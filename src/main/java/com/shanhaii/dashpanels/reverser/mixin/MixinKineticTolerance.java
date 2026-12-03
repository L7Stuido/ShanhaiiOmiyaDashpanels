package com.shanhaii.dashpanels.reverser.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.shanhaii.dashpanels.reverser.compat.KineticTolerance;
import com.shanhaii.omiyadashpanels.cab.CabConfig;
import com.simibubi.create.content.kinetics.RotationPropagator;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** Narrow edits to Create 6.0.10's existing checks; retain propagation and hard failures. */
@Mixin(RotationPropagator.class)
public abstract class MixinKineticTolerance {
    @ModifyExpressionValue(method="propagateNewSource", at=@At(value="INVOKE",target="Ljava/lang/Integer;intValue()I"), require=2, allow=2)
    private static int sorr$speedLimit(int original) {
        return KineticTolerance.enabled() ? Math.max(original, CabConfig.MAX_TRANSMITTED_RPM.get()) : original;
    }
    @ModifyConstant(method="propagateNewSource", constant=@Constant(intValue=128), require=1, allow=1)
    private static int sorr$flickerLimit(int original) {
        return KineticTolerance.enabled() ? CabConfig.FLICKER_LIMIT.get() : original;
    }
    @ModifyConstant(method="propagateNewSource", constant=@Constant(floatValue=256F,ordinal=1), require=1, allow=1)
    private static float sorr$loopTolerance(float divisor) {
        return KineticTolerance.enabled() ? divisor / CabConfig.SPEED_TOLERANCE_MULTIPLIER.get().floatValue() : divisor;
    }
    @WrapMethod(method="propagateNewSource")
    private static void sorr$trackPropagation(KineticBlockEntity be, Operation<Void> original) {
        KineticTolerance.propagate(be, () -> original.call(be));
    }
    @WrapOperation(method="propagateNewSource", at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/Level;destroyBlock(Lnet/minecraft/core/BlockPos;Z)Z",ordinal=1),require=1,allow=1)
    private static boolean sorr$directionGrace(Level level, BlockPos pos, boolean drops, Operation<Boolean> original,
                                             @Local(argsOnly=true) KineticBlockEntity be) {
        return KineticTolerance.deferDirectionFailure(be) ? false : original.call(level,pos,drops);
    }
}
