package com.shanhaii.dashpanels.reverser.mixin;

import com.crystaelix.simurail.api.physics.AuxiliaryPhysicsBody;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.shanhaii.omiyadashpanels.consist.PlacementUndo;
import dev.ryanhcode.sable.api.physics.constraint.GenericConstraintHandle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(value = PhysicsBogeyBlockEntity.class, remap = false)
public abstract class MixinPlacementBogey implements PlacementUndo.RunningGear {
    @Shadow protected AuxiliaryPhysicsBody pivot;
    @Shadow protected GenericConstraintHandle pivotJoint;
    @Shadow protected GenericConstraintHandle motorJoint;

    @Override
    public void omiya$recordGear(PlacementUndo audit) {
        audit.runningGear(pivot == null ? null : pivot.physicsBody(), pivotJoint, motorJoint);
        var bogey = (PhysicsBogeyBlockEntity) (Object) this;
        ((PlacementUndo.RunningGear) bogey.getAxle(true)).omiya$recordGear(audit);
        ((PlacementUndo.RunningGear) bogey.getAxle(false)).omiya$recordGear(audit);
    }
}
