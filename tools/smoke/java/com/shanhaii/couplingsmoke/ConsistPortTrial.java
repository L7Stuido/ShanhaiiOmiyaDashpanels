package com.shanhaii.couplingsmoke;

import cn.wanggong.railbrakes.BpHose;
import cn.wanggong.railbrakes.block.BpConnectorBlock;
import cn.wanggong.railbrakes.blockentity.*;
import com.crystaelix.simurail.addon.*;
import com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity;
import com.george_vi.electroenergetics.devices.device.DevicesSavedData;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNode;
import com.george_vi.electroenergetics.simulation.*;
import com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.traction.*;
import com.shanhaii.omiyadashpanels.operations.*;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.*;
import org.joml.Vector3d;
import java.nio.file.*;
import java.util.*;

@GameTestHolder("consist_port_trial") @PrefixGameTestTemplate(false)
public class ConsistPortTrial extends AtsCouplingTrial {
    private static final Path manifest = Path.of("port-consist-ids.txt");
    private static final MechanicalCoupling mechanics = MechanicalCoupling.get();
    private VehicleEnds.End front, rear;

    @GameTest(template="empty",timeoutTicks=3600)
    public static void physical_consist(GameTestHelper h) throws Exception {
        var trial = new ConsistPortTrial();
        trial.h=h;
        if (Boolean.getBoolean("portReload")) {
            var ids=Files.readAllLines(manifest).stream().map(UUID::fromString).toList();
            // Reload the original railway's holding chunks in the new server process.
            for(int cx=-1;cx<=1;cx++) for(int cz=-3;cz<=9;cz++) h.getLevel().setChunkForced(cx,cz,true);
            h.startSequence().thenWaitUntil(()->{
                trial.front=VehicleEnds.resolve(h.getLevel(),ids.get(0));
                trial.rear=VehicleEnds.resolve(h.getLevel(),ids.get(1));
                h.assertTrue(trial.front!=null && trial.rear!=null,"saved cabs and sockets reloaded");
                h.assertTrue(ids.get(2).equals(trial.front.body()) && ids.get(3).equals(trial.rear.body())
                        && mechanics.secured(trial.front,trial.rear),"original UUIDs and reciprocal joint restored");
                h.assertTrue(trial.line() && trial.hose(),"electric contacts and BP hose restored");
                trial.checkNumber(trial.front,"MU149",false);
                trial.checkNumber(trial.rear,"MU149",false);
            }).thenExecute(()->trial.pressureTest(true));
            return;
        }
        trial.b.level=trial.a.level=h.getLevel();
        trial.b.build();
        h.runAfterDelay(45,trial::place);
    }

