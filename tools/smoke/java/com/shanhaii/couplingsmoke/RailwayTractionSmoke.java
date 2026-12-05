package com.shanhaii.couplingsmoke;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.*;
import com.shanhaii.dashpanels.reverser.traction.*;
import com.shanhaii.omiyadashpanels.cab.CabBindings;
import com.shanhaii.omiyadashpanels.operations.AutomaticDriving;
import com.crystaelix.simurail.content.bogey.*;
import com.simibubi.create.AllBlocks;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

@GameTestHolder("coupling_smoke") @PrefixGameTestTemplate(false)
public class RailwayTractionSmoke {
    @GameTest(template="empty",timeoutTicks=100)
    public static void half_and_none_preserve_native_stress_physics(GameTestHelper h)throws Exception{
        var body=CouplingSmoke.body(h,2);var world=body.getPlot().getEmbeddedLevelAccessor();
        try{
            var c=CouplingSmoke.module(CouplingExtensionsSmoke.panel(body,0),ReverserModules.TRAIN_CONTROL.get(),"mode-test",0);
            world.setBlock(new BlockPos(3,0,0),BuiltInRegistries.BLOCK.get(ResourceLocation.parse("simurail:physics_bogey")).defaultBlockState(),3);
            world.setBlock(new BlockPos(4,0,0),BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:small_l_air")).defaultBlockState(),3);
            var b=(PhysicsBogeyBlockEntity)world.getBlockEntity(new BlockPos(3,0,0));
            var air=(cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity)world.getBlockEntity(new BlockPos(4,0,0));air.applyBaseState(850,0,0,0);
            var axle=b.getAxle(true);var cls=PhysicsBogeyAxle.class;
            var track=field(cls,"trackSegment");var speed=field(cls,"speed");var target=field(cls,"targetSpeed");var slip=field(cls,"slipSpeed");
            var traction=(org.joml.Vector3d)field(cls,"queuedTractionForce").get(axle);var brake=(org.joml.Vector3d)field(cls,"queuedBrakeForce").get(axle);
            var basis=(com.crystaelix.simurail.api.math.Frame3d)field(cls,"bogeyForceFrame").get(axle);
            basis.direction.set(0,0,-1);basis.vertical.set(0,1,0);basis.position.set(b.getBlockPos().getCenter().x,b.getBlockPos().getCenter().y,b.getBlockPos().getCenter().z);
            var start=new com.simibubi.create.content.trains.graph.TrackNodeLocation(0,64,0).in(h.getLevel());
            var end=new com.simibubi.create.content.trains.graph.TrackNodeLocation(0,64,-100).in(h.getLevel());
            track.set(axle,new com.crystaelix.simurail.content.track.StraightTrackSegment(start,end,0,0, false, false,new org.joml.Vector3d(0,1,0),com.simibubi.create.content.trains.track.TrackMaterial.ANDESITE));
            var force=cls.getDeclaredMethod("updateTrackForces",dev.ryanhcode.sable.sublevel.ServerSubLevel.class,double.class);force.setAccessible(true);
            SimurailPlusAdhesion.enable(); // Both baseline and takeover see identical native Plus options.
            for(float rpm:new float[]{-64,0,64,128}){
                b.setSpeed(rpm);c.traction(TractionSettings.DEFAULT);TrainControlNetwork.tick(h.getLevel());
                check(SimurailTractionBackend.command(b,body)==null,"NONE creates no physical command");
                speed.setDouble(axle,0);slip.setDouble(axle,0);force.invoke(axle,body,.05);
                var nativeImpulse=new org.joml.Vector3d(traction);double nativeTarget=target.getDouble(axle);
                c.traction(new TractionSettings(TractionSettings.Mode.HALF,1,1,.01,1,1,.24,3));TrainControlNetwork.tick(h.getLevel());
                check(SimurailTractionBackend.command(b,body)!=null,"HALF works without cab or handles");
                speed.setDouble(axle,0);slip.setDouble(axle,0);force.invoke(axle,body,.05);
                check(traction.distance(nativeImpulse)<1e-9&&target.getDouble(axle)==nativeTarget,"HALF preserves native stress impulse and RPM target at "+rpm+": "+traction+" vs "+nativeImpulse);
                if(rpm!=0)check(nativeImpulse.length()>0&&Math.abs(nativeTarget)>1/3.6,"native power remains above unused total-controller speed cap");
            }
            b.setSpeed(0);speed.setDouble(axle,8);
            air.applyBaseState(850,0,100.125,0);air.setIndependentPressure(99);
            c.traction(new TractionSettings(TractionSettings.Mode.HALF,1,1,.001,1,1,100,3));TrainControlNetwork.tick(h.getLevel());force.invoke(axle,body,.05);
            double first=brake.length();
            check(first>0,"HALF applies fractional pneumatic BC at zero redstone input");
            air.applyBaseState(850,0,100.875,0);TrainControlNetwork.tick(h.getLevel());force.invoke(axle,body,.05);
            check(brake.length()>first&&Math.abs(brake.length()/first-100.875/100.125)<1e-5,"fractional BC avoids 0-15 quantization; IBC not added twice");
            double small=brake.length();c.traction(new TractionSettings(TractionSettings.Mode.HALF,1,1,.002,1,1,100,3));TrainControlNetwork.tick(h.getLevel());force.invoke(axle,body,.05);
            check(Math.abs(brake.length()/small-1)<1e-5,
                    "HALF brake capacity follows BC and maximum deceleration, capped by adhesion");
            body.prePhysicsTickBegin();force.invoke(axle,body,.05);
            check(!((RailDampingAccess)body).traction$railDamping().hasContacts(),"HALF leaves native damping intact");
            c.traction(TractionSettings.DEFAULT);TrainControlNetwork.tick(h.getLevel());force.invoke(axle,body,.05);
            check(SimurailTractionBackend.command(b,body)==null&&brake.length()<1e-9,"NONE ignores pneumatic BC and releases takeover");
            // Real original redstone path: signal block sits above the normal bogey.
            world.setBlock(new BlockPos(3,1,0),net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK.defaultBlockState(),3);
            force.invoke(axle,body,.05);check(brake.length()>0,"NONE still accepts native redstone braking");
            world.setBlock(new BlockPos(4,0,0),net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),3);
            force.invoke(axle,body,.05);double originalBrake=brake.length(); // Compare the same mass after removing the air block.
            c.traction(TractionSettings.DEFAULT.withMode(TractionSettings.Mode.HALF));
            TrainControlNetwork.tick(h.getLevel());force.invoke(axle,body,.05);
            check(Math.abs(brake.length()-originalBrake)<1e-9,"missing BC returns HALF to original redstone brake");
            System.out.println("SIMULATION_MODES_VERIFIED nativeRPM=-64,0,64,128 fractionalBC=100.125,100.875 nativeRedstoneBrake="+originalBrake);
        }finally{PhysicalTraction.clear();dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(h.getLevel()).removeSubLevel(body,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);}
        h.succeed();
    }
    private static java.lang.reflect.Field field(Class<?> cls,String name)throws Exception{var field=cls.getDeclaredField(name);field.setAccessible(true);return field;}
    @GameTest(template="empty",timeoutTicks=100)
    public static void same_body_pressure_cab_and_faults(GameTestHelper h)throws Exception{
        var level=h.getLevel();var body=CouplingSmoke.body(h,2);var other=CouplingSmoke.body(h,8);
        try{
            var world=body.getPlot().getEmbeddedLevelAccessor();var panel=CouplingExtensionsSmoke.panel(body,0);
            world.setBlock(new BlockPos(2,0,0),BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:white_seat")).defaultBlockState(),3);
            world.setBlock(new BlockPos(3,0,0),BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railbrakes:l_air_mv")).defaultBlockState(),3);
            world.setBlock(new BlockPos(4,0,0),BuiltInRegistries.BLOCK.get(ResourceLocation.parse("simurail:physics_bogey")).defaultBlockState(),3);
            world.setBlock(new BlockPos(5,0,0),BuiltInRegistries.BLOCK.get(ResourceLocation.parse("simurail:unpowered_physics_bogey")).defaultBlockState(),3);
            other.getPlot().getEmbeddedLevelAccessor().setBlock(new BlockPos(4,0,0),BuiltInRegistries.BLOCK.get(ResourceLocation.parse("simurail:physics_bogey")).defaultBlockState(),3);
            var master=world.getBlockEntity(new BlockPos(3,0,0));check(master!=null,"actual locomotive air master placed");
            master.getClass().getMethod("applyBaseState",double.class,double.class,double.class,double.class).invoke(master,850.,500.,123.375,500.);
            var pressures=PhysicalTraction.pressures(body);check(pressures.valid()&&pressures.masters()==1&&pressures.bc()==123.375,"direct fractional BC discovery");
            check(!PhysicalTraction.pressures(other).valid(),"neighbor body master never leaks");
            var c=CouplingSmoke.module(panel,ReverserModules.TRAIN_CONTROL.get(),"master",0);
            var power=CouplingSmoke.module(panel,ReverserModules.M_THROTTLE_CONTROLLER.get(),"power",3);
            var reverse=CouplingSmoke.module(panel,ReverserModules.KEYED_REVERSER.get(),"reverse",6);
            var manualBrake=CouplingSmoke.module(panel,ReverserModules.M_BRAKE_CONTROLLER.get(),"manual-brake",9);
            reverse.setItem(0,ReverserItems.KEYED_REVERSER_KEY.get().getDefaultInstance());
            var settings=new TractionSettings(true,6400,300,180,160,2.5,.24,2);c.traction(settings);
            var seat=panel.getBlockPos().offset(2,0,0);
            check(CabBindings.get(level).bind(level,seat,panel.getBlockPos()),"bind real seat and panel");
            var cab=CabBindings.get(level).at(seat);cab.forward=Direction.NORTH;
            CouplingExtensionsSmoke.mode(level,h.absolutePos(new BlockPos(1,2,4)),c,15);
            TrainControlNetwork.tick(level);
            CouplingControls.command(reverse,1);TrainControlNetwork.tick(level);
            CouplingControls.command(power,3);TrainControlNetwork.tick(level);
            var b=(PhysicsBogeyBlockEntity)world.getBlockEntity(new BlockPos(4,0,0));
            var unpowered=(PhysicsBogeyBlockEntity)world.getBlockEntity(new BlockPos(5,0,0));
            var foreign=(PhysicsBogeyBlockEntity)other.getPlot().getEmbeddedLevelAccessor().getBlockEntity(new BlockPos(4,0,0));
            var command=SimurailTractionBackend.command(b,body);
            check(command!=null&&command.axles()==4&&command.poweredAxles()==2,"force split across actual local enabled axles");
            check(command.bc()==123.375&&Math.abs(command.request()-.6)<1e-12&&command.direction()==1,
                    "nonzero BC no longer blocks P3 when the reverser is forward: status="+c.status()+", request="
                            +command.request()+", direction="+command.direction()+", bc="+command.bc());
            var bodyHandle=dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle.of(body);
            double mass=body.getMassTracker().getMass();
            bodyHandle.addLinearAndAngularVelocity(new org.joml.Vector3d(0,0,-5),new org.joml.Vector3d());
            check(dev.ryanhcode.sable.Sable.HELPER.getVelocity(level,body,c.getParentPos().getCenter()).length()>.05,
                    "fixture is moving before the driver changes direction");
            CouplingControls.command(reverse,-1);
            TrainControlNetwork.tick(level);
            command=SimurailTractionBackend.command(b,body);
            check(command.request()==.6&&command.direction()==-1&&c.directionInterlocked==false,
                    "manual reverser changes direction and retains traction while moving");
            var pressureTag=master.saveWithoutMetadata(level.registryAccess());pressureTag.putDouble("independent",100.125);master.loadWithComponents(pressureTag,level.registryAccess());
            TrainControlNetwork.tick(level);check(SimurailTractionBackend.command(b,body).bc()==123.375&&PhysicalTraction.status(c).ibc()==100.125,"IBC is displayed but not added to merged BC");
            check(SimurailTractionBackend.command(unpowered,body)!=null&&SimurailTractionBackend.command(foreign,other)==null,"unpowered local axle brakes but foreign body untouched");
            master.getClass().getMethod("applyBaseState",double.class,double.class,double.class,double.class).invoke(master,850.,500.,0.,500.);
            CouplingControls.command(reverse,1);CouplingControls.command(power,3);TrainControlNetwork.tick(level);
            check(SimurailTractionBackend.command(b,body).request()==.6,"same seat P3 reaches backend");
            exerciseInjectedForce(h,body,b,c,power);
            exerciseAutomaticDirectControl(h,body,b,c,power,reverse,manualBrake,
                    (cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity)master);
            CouplingExtensionsSmoke.automaticMode(level,h.absolutePos(new BlockPos(1,2,6)),c,0);
            TrainControlNetwork.tick(level);
            cab.panels.clear();TrainControlNetwork.tick(level);
            check(SimurailTractionBackend.command(b,body).request()==0,"broken seat binding cuts traction");
            master.getClass().getMethod("applyBaseState",double.class,double.class,double.class,double.class).invoke(master,850.,400.,200.,500.);TrainControlNetwork.tick(level);
            check(SimurailTractionBackend.command(b,body).bc()==200,"cab fault cannot disable real pneumatic brakes");
            // Actual injection transformed the target class, including with SimuRail Plus present.
            check(java.util.Arrays.stream(b.getAxle(true).getClass().getDeclaredFields()).anyMatch(f->f.getName().contains("sorr$force")),"force mixin is applied at runtime");
            c.traction(TractionSettings.DEFAULT);TrainControlNetwork.tick(level);check(SimurailTractionBackend.command(b,body)==null,"disable releases physical backend");
        }finally{PhysicalTraction.clear();var container=dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
            container.removeSubLevel(body,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);container.removeSubLevel(other,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);}
        h.succeed();
    }
    private static void exerciseAutomaticDirectControl(GameTestHelper h,dev.ryanhcode.sable.sublevel.ServerSubLevel body,
            PhysicsBogeyBlockEntity bogey,TrainControlModule controller,MNotchControllerModule power,
            com.shanhaii.dashpanels.reverser.content.KeyedReverserModule reverser,
            MNotchControllerModule brake,cn.wanggong.railbrakes.blockentity.AirBrakeBlockEntity master)throws Exception{
        var level=h.getLevel();
        controller.autoBrake.set(brake.getName());
        int brakePosition=PhysicalTraction.maxNotch(brake),powerPosition=PhysicalTraction.maxNotch(power);
        check(CouplingControls.command(brake,brakePosition)&&CouplingControls.command(power,powerPosition),
                "fixture puts manual throttle and brake away from neutral before automatic takeover");
        master.applyBaseState(0,0,0,0);
        CouplingExtensionsSmoke.automaticMode(level,h.absolutePos(new BlockPos(1,2,6)),controller,15);
        TrainControlNetwork.tick(level);
        var idle=AutomaticDriving.directCommand(controller);
        var idlePhysical=SimurailTractionBackend.command(bogey,body);
        check(controller.automatic()&&controller.status()==TrainControlModule.TRANSMITTING
                        &&idle!=null&&idle.request()==0&&idle.brakeDemand()==0&&idle.direction()==0
                        &&idlePhysical!=null&&idlePhysical.direct()&&idlePhysical.request()==0&&idlePhysical.brakeDemand()==0,
                "automatic standby installs a neutral direct-physics frame even without a timetable run");
        check(CouplingControls.read(brake).equals(brakePosition)&&CouplingControls.read(power).equals(powerPosition),
                "automatic takeover leaves the manual brake and throttle handles untouched");
        check(PhysicalTraction.status(controller).message().startsWith("运行就绪"),
                "automatic direct mode does not raise a BP/BC readiness fault when pressure is absent");

        var axle=bogey.getAxle(true);var axleClass=PhysicsBogeyAxle.class;
        var track=field(axleClass,"trackSegment");var previousTrack=track.get(axle);
        var axleSpeed=field(axleClass,"speed");var force= axleClass.getDeclaredMethod("updateTrackForces",dev.ryanhcode.sable.sublevel.ServerSubLevel.class,double.class);
        force.setAccessible(true);
        var queuedTraction=(org.joml.Vector3d)field(axleClass,"queuedTractionForce").get(axle);
        var queuedBrake=(org.joml.Vector3d)field(axleClass,"queuedBrakeForce").get(axle);
        var frame=(com.crystaelix.simurail.api.math.Frame3d)field(axleClass,"bogeyForceFrame").get(axle);
        frame.direction.set(0,0,-1);frame.vertical.set(0,1,0);
        frame.position.set(bogey.getBlockPos().getX()+.5,bogey.getBlockPos().getY()+.5,bogey.getBlockPos().getZ()+.5);
        var start=new com.simibubi.create.content.trains.graph.TrackNodeLocation(0,64,0).in(level);
        var end=new com.simibubi.create.content.trains.graph.TrackNodeLocation(0,64,-100).in(level);
        track.set(axle,new com.crystaelix.simurail.content.track.StraightTrackSegment(start,end,0,0, false, false,
                new org.joml.Vector3d(0,1,0),com.simibubi.create.content.trains.track.TrackMaterial.ANDESITE));
        try{
            direct(controller,.5,0,-1);
            PhysicalTraction.tick(level);
            var reverseCommand=SimurailTractionBackend.command(bogey,body);
            axleSpeed.setDouble(axle,0);
            force.invoke(axle,body,.05);
            check(reverseCommand.direct()&&reverseCommand.request()==.5&&reverseCommand.direction()==-1
                            &&queuedTraction.z>0&&reverser.getPosition()==1,
                    "direct automatic traction applies its commanded direction immediately, regardless of the manual reverser");

            direct(controller,0,1,-1);
            PhysicalTraction.tick(level);
            var brakeCommand=SimurailTractionBackend.command(bogey,body);
            axleSpeed.setDouble(axle,8);
            force.invoke(axle,body,.05);
            check(brakeCommand.direct()&&brakeCommand.request()==0&&brakeCommand.brakeDemand()==1
                            &&queuedBrake.length()>0,
                    "direct automatic braking enters the real SimuRail force queue on the first physics update without BP/BC or valve delay");
            var unpowered=(PhysicsBogeyBlockEntity)body.getPlot().getEmbeddedLevelAccessor().getBlockEntity(new BlockPos(5,0,0));
            var receiverCommand=SimurailTractionBackend.command(unpowered,body);
            check(receiverCommand!=null&&receiverCommand.direct()&&receiverCommand.brakeDemand()==1
                            &&receiverCommand.direction()==-1,
                    "direct brake and direction commands reach unpowered axles across the consist");
        }finally{
            track.set(axle,previousTrack);axleSpeed.setDouble(axle,0);queuedTraction.zero();queuedBrake.zero();
        }
    }
    private static void direct(TrainControlModule controller,double request,double brake,int direction)throws Exception{
        var method=AutomaticDriving.class.getDeclaredMethod("direct",TrainControlModule.class,double.class,double.class,int.class);
        method.setAccessible(true);method.invoke(null,controller,request,brake,direction);
    }
    private static void exerciseInjectedForce(GameTestHelper h,dev.ryanhcode.sable.sublevel.ServerSubLevel body,PhysicsBogeyBlockEntity b,TrainControlModule controller,MNotchControllerModule power)throws Exception{
        var axle=b.getAxle(true);var cls=PhysicsBogeyAxle.class;
        var track=cls.getDeclaredField("trackSegment");track.setAccessible(true);var previous=track.get(axle);
        var speed=cls.getDeclaredField("speed");speed.setAccessible(true);
        var frame=cls.getDeclaredField("bogeyForceFrame");frame.setAccessible(true);
        var basis=(com.crystaelix.simurail.api.math.Frame3d)frame.get(axle);basis.direction.set(0,0,-1);basis.vertical.set(0,1,0);basis.position.set(b.getBlockPos().getX()+.5,b.getBlockPos().getY()+.5,b.getBlockPos().getZ()+.5);
        var start=new com.simibubi.create.content.trains.graph.TrackNodeLocation(0,64,0).in(h.getLevel());
        var end=new com.simibubi.create.content.trains.graph.TrackNodeLocation(0,64,-100).in(h.getLevel());
        track.set(axle,new com.crystaelix.simurail.content.track.StraightTrackSegment(start,end,0,0, false, false,new org.joml.Vector3d(0,1,0),com.simibubi.create.content.trains.track.TrackMaterial.ANDESITE));
        var force=cls.getDeclaredMethod("updateTrackForces",dev.ryanhcode.sable.sublevel.ServerSubLevel.class,double.class);force.setAccessible(true);
        var q=cls.getDeclaredField("queuedTractionForce");q.setAccessible(true);
        try{
            speed.setDouble(axle,0);force.invoke(axle,body,.05);
            check(((org.joml.Vector3d)q.get(axle)).z<0,"real injected physics queues forward impulse at zero mechanical RPM");
            speed.setDouble(axle,100/3.6);force.invoke(axle,body,.05);
            check(((org.joml.Vector3d)q.get(axle)).z>=0,"real force injector cuts motor force above P3 ceiling; native rolling drag may remain");
            boolean plus=net.neoforged.fml.ModList.get().isLoaded("simurail_brake_weakener");
            check(!plus||SimurailTractionBackend.command(b,body).plus(),"native Plus adhesion bridge successfully resolved");
            var electric=CouplingSmoke.module(power.parentBlockEntity,ReverserModules.ELECTRIC_CONTROLLER.get(),"electric-test",9);
            var continuous=CouplingSmoke.module(power.parentBlockEntity,ReverserModules.THROTTLE.get(),"throttle-test",12);
            controller.traction(new TractionSettings(true,6400000,300000,180,240,2.5,.24,3));
            CouplingSmoke.module(power.parentBlockEntity,ReverserModules.MULTIVALVE.get(),"自阀",15);
            CouplingSmoke.module(power.parentBlockEntity,ReverserModules.SINGLEVALVE.get(),"单阀",18);
            CouplingSmoke.module(power.parentBlockEntity,ReverserModules.M_BRAKE_CONTROLLER.get(),"制动手柄",21);
            for(var handle:java.util.List.of(power,electric,continuous)){
                controller.autoThrottle.set(handle.getName());
                for(int notch=1;notch<=PhysicalTraction.maxNotch(handle);notch++){
                    CouplingControls.command(handle,notch);TrainControlNetwork.tick(h.getLevel());
                    double request=(double)notch/PhysicalTraction.maxNotch(handle),ceiling=controller.traction().maxKmh()/3.6*request;
                    check(Math.abs(SimurailTractionBackend.command(b,body).request()-request)<1e-12,"each real handle notch reaches physics unchanged");
                    speed.setDouble(axle,Math.max(0,ceiling-3));force.invoke(axle,body,.05);
                    check(SimurailTractionBackend.dynamics(body).traction()>0,"P"+notch+" still requests motor effort below its ceiling: "+handle.getName());
                    check(((RailDampingAccess)body).traction$railDamping().hasContacts(),"on-rail injected forces authorize damping correction");
                    if(notch==PhysicalTraction.maxNotch(handle)){
                        speed.setDouble(axle,80/3.6);force.invoke(axle,body,.05);
                        var target=cls.getDeclaredField("targetSpeed");target.setAccessible(true);
                        check(SimurailTractionBackend.dynamics(body).traction()>0&&Math.abs(target.getDouble(axle)-240/3.6)<1e-8,
                                "updated high-power P5 drives beyond 80 and targets configured 240 km/h");
                    }
                    speed.setDouble(axle,ceiling+1);force.invoke(axle,body,.05);
                    check(((org.joml.Vector3d)q.get(axle)).z>=0,"P"+notch+" cuts motor force above its ceiling");
                }
                CouplingControls.command(handle,0);
            }
            body.prePhysicsTickBegin();track.set(axle,null);force.invoke(axle,body,.05);
            check(!((RailDampingAccess)body).traction$railDamping().hasContacts(),"off-rail bogey never cancels native damping");
            track.set(axle,new com.crystaelix.simurail.content.track.StraightTrackSegment(start,end,0,0, false, false,new org.joml.Vector3d(0,1,0),com.simibubi.create.content.trains.track.TrackMaterial.ANDESITE));
            var names=PhysicalTraction.handles(controller).stream().map(PhysicalTraction.Handle::name).collect(java.util.stream.Collectors.toSet());
            check(names.containsAll(java.util.Set.of("power","electric-test","throttle-test","自阀","单阀","制动手柄","reverse")),"GUI discovers traction and all brake handle names");
            if(plus){
                var brakeField=cls.getDeclaredField("queuedBrakeForce");brakeField.setAccessible(true);var brake=(org.joml.Vector3d)brakeField.get(axle);var traction=(org.joml.Vector3d)q.get(axle);
                var option=(net.neoforged.neoforge.common.ModConfigSpec.BooleanValue)Class.forName(
                        "com.crystaelix.simurail.addon.SimurailBrakeWeakenerConfig").getField("ADDON_ADHESION_LIMITER_ENABLED").get(null);
                boolean configured=option.get();
                try {
                option.set(true);
                speed.setDouble(axle,0);traction.set(0,0,-1e8);brake.zero();
                check(SimurailPlusAdhesion.apply(axle,body,.05,1,traction,brake),"native Plus dry limiter executes");double dry=traction.length();
                traction.set(0,0,-1e8);brake.zero();check(SimurailPlusAdhesion.apply(axle,body,.05,.8,traction,brake),"native Plus wet limiter executes");
                check(dry>0&&dry<1e8&&Math.abs(traction.length()/dry-.8)<1e-9,"Plus native clamp receives exactly 20 percent weather reduction");
                System.out.println("TRACTION_PLUS_VERIFIED dryImpulse="+dry+" wetImpulse="+traction.length()+" mass="+body.getMassTracker().getMass());
                } finally { option.set(configured); }
            }
        }finally{track.set(axle,previous);speed.setDouble(axle,0);}
    }
}
