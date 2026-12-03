package com.shanhaii.couplingsmoke;

import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import com.shanhaii.dashpanels.reverser.traction.*;

import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("coupling_smoke")
@PrefixGameTestTemplate(false)
public class RailDampingSmoke {
    @GameTest(template="empty", timeoutTicks=100)
    public static void native_damping_measurement(GameTestHelper h) throws Exception {
        var body=CouplingSmoke.body(h,2);
        var pipeline=(PhysicsPipeline) Class.forName("dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline")
                .getConstructor(ServerLevel.class).newInstance(h.getLevel());
        double damping=DimensionPhysicsData.getUniversalDrag(h.getLevel()),dt=.05;
        try {
            pipeline.init(new Vector3d(),damping);
            pipeline.add(body,body.logicalPose());
            pipeline.addLinearAndAngularVelocity(body,new Vector3d(10,0,0),new Vector3d());
            double before=pipeline.getLinearVelocity(body,new Vector3d()).x;
            pipeline.physicsTick(dt);
            double after=pipeline.getLinearVelocity(body,new Vector3d()).x;
            System.out.println("NATIVE_DAMPING mass="+body.getMassTracker().getMass()+" coefficient="+damping+" before="+before+" after="+after+" expected="+10/(1+damping*dt));
            check(Math.abs(before-10)<1e-6&&Math.abs(after-10/(1+damping*dt))<1e-5,"native Rapier damping follows 1/(1+d*dt) within native float precision");
            var handle=isolatedHandle(h,body,pipeline);
            var compensation=((RailDampingAccess)body).traction$railDamping();
            pipeline.resetVelocity(body);
            pipeline.addLinearAndAngularVelocity(body,new Vector3d(10,3,20),new Vector3d());
            body.prePhysicsTickBegin();
            var axleA=new Object(); var axleB=new Object();
            compensation.record(axleA,new Vector3d(1,0,0),2);
            compensation.record(axleA,new Vector3d(1,0,0),2);
            compensation.record(axleB,new Vector3d(-1,0,0),2);
            body.applyQueuedForces(SubLevelContainer.getContainer(h.getLevel()).physicsSystem(),handle,dt);
            check(!compensation.hasContacts(),"actual mixin consumes contacts once after all forces");
            pipeline.physicsTick(dt);
            var velocity=pipeline.getLinearVelocity(body,new Vector3d());
            check(Math.abs(velocity.x-10)<1e-4&&Math.abs(velocity.y-3/(1+damping*dt))<1e-4
                    &&Math.abs(velocity.z-20/(1+damping*dt))<1e-4,"only longitudinal damping removed; two axles and duplicate reports never overcompensate");
            body.prePhysicsTickBegin();
            body.applyQueuedForces(SubLevelContainer.getContainer(h.getLevel()).physicsSystem(),handle,dt);
            pipeline.physicsTick(dt);
            check(pipeline.getLinearVelocity(body,new Vector3d()).x<9.96,"without an on-rail report native damping resumes immediately");

            var settings=new TractionSettings(true,6400000,300000,180,240,2.5,.24,3);
            double old=run(h,body,pipeline,handle,settings,1,false,0);
            double fixed=run(h,body,pipeline,handle,settings,1,true,0);
            System.out.println("NATIVE_TRAIN referenceMass=55kg slidingAdhesion=.18 oldKmh="+old+" correctedKmh="+fixed);
            check(old>75&&old<81&&fixed>239&&fixed<=240.5,"native engine reproduces approximately 80 km/h plateau, correction reaches configured P5 limit");
            for(int notch=1;notch<=5;notch++){
                double terminal=run(h,body,pipeline,handle,settings,notch/5.,true,0);
                System.out.println("NATIVE_NOTCH P"+notch+" ceiling="+240*notch/5.+" terminal="+terminal);
                check(terminal>240*notch/5.-1&&terminal<=240*notch/5.+.5,"native trajectory obeys P"+notch+" speed ceiling");
            }
            double coast=run(h,body,pipeline,handle,settings,0,true,100/3.6);
            check(coast>=0&&coast<100,"coasting retains rail resistance and never gains speed");
            var lowPower=new TractionSettings(true,.05,.3,180,240,2.5,.24,3);
            check(run(h,body,pipeline,handle,lowPower,1,true,0)<200,"power and resistance still constrain attainable speed");
            pipeline.resetVelocity(body);pipeline.addLinearAndAngularVelocity(body,new Vector3d(100/3.6,0,0),new Vector3d());
            for(int i=0;i<1000;i++){
                body.prePhysicsTickBegin();
                double speed=pipeline.getLinearVelocity(body,new Vector3d()).x,mass=body.getMassTracker().getMass();
                double brake=TractionMath.brake(mass*11*.18,speed,mass,dt,0);
                pipeline.applyLinearAndAngularImpulse(body,new Vector3d(brake*dt,0,0),new Vector3d(),true);
                compensation.record(axleA,new Vector3d(1,0,0),1);
                body.applyQueuedForces(SubLevelContainer.getContainer(h.getLevel()).physicsSystem(),handle,dt);
                pipeline.physicsTick(dt);
                check(pipeline.getLinearVelocity(body,new Vector3d()).x>=-1e-4,"native braking never reverses the train");
            }
            check(Math.abs(pipeline.getLinearVelocity(body,new Vector3d()).x)<1e-4,"native braking stops and remains at rest");
            pipeline.teleport(body,body.logicalPose().position(),new org.joml.Quaterniond().rotateY(Math.PI/2));
            pipeline.resetVelocity(body);pipeline.addLinearAndAngularVelocity(body,new Vector3d(0,0,-20),new Vector3d());
            body.prePhysicsTickBegin();compensation.record(axleA,new Vector3d(1,0,0),1);
            body.applyQueuedForces(SubLevelContainer.getContainer(h.getLevel()).physicsSystem(),handle,dt);pipeline.physicsTick(dt);
            check(Math.abs(pipeline.getLinearVelocity(body,new Vector3d()).z+20)<1e-4,"actual rotated native body receives compensation in local coordinates");
            var pose=new dev.ryanhcode.sable.companion.math.Pose3d();pose.orientation().rotateY(Math.PI/2);
            compensation.record(axleA,new Vector3d(1,0,0),2);
            var rotated=compensation.consume(pose,55,new Vector3d(0,0,-20),new Vector3d(),.09,.05);
            check(Math.abs(rotated.x-2.475)<1e-9&&Math.abs(rotated.z)<1e-9,"partial on-rail support respects body rotation and local impulse coordinates");
            compensation.record(axleA,new Vector3d(1,0,0),1);
            var held=compensation.consume(new dev.ryanhcode.sable.companion.math.Pose3d(),55,new Vector3d(-.005,0,0),new Vector3d(.1,0,0),.09,.05);
            check(held.length()<1e-12,"brake holding a gradient receives no artificial propulsion");
        } finally {
            pipeline.dispose();
            SubLevelContainer.getContainer(h.getLevel()).removeSubLevel(body,SubLevelRemovalReason.REMOVED);
        }
        h.succeed();
    }

