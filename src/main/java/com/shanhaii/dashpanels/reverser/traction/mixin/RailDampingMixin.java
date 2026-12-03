package com.shanhaii.dashpanels.reverser.traction.mixin;

import com.shanhaii.dashpanels.reverser.traction.RailDampingAccess;
import com.shanhaii.dashpanels.reverser.traction.RailDampingCompensation;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ServerSubLevel.class, remap = false)
public abstract class RailDampingMixin implements RailDampingAccess {
    @Unique private final RailDampingCompensation sorr$railDamping = new RailDampingCompensation();
    @Override public RailDampingCompensation traction$railDamping() { return sorr$railDamping; }

    @Inject(method = "prePhysicsTickBegin", at = @At("HEAD"))
    private void sorr$beginStep(CallbackInfo ci) { sorr$railDamping.clear(); }

    @Inject(method = "applyQueuedForces", at = @At("TAIL"))
    private void sorr$removeDuplicateRailDamping(SubLevelPhysicsSystem system, RigidBodyHandle handle,
                                                double dt, CallbackInfo ci) {
        if (!sorr$railDamping.hasContacts()) return;
        // This correction is specific to Rapier's damping law; other backends retain their native behavior.
        if (!system.getPipeline().getClass().getName().equals("dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline")) {
            sorr$railDamping.clear();
            return;
        }
        var body = (ServerSubLevel) (Object) this;
        var impulse = sorr$railDamping.consume(body.logicalPose(), body.getMassTracker().getMass(),
                handle.getLinearVelocity(new Vector3d()), DimensionPhysicsData.getGravity(body.getLevel()),
                DimensionPhysicsData.getUniversalDrag(body.getLevel()), dt);
        if (impulse.lengthSquared() > 0) handle.applyLinearAndAngularImpulse(impulse, new Vector3d(), false);
    }
}
