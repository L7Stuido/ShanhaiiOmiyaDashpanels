package com.shanhaii.dashpanels.reverser.traction.mixin;

import com.crystaelix.simurail.content.bogey.*;
import com.crystaelix.simurail.content.SimurailForceGroups;
import com.crystaelix.simurail.api.math.Frame3d;
import com.crystaelix.simurail.content.track.TrackSegment;
import com.shanhaii.dashpanels.reverser.traction.*;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

/** Replaces longitudinal forces only. Track joints, suspension and gravity remain Simurail/Sable owned. */
@Mixin(value=PhysicsBogeyAxle.class,priority=1500,remap=false)
public abstract class PhysicalBogeyTractionMixin {
    @Shadow @Final protected PhysicsBogeyBlockEntity bogey;
    @Shadow protected double speed;
    @Shadow protected double targetSpeed;
    @Shadow protected double visualSpeed;
    @Shadow @Final protected Frame3d bogeyForceFrame;
    @Shadow @Final protected Frame3d trackFrame;
    @Shadow protected TrackSegment trackSegment;
    @Shadow protected ServerSubLevel trackSubLevel;
    @Shadow protected Pose3dc trackSubLevelPose;
    @Shadow @Final protected Vector3d queuedTractionForce;
    @Shadow @Final protected Vector3d queuedBrakeForce;
    @Shadow @Final protected Vector3d queuedReactionForce;
    @Unique private double sorr$force;

