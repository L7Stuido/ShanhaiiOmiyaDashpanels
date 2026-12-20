package com.shanhaii.dashpanels.reverser.mixin;

import com.shanhaii.omiyadashpanels.consist.PlacementUndo;
import dev.ryanhcode.sable.api.physics.PhysicsPipelineBody;
import dev.ryanhcode.sable.api.physics.constraint.PhysicsConstraintConfiguration;
import dev.ryanhcode.sable.api.physics.constraint.PhysicsConstraintHandle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline", remap = false)
public abstract class MixinPlacementConstraints implements PlacementUndo.ObservedPipeline {
    @Shadow @Final private ServerLevel level;

    @Inject(method = "addConstraint", at = @At("RETURN"))
    private void omiya$observeJoint(PhysicsPipelineBody a, PhysicsPipelineBody b,
                                   PhysicsConstraintConfiguration<?> config,
                                   CallbackInfoReturnable<PhysicsConstraintHandle> result) {
        PlacementUndo.constraintCreated(level, a, b, result.getReturnValue());
    }
}
