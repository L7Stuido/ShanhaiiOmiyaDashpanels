package com.shanhaii.dashpanels.reverser.mixin;

import com.crystaelix.simurail.api.physics.AttachableBoxPhysicsObject;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyAxle;
import com.shanhaii.omiyadashpanels.consist.PlacementUndo;
import dev.ryanhcode.sable.api.physics.constraint.FixedConstraintHandle;
import dev.ryanhcode.sable.api.physics.constraint.GenericConstraintHandle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(value = PhysicsBogeyAxle.class, remap = false)
public abstract class MixinPlacementAxle implements PlacementUndo.RunningGear {
    @Shadow protected AttachableBoxPhysicsObject axleBox;
    @Shadow protected GenericConstraintHandle trackJoint;
    @Shadow protected GenericConstraintHandle bogeyJoint;
    @Shadow protected FixedConstraintHandle axleBoxJoint;

    @Override
    public void omiya$recordGear(PlacementUndo audit) {
        audit.runningGear(axleBox, trackJoint, bogeyJoint, axleBoxJoint);
    }
}