    @Inject(method="updateTrackForces",at=@At("HEAD"),cancellable=true,require=1)
    private void sorr$forces(ServerSubLevel body,double dt,CallbackInfo ci){
        var command=SimurailTractionBackend.command(bogey,body);
        if(command==null||!command.settings().full()){sorr$force=0;return;}
        ci.cancel();
        queuedTractionForce.zero();queuedBrakeForce.zero();queuedReactionForce.zero();
        if(!bogey.getOptions().enabled||trackSegment==null||dt<=0||dt>.25||!Double.isFinite(speed)||command.axles()==0){sorr$force=0;return;}
        var p=command.settings();
        double alignment=bogeyForceFrame.direction.x*command.forwardX()+bogeyForceFrame.direction.y*command.forwardY()+bogeyForceFrame.direction.z*command.forwardZ();
        double direction=Math.signum(alignment)*command.direction();
        boolean fresh=System.nanoTime()-command.stamp()<SimurailTractionBackend.COMMAND_LEASE_NANOS;
        double request=fresh&&Math.abs(alignment)>.5?command.request():0;
        sorr$force=command.direct()?request:TractionMath.ramp(sorr$force,request,1,p.responseSeconds(),dt);
        double mass=body.getMassTracker().getMass()/command.axles();
        if(!Double.isFinite(mass)||mass<=0)return;
        double desired=bogey.isUnpowered()||command.poweredAxles()==0||request==0?0:
                TractionMath.demand(p,request,speed,direction,mass*command.axles())*(sorr$force/request)/command.poweredAxles();
        var gravity=dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData.getGravity(body.getLevel());
        var worldNormal=body.logicalPose().transformNormal(new Vector3d(bogeyForceFrame.vertical));
        double adhesion=TractionMath.product(p.adhesion(),TractionMath.product(mass,Math.abs(gravity.dot(worldNormal))*command.weather()));
        desired=Math.min(desired,adhesion);
        double drive=direction*desired;
        // BC already includes independent brake pressure. IBC must never be added again.
        double fraction=command.direct()?command.brakeDemand():fresh&&command.pressureValid()?command.bc()/400:bogey.getGroupBrakeStrength();
        fraction=Math.clamp(fraction,0,1);
        double capacity=TractionMath.brakeCapacity(command.maxDeceleration(),fraction*400,mass,adhesion-desired);
        var worldTangent=body.logicalPose().transformNormal(new Vector3d(bogeyForceFrame.direction));
        double slopeForce=gravity.dot(worldTangent)*mass;
        // SimuRail Plus supplies its own running resistance only on some
        // builds/weather paths.  Always retain a local coasting term when the
        // driver has released the throttle, otherwise a zero request can leave
        // a body at a constant high speed with no motor or brake input.
        double rolling=command.plus()&&request>0?0:TractionMath.resistance(mass*command.axles(),speed)/command.axles();
        // Brake plus running resistance cannot independently remove the same momentum twice.
        double opposing=TractionMath.brake(capacity+rolling,speed,mass,dt,slopeForce+drive);
        double brake=Math.max(0,Math.abs(opposing)-rolling);
        bogeyForceFrame.direction.mul(drive*dt,queuedTractionForce);
        bogeyForceFrame.direction.mul(opposing*dt,queuedBrakeForce);
        targetSpeed=p.maxKmh()/3.6*request*direction;visualSpeed=speed;
        if(command.plus()){
            if(!SimurailPlusAdhesion.apply(this,body,dt,command.weather(),queuedTractionForce,queuedBrakeForce)){
                rolling=TractionMath.resistance(mass*command.axles(),speed)/command.axles();
                opposing=TractionMath.brake(capacity+rolling,speed,mass,dt,slopeForce+drive);
                bogeyForceFrame.direction.mul(opposing*dt,queuedBrakeForce);
            }
            // Native Plus traction also contains rolling resistance. Coasting drag is not motor load.
            drive=Math.max(0,queuedTractionForce.dot(bogeyForceFrame.direction)*direction/dt)*direction;
            brake=Math.abs(queuedBrakeForce.dot(bogeyForceFrame.direction)/dt);
        }
        if(!queuedTractionForce.isFinite()||!queuedBrakeForce.isFinite()){queuedTractionForce.zero();queuedBrakeForce.zero();return;}
        // Rail/Plus already supplies rolling and aerodynamic resistance. Do not also spend
        // the adhesion budget fighting Sable's universal velocity damping (a hidden speed ceiling).
        if(fresh)((RailDampingAccess)body).traction$railDamping().record(this,bogeyForceFrame.direction,command.axles());
        body.getOrCreateQueuedForceGroup(SimurailForceGroups.TRACTION.get()).applyAndRecordPointForce(bogeyForceFrame.position,queuedTractionForce);
        body.getOrCreateQueuedForceGroup(SimurailForceGroups.BRAKE.get()).applyAndRecordPointForce(bogeyForceFrame.position,queuedBrakeForce);
        if(trackSubLevel!=null){queuedReactionForce.set(queuedTractionForce).add(queuedBrakeForce);body.logicalPose().transformNormal(queuedReactionForce);
            trackSubLevelPose.transformNormalInverse(queuedReactionForce);queuedReactionForce.negate();
            RigidBodyHandle.of(trackSubLevel).applyImpulseAtPoint(trackFrame.position,queuedReactionForce);}
        boolean estimatedResistance=command.plus()&&request>0;
        double reportedResistance=estimatedResistance
                ?TractionMath.resistance(mass*command.axles(),speed)/command.axles():rolling;
        SimurailTractionBackend.report(this,new SimurailTractionBackend.Reading(Math.abs(drive),Math.abs(brake),speed,
                worldTangent.y*1000,reportedResistance,estimatedResistance));
    }
    @Unique private SimurailTractionBackend.Command sorr$half(ServerSubLevel body,double dt){
        var command=SimurailTractionBackend.command(bogey,body);
        return command!=null&&command.settings().mode()==TractionSettings.Mode.HALF&&command.pressureValid()
                &&System.nanoTime()-command.stamp()<SimurailTractionBackend.COMMAND_LEASE_NANOS&&command.axles()>0&&dt>0&&dt<=.25?command:null;
    }
    @ModifyExpressionValue(method="updateTrackForces",at=@At(value="INVOKE",target="Lcom/crystaelix/simurail/content/bogey/PhysicsBogeyBlockEntity;getGroupBrakeStrength()F"),require=1)
    private float sorr$continuousBrake(float original,ServerSubLevel body,double dt){
        var command=sorr$half(body,dt);
        // Preserve SimuRail's native drive/brake interlock, with fractional BC instead of rounded redstone.
        return command==null?original:(float)Math.clamp(command.direct()?command.brakeDemand():command.bc()/400,0,1);
    }
    @Inject(method="updateTrackForces",at=@At(value="FIELD",target="Lcom/crystaelix/simurail/content/SimurailForceGroups;TRACTION:Lnet/neoforged/neoforge/registries/DeferredHolder;",opcode=178),require=1)
    private void sorr$brakeOnly(ServerSubLevel body,double dt,CallbackInfo ci){
        var command=sorr$half(body,dt);if(command==null||!Double.isFinite(speed))return;
        double mass=body.getMassTracker().getMass()/command.axles();if(!Double.isFinite(mass)||mass<=0)return;
        var gravity=dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData.getGravity(body.getLevel());
        var normal=body.logicalPose().transformNormal(new Vector3d(bogeyForceFrame.vertical));
        var tangent=body.logicalPose().transformNormal(new Vector3d(bogeyForceFrame.direction));
        double adhesion=TractionMath.product(command.settings().adhesion(),TractionMath.product(mass,Math.abs(gravity.dot(normal))*command.weather()));
        double nativeDrive=queuedTractionForce.dot(bogeyForceFrame.direction)/dt;
        double fraction=Math.clamp(command.direct()?command.brakeDemand():command.bc()/400,0,1);
        double capacity=TractionMath.brakeCapacity(command.maxDeceleration(),fraction*400,mass,adhesion-Math.abs(nativeDrive));
        double force=TractionMath.brake(capacity,speed,mass,dt,gravity.dot(tangent)*mass+nativeDrive);
        // Before BOTH native force submissions: Plus sees the new brake vector exactly once.
        // Keep native traction, target RPM, wheel slip, resistance and track reaction unchanged.
        bogeyForceFrame.direction.mul(force*dt,queuedBrakeForce);
    }
    @Inject(method="updateTrackForces",at=@At("TAIL"),require=1)
    private void sorr$nativeReading(ServerSubLevel body,double dt,CallbackInfo ci){
        var command=SimurailTractionBackend.command(bogey,body);
        if(command==null||command.settings().mode()!=TractionSettings.Mode.HALF||dt<=0)return;
        var tangent=body.logicalPose().transformNormal(new Vector3d(bogeyForceFrame.direction));
        double resistance=command.axles()>0?TractionMath.resistance(body.getMassTracker().getMass(),speed)/command.axles():Double.NaN;
        SimurailTractionBackend.report(this,new SimurailTractionBackend.Reading(Math.abs(queuedTractionForce.dot(bogeyForceFrame.direction)/dt),
                Math.abs(queuedBrakeForce.dot(bogeyForceFrame.direction)/dt),speed,tangent.y*1000,resistance,true));
    }
    @Inject(method="updateWorldForces",at=@At("HEAD"),cancellable=true,require=1)
    private void sorr$derailed(ServerSubLevel body,double dt,CallbackInfo ci){
        var command=SimurailTractionBackend.command(bogey,body);
        if(command!=null&&command.settings().full()){sorr$force=0;targetSpeed=0;visualSpeed=speed;
            SimurailTractionBackend.report(this,new SimurailTractionBackend.Reading(0,0,speed,0,0,true));ci.cancel();}
    }
}