    private static RigidBodyHandle isolatedHandle(GameTestHelper h,ServerSubLevel body,PhysicsPipeline pipeline){
        return new RigidBodyHandle(body,SubLevelContainer.getContainer(h.getLevel()).physicsSystem()){
            @Override public Vector3d getLinearVelocity(Vector3d dest){return pipeline.getLinearVelocity(body,dest);}
            @Override public void applyLinearAndAngularImpulse(Vector3dc impulse,Vector3dc torque,boolean wake){pipeline.applyLinearAndAngularImpulse(body,impulse,torque,wake);}
        };
    }

    private static double run(GameTestHelper h,ServerSubLevel body,PhysicsPipeline pipeline,RigidBodyHandle handle,
                              TractionSettings settings,double request,boolean corrected,double initial){
        pipeline.resetVelocity(body);pipeline.addLinearAndAngularVelocity(body,new Vector3d(initial,0,0),new Vector3d());
        double dt=.05,referenceMass=55,nativeMass=body.getMassTracker().getMass(),gravity=11;
        Object axle=new Object();double effort=0;
        var compensation=((RailDampingAccess)body).traction$railDamping();
        for(int i=0;i<6000;i++){
            body.prePhysicsTickBegin();
            double speed=pipeline.getLinearVelocity(body,new Vector3d()).x;
            effort=TractionMath.ramp(effort,request,1,settings.responseSeconds(),dt);
            double traction=request==0?0:Math.min(TractionMath.demand(settings,request,speed,1)*effort/request,referenceMass*gravity*.18);
            // Native Plus rolling/air coefficients; normalize force to emulate the user's 55 kg body
            // with this test body's real inertia. The actual native engine performs every integration step.
            double resistance=.0015*referenceMass*gravity*Math.clamp(speed,0,1)+.0005*speed*speed;
            double force=traction-Math.min(resistance,Math.max(0,speed*referenceMass/dt));
            pipeline.applyLinearAndAngularImpulse(body,new Vector3d(force*dt*nativeMass/referenceMass,0,0),new Vector3d(),true);
            if(corrected)compensation.record(axle,new Vector3d(1,0,0),1);
            body.applyQueuedForces(SubLevelContainer.getContainer(h.getLevel()).physicsSystem(),handle,dt);
            pipeline.physicsTick(dt);
        }
        return pipeline.getLinearVelocity(body,new Vector3d()).x*3.6;
    }
}