    static AutomaticCouplerBlockEntity hook(VehicleEnds.End e) {
        return (AutomaticCouplerBlockEntity)e.equipment(e.config().coupler);
    }
    static BpConnectorBlockEntity bp(VehicleEnds.End e) {
        return (BpConnectorBlockEntity)e.equipment(e.config().bp);
    }
    static AirBrakeBlockEntity cylinder(VehicleEnds.End e) {
        var bp=bp(e);
        return (AirBrakeBlockEntity)e.level().getBlockEntity(bp.getBlockPos().relative(
                bp.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite()));
    }
    boolean line() {
        return TrainControlNetwork.trainlineConnections(h.getLevel()).getOrDefault("body:"+front.body(),Set.of()).contains("body:"+rear.body());
    }
    boolean hose() {
        return bp(front).automaticCouplingLinked() && bp(rear).automaticCouplingLinked()
                && BpHose.peer(bp(front))==bp(rear) && BpHose.peer(bp(rear))==bp(front);
    }
    void installPipe(VehicleEnds.End end) {
        var connector=bp(end);
        var dir=connector.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);
        var pos=connector.getBlockPos().relative(dir.getOpposite());
        var level=h.getLevel();
        level.setBlockAndUpdate(pos.below(),net.minecraft.world.level.block.Blocks.IRON_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(pos,ThreeStationTrial.block("railbrakes:c_air_ci").setValue(BlockStateProperties.HORIZONTAL_FACING,dir));
        connector.setHoseLength(BpHose.MAX_LENGTH);
        connector.setSimurailCouplerReference(new BpConnectorBlockEntity.SimurailCouplerReference(hook(end).getBlockPos(),end.body()));
        connector.setSimurailCouplingEnabled(true);
        level.setBlockAndUpdate(connector.getBlockPos(),connector.getBlockState().setValue(BpConnectorBlock.OPEN,true));
    }
    void nativeNodes(boolean connected) {
        var level=h.getLevel();
        var left=hook(front).getBlockPos();
        var right=hook(rear).getBlockPos();
        var nodes=new HashSet<InWorldNode>();
        for(int i=0;i<3;i++){ nodes.add(new InWorldNode(i,left)); nodes.add(new InWorldNode(i,right)); }
        var builder=new CircuitBuilder(nodes);
        var collector=new BridgeCollector(builder,InfrastructureSavedData.load(level),1);
        for(var pos:List.of(left,right)) {
            var device=DevicesSavedData.load(level).getDevice(pos);
            h.assertTrue(device instanceof com.crystaelix.simurail.compat.electroenergetics.device.AutomaticCouplerDevice,
                    "the registered upstream CEE coupler device is present");
            ((com.crystaelix.simurail.compat.electroenergetics.device.AutomaticCouplerDevice)device).preTick(collector);
        }
        for(int i=0;i<3;i++) {
            var path=builder.getConnectionProperties(new InWorldNode(i,left),new InWorldNode(i==0?0:3-i,right));
            h.assertTrue((path!=null && Math.abs(path.resistance()-.01)<1e-8)==connected,"upstream CEE bridge "+i+" connected="+connected);
        }
    }
    @Override void joined(VehicleEnds.End f,VehicleEnds.End r) {
        front=f;rear=r;manualRun.paused=true;
        h.assertTrue(!line()&&!mechanics.conducting(f,r),"mechanical-only coupling has no MU contact");
        checkNumber(f,"B",false);
        checkNumber(r,"A",false);
        nativeNodes(true);
        var electric=new CouplerEquipment("","",0,0,0,true);
        ((AutomaticCouplerOffset)hook(f)).simurail$equipment(electric);
        h.assertTrue(!line(),"single equipped contact stays open");
        TrainControlNetwork.tick(h.getLevel());
        checkNumber(r,"A",false);
        ((AutomaticCouplerOffset)hook(r)).simurail$equipment(electric);
        installPipe(f);installPipe(r);
        h.startSequence().thenWaitUntil(()->h.assertTrue(line() && mechanics.conducting(f,r),"two electric heads connect the MU trainline"))
                .thenWaitUntil(()->h.assertTrue(hose(),"automatic BP hose connects"))
                .thenExecute(()->{
                    TrainControlNetwork.tick(h.getLevel());
                    checkNumber(r,"B",false);
                    verifyTrainNumbers();
                    verifyDoorLine();
                    pressureTest(false);
                });
    }
    TrainControlModule controller(VehicleEnds.End end) {
        return end.modules().stream().filter(TrainControlModule.class::isInstance)
                .map(TrainControlModule.class::cast).findFirst().orElseThrow();
    }
    void checkNumber(VehicleEnds.End end,String number,boolean disabled) {
        var cab=controller(end);
        h.assertTrue(cab.trainNumber.get().equals(number) && cab.noTrainNumber()==disabled,
                "expected "+number+" disabled="+disabled+" on "+end.body()+" got "+cab.trainNumber.get()+"/"+cab.noTrainNumber());
        if(disabled || !number.isEmpty())
            h.assertTrue(ControllerTrainIdentity.forDisplay(cab).number().equals(number),"HUD number on "+end.body());
    }
    void editNumber(VehicleEnds.End end,String number,boolean disabled) {
        var cab=controller(end);
        var tag=cab.vehicleParameters().save();
        tag.putString("train_number",number);
        tag.putBoolean("no_train_number",disabled);
        PhysicalTraction.saveSharedConfiguration(cab,cab.traction(),TrainControlModule.VehicleParameters.load(tag));
    }
    void verifyTrainNumbers() {
        var lead=controller(front);
        var params=lead.vehicleParameters();
        int revision=lead.tractionRevision();
        editNumber(rear,"MU149",false);
        checkNumber(front,"MU149",false);
        checkNumber(rear,"MU149",false);
        h.assertTrue(lead.tractionRevision()>revision,"a receiver edit invalidates the lead's old draft");
        revision=lead.tractionRevision();
        TrainControlNetwork.tick(h.getLevel());
        h.assertTrue(lead.tractionRevision()==revision,"unchanged train number has a stable revision");
        editNumber(rear,"",true);
        checkNumber(front,"",true);
        checkNumber(rear,"",true);
        editNumber(front,"",false);
        checkNumber(rear,"",false);
        h.assertTrue(ControllerTrainIdentity.resolve(lead).number().equals("B")
                && ControllerTrainIdentity.resolve(controller(rear)).number().equals("B"),"receiver resolves lead's automatic service number");
        editNumber(rear,"B",false);
        h.assertTrue(lead.vehicleParameters().equals(params),"only train number propagated");
        System.out.println("MU_NUMBER_RECEIVER_EDIT_CLEAR_AUTO_OK");
    }
    void verifyDoorLine(){
        var type=com.shanhaii.dashpanels.reverser.index.ReverserModules.BLACKSWITCH.get();
        var lead=controller(front);
        var left=CouplingSmoke.module(lead.parentBlockEntity,type,"本车左侧车门",15);
        var right=CouplingSmoke.module(lead.parentBlockEntity,type,"本车右侧车门",16);
        var panel=controller(rear).parentBlockEntity;
        var open=CouplingSmoke.module(panel,type,"后车左侧开门",15);
        var close=CouplingSmoke.module(panel,type,"后车左侧关门",16);
        var other=CouplingSmoke.module(panel,type,"后车右侧车门",17);
        var level=h.getLevel();var ops=RailwayOperations.get(level.getServer());
        var step=new RailwayOperations.Step(RailwayOperations.Action.STOP,"MU",0,0,"","",null,null,null,
                .5,2000,2000,80,null,null,RailwayOperations.DoorSide.LEFT);
        var route=new RailwayOperations.Route(UUID.randomUUID(),"MU",1,List.of(step),true,true);
        var cables=edn.lakeopossmc.drivebysable.cable.CableNetworkManager.get(level);
        var probe=CouplingSmoke.module(panel,com.shanhaii.dashpanels.reverser.index.ReverserModules.MR_INDICATOR.get(),"door probe",18);
        h.assertTrue(edn.lakeopossmc.drivebysable.cable.CableNetworkManager.createConnection(level,open.getParentPos(),
                probe.getParentPos(),Direction.UP,open.getName()+" - signal",probe.getName()).name().equals("OK"),"wire rear door output");
        for(boolean reverse:List.of(false,true)){
            var run=new RailwayOperations.Run(UUID.randomUUID(),UUID.randomUUID(),"MU",route,(long)ops.seconds());
            run.arrived=(long)ops.seconds();
            for(int phase=0;phase<4;phase++){
                boolean closing=phase>=2;
                long tick=level.getGameTime();
                if(phase==1)run.doorsOpenedAt=tick-10;
                if(phase==2){run.doorsOpenedAt=tick-25;run.arrived-=2000;}
                if(phase==3)run.doorsClosingAt=tick-7;
                try{
                    var update=Class.forName("com.shanhaii.omiyadashpanels.operations.TimetableDoors").getDeclaredMethod("update",
                            net.minecraft.server.level.ServerLevel.class,RailwayOperations.class,RailwayOperations.Run.class,
                            TrainControlModule.class,List.class,long.class,boolean.class,boolean.class);
                    update.setAccessible(true);
                    update.invoke(null,level,ops,run,lead,PhysicalTraction.cabModules(lead),tick,false,reverse);
                }catch(ReflectiveOperationException failure){throw new IllegalStateException(failure);}
                h.assertTrue(left.getAnalog()==(closing?0:15),"timetable controls lead door");

                TrainControlNetwork.tick(h.getLevel());
                h.assertTrue(controller(rear).status()==TrainControlModule.RECEIVING,"MU receiving desk");
                checkWire(open,!reverse && phase==0);
                h.assertTrue(cables.getModuleSinkSignal(probe.getParentPos(),probe.getName())==(!reverse && phase==0?15:0),
                        "rear door actuator receives wired signal");
                checkWire(close,!reverse && phase==2);
                checkWire(other,reverse && !closing);
                var leadOutput=reverse?right:left;
                h.assertTrue((CabOutputAuthority.publishedSignal(leadOutput,leadOutput.getName()+" - signal",leadOutput.getAnalog())>0)==!closing,
                        "leading car door wire follows direction");
            }
        }
        lead.automaticDoors=null;
        System.out.println("MU_DOORS_BOTH_DIRECTIONS_SPLIT_LATCH_WIRES_OK");
    }
    void checkWire(BlackSwitchModule module,boolean high){
        int actual=CabOutputAuthority.publishedSignal(module,module.getName()+" - signal",module.getAnalog());
        h.assertTrue(CabOutputAuthority.access(module)==CabOutputAuthority.Access.REMOTE && (actual>0)==high
                && (module.getAnalog()>0)==high,"remote door "+module.getName()+" expected="+high+" output="+actual);
    }
    void pressureTest(boolean reloaded) {
        var first=cylinder(front);var second=cylinder(rear);
        first.applyBaseState(0,450,0,500);second.applyBaseState(0,150,0,500);
        h.startSequence().thenWaitUntil(()->h.assertTrue(first.getBpPressure()<447 && second.getBpPressure()>153,"BP propagates between two passive reservoirs"))
                .thenExecute(()->{
                    var frame=TrainDynamicsSampler.sample(UUID.randomUUID(),h.getLevel(),front.body(),hook(front).getBlockPos(),Direction.SOUTH,h.getLevel().getGameTime());
                    h.assertTrue(frame.consistSize()==2 && frame.cars().stream().allMatch(car->car.forceAvailable() && Double.isFinite(car.bcKpa())
                            && Double.isFinite(car.tractionKN()) && Double.isFinite(car.brakeKN())),"two HUD rows report live axle and brake feedback "+frame);
                    double masses=0;
                    for(var e:List.of(front,rear)) {
                        var body=(ServerSubLevel)Sable.HELPER.getContaining(hook(e));
                        var cab=(TrainControlModule)e.modules().stream().filter(m->m instanceof TrainControlModule).findFirst().orElseThrow();
                        double tonnes=body.getMassTracker().getMass()/1000;
                        h.assertTrue(tonnes>0 && Math.abs(PhysicalTraction.status(cab).massT()-tonnes)<.00001,"controller mass matches physical body");
                        masses+=tonnes;
                    }
                    System.out.println("PORT_BP_VERIFIED reload="+reloaded+" front="+first.getBpPressure()+" rear="+second.getBpPressure()+" UUIDs="+front.body()+","+rear.body()+" tonnes="+masses+" cars="+frame.cars());
                    if(reloaded){
                        mechanics.detach(front,rear);
                        h.startSequence().thenWaitUntil(()->{
                            h.assertTrue(!line() && !hose() && !mechanics.paired(front,rear),"reloaded consist separated");
                            checkNumber(front,"MU149",false);
                            checkNumber(rear,"B",false);
                        }).thenSucceed();
                    }else { verifyTakeovers(); separate(); }
                });
    }
    void verifyTakeovers() {
        try {
            var direct=AutomaticDriving.class.getDeclaredMethod("direct",TrainControlModule.class,double.class,double.class,int.class);
            direct.setAccessible(true);
            TrainControlNetwork.tick(h.getLevel());
            // The joined consist has already passed the ATS checks. Isolate the
            // dynamometer commands from the occupied berth's stop authority.
            a.cab.protection.switchOff();
            b.cab.protection.switchOff();
            for(int phase=0;phase<4;phase++) {
                boolean half=phase==3;
                for(var car:List.of(a,b)) {
                    car.cab.traction(car.cab.traction().withMode(half?TractionSettings.Mode.HALF:TractionSettings.Mode.FULL));
                }
                direct.invoke(null,b.cab,phase==0?.8:0,phase==2?1:0,1);
                PhysicalTraction.tick(h.getLevel());
                for(var car:List.of(a,b)) {
                    var body=car.train;
                    double dt=.05;
                    for(var actor:body.getPlot().getBlockEntityActors()) {
                        if(!(actor instanceof com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity bogey)) continue;
                        var cls=com.crystaelix.simurail.content.bogey.PhysicsBogeyAxle.class;
                        var force=cls.getDeclaredMethod("updateTrackForces",ServerSubLevel.class,double.class);
                        var speed=cls.getDeclaredField("speed");
                        force.setAccessible(true);speed.setAccessible(true);
                        for(boolean leading:new boolean[]{true,false}) {
                            var axle=bogey.getAxle(leading);
                            double saved=speed.getDouble(axle);
                            try {
                                speed.setDouble(axle,3);
                                var drive=body.getOrCreateQueuedForceGroup(com.crystaelix.simurail.content.SimurailForceGroups.TRACTION.get()).getForceTotal();
                                var brake=body.getOrCreateQueuedForceGroup(com.crystaelix.simurail.content.SimurailForceGroups.BRAKE.get()).getForceTotal();
                                var beforeDrive=new Vector3d(drive.getLocalForce());
                                var beforeBrake=new Vector3d(brake.getLocalForce());
                                force.invoke(axle,body,dt);
                                var dq=cls.getDeclaredField("queuedTractionForce");dq.setAccessible(true);
                                var bq=cls.getDeclaredField("queuedBrakeForce");bq.setAccessible(true);
                                h.assertTrue(drive.getLocalForce().sub(beforeDrive,new Vector3d()).distance((Vector3d)dq.get(axle))<1e-8
                                        && brake.getLocalForce().sub(beforeBrake,new Vector3d()).distance((Vector3d)bq.get(axle))<1e-8,
                                        "one force-group submission per axle, phase "+phase);
                            } finally {speed.setDouble(axle,saved);}
                        }
                    }
                    var reading=SimurailTractionBackend.dynamics(body);
                    boolean valid=switch(phase) {
                        case 0 -> reading.traction()>0 && reading.brake()==0;
                        case 1 -> reading.traction()<1e-8 && reading.brake()==0 && reading.resistance()>0;
                        default -> reading.brake()>0;
                    };
                    h.assertTrue(valid,"two-car force phase "+phase+" "+car.number+" "+reading+" "+PhysicalTraction.status(car.cab));
                    System.out.println("PORT_AXLES phase="+phase+" car="+car.number+" "+reading);
                }
            }
            for(var car:List.of(a,b)) car.cab.traction(car.cab.traction().withMode(TractionSettings.Mode.FULL));
            direct.invoke(null,b.cab,0,1,1);
            PhysicalTraction.tick(h.getLevel());
        } catch(ReflectiveOperationException e) {throw new IllegalStateException(e);}
    }
    void separate() {
        mechanics.detach(front,rear);
        h.assertTrue(!line()&&!mechanics.conducting(front,rear),"MU opens immediately on detach");
        nativeNodes(false);
        h.startSequence().thenWaitUntil(()->h.assertTrue(!hose()&&!mechanics.paired(front,rear),"BP releases after detach"))
                .thenExecute(()->{
                    editNumber(front,"MU149",false);
                    checkNumber(rear,"B",false);
                    move(false,0);
                });
    }
    void move(boolean returning,int ticks) {
        double gap=mechanics.distance(front,rear);
        if(!returning && gap>2) {
            mechanics.prepare(front,rear);
            System.out.println("PORT_PHYSICAL_SEPARATION gap="+gap);
            move(true,0);return;
        }
        if(returning && mechanics.secured(front,rear)) {
            h.startSequence().thenWaitUntil(()->h.assertTrue(hose() && line(),"recoupled contact and pipe live"))
                .thenExecute(()->{
                    TrainControlNetwork.tick(h.getLevel());
                    checkNumber(front,"MU149",false);
                    checkNumber(rear,"MU149",false);
                    try {
                        Files.write(manifest,List.of(front.id(),rear.id(),front.body(),rear.body()).stream().map(UUID::toString).toList());
                        h.getLevel().getServer().saveEverything(true,true,true);
                    } catch(java.io.IOException e) { throw new IllegalStateException(e); }
                    System.out.println("PORT_RECOUPLED_SAVED gap="+gap);
                    h.succeed();
                });
            return;
        }
        h.assertTrue(ticks<240,"physical shunt failed returning="+returning+" gap="+gap);
        var handle=RigidBodyHandle.of((ServerSubLevel)Sable.HELPER.getContaining(hook(front)));
        var velocity=handle.getLinearVelocity(new Vector3d());
        handle.addLinearAndAngularVelocity(new Vector3d(0,0,(returning?.7:-1)-velocity.z),new Vector3d());
        h.runAfterDelay(1,()->move(returning,ticks+1));
    }
}
