package com.shanhaii.couplingsmoke;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.traction.PhysicalTraction;
import com.shanhaii.omiyadashpanels.operations.*;
import jp.omiyalab.omiyasignals.SignalRuntimeAccess;
import jp.omiyalab.omiyasignals.compat.PhysicalSignalBridge;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.*;
import jp.omiyalab.omiyasignals.rail.StationRouteService;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("ats_coupling_trial")
@PrefixGameTestTemplate(false)
public class AtsCouplingTrial {
    final ThreeStationTrial b = new ThreeStationTrial(), a = new ThreeStationTrial();
    final UUID station = UUID.randomUUID();
    StationApproach entrance;
    StationTrack berth;
    String target;
    double startGap;
    final boolean automatic = Boolean.getBoolean("atsAutomaticTrial");
    boolean passedEntrance, stationConfirmed;
    RailwayOperations.Run manualRun;
    GameTestHelper h;

    @GameTest(template="empty",timeoutTicks=3200)
    public static void protected_approach_and_actual_hook(GameTestHelper h) {
        var trial=new AtsCouplingTrial();
        trial.h=h;
        trial.b.level=trial.a.level=h.getLevel();
        trial.b.build();
        h.runAfterDelay(45,trial::place);
    }
    void place(){
        b.spawnZ=19; b.hookDirection=Direction.SOUTH; b.number="B";
        a.spawnZ=57; a.hookDirection=Direction.NORTH; a.lead=false; a.number="A";
        var from=b.point(b.spawnZ,1);
        var to=a.point(a.spawnZ,1);
        var data=DispatchSavedData.get(h.getLevel().getServer());
        for (var point : List.of(from,b.point(40,1),to)) {
            var end=Arrays.stream(point.edgeId().split("~")).filter(n->!n.equals(point.fromNodeId())).findFirst().orElseThrow();
            data.putSignalSection(new SignalSection(UUID.randomUUID(),"区间 "+point.edgeId(),"both",point.fromNodeId(),end,
                    List.of(point.edgeId()),false,List.of(point.fromNodeId(),end),"","#558899",true));
        }
        entrance=new StationApproach(UUID.randomUUID(),"入口","up",from.edgeId());
        berth=new StationTrack(UUID.randomUUID(),"2道",List.of(to.edgeId()),"");
        data.putStation(new StationZone(station,"连挂实测","#558899","","minecraft:overworld",List.of(),0,-28,29,141,List.of(entrance),List.of(berth)));
        a.assemble();b.assemble();
        var tag=b.cab.vehicleParameters().save();
        tag.putBoolean("internal_ats",true);
        PhysicalTraction.saveSharedConfiguration(b.cab,b.cab.traction(),TrainControlModule.VehicleParameters.load(tag));
        b.signalChannel(b.cab.getParentPos().north(4),TrainControlModule.ATS_ENABLE);
        h.runAfterDelay(55,this::reserve);
    }
    void reserve(){
        var level=h.getLevel();var data=DispatchSavedData.get(level.getServer());
        var trains=jp.omiyalab.omiyasignals.compat.SimurailBridge.capture(level.getServer());
        target=PhysicalSignalBridge.sample(level,a.cab.getParentPos()).trainId();
        var parked=trains.stream().filter(train->train.id().equals(target)).findFirst().orElseThrow();
        var occupied=parked.occupiedEdges();
        System.out.println("BERTH actual="+occupied+" selected="+berth.edgeIds()+" entry="+entrance.edgeId()+" trains="+trains.stream().map(t->t.id()+"/"+t.edgeId()+"/"+t.headingNodeId()).toList());
        h.assertTrue(berth.edgeIds().containsAll(occupied),"A fully berthed in configured track");
        var route=new StationRouteService().openRoute(data,station,entrance.id(),berth.id(),"coupling");
        h.assertTrue(route.couplingTarget().equals(target),"actual parked A owns the berth");
        var me=PhysicalSignalBridge.sample(level,b.cab.getParentPos());
        h.assertTrue(me.trainId().equals(route.occupyingTrainId()),"route acquired by actual incoming B");
        var front=VehicleEnds.resolve(level,b.endId); var rear=VehicleEnds.resolve(level,a.endId);
        startGap=MechanicalCoupling.get().distance(front,rear);
        h.assertTrue(startGap>10 && !MechanicalCoupling.get().paired(front,rear),"distinct vehicles before approach");
        MechanicalCoupling.get().prepare(front,rear);
        var brakes=PhysicalTraction.cabModules(b.cab).stream().filter(AutomaticDriving::isBrake).toList();
        h.assertTrue(b.cab.atsEnabled() && b.cab.internalAts() && b.cab.protection.needsStartupBrake(),"startup warning on the real lead cab");
        CouplingControls.command(brakes.getFirst(),7);
        h.runAfterDelay(4,()->{
            h.assertTrue(!b.cab.protection.needsStartupBrake(),"B1 observed from cab handle");
            b.signalChannel(b.cab.getParentPos().north(5),TrainControlModule.ATS_CONFIRM);
            h.runAfterDelay(4,()->{
                h.assertTrue(!b.cab.protection.description().contains("启动检查"),"wired confirmation released startup warning");
                CouplingControls.command(brakes.getFirst(),8);
                var ops=RailwayOperations.get(level.getServer());
                var steps=new com.google.gson.JsonArray();
                b.stations.put("连挂实测",station);
                steps.add(b.step("ORIGIN","连挂实测",b.point(19,1)));
                steps.add(b.step("PASS","",b.point(31,1)));
                steps.add(b.step("PASS","",b.point(44,1)));
                if (automatic) {
                    var attach=b.step("ATTACH","连挂实测",b.point(47,1));
                    attach.addProperty("targetEndId",a.endId.toString());
                    attach.addProperty("vehicleEndId",b.endId.toString());
                    attach.addProperty("minimumDwell",144);
                    steps.add(attach);
                }
                steps.add(b.step("TERMINATE","连挂实测",b.point(55,1)));
                b.publishSteps("手操到站",steps,1);
                manualRun=ops.departNow(UUID.fromString(ops.snapshot().getAsJsonArray("services").get(0).getAsJsonObject().get("id").getAsString()));
                manualRun.step=1; manualRun.controller=((ModuleIdentity)(Object)b.cab).moduleId();manualRun.vehicle=b.train.getUniqueId();
                manualRun.dimension=level.dimension().location().toString();
                if(automatic)b.enableAutomatic();
                drive(0);
            });
        });
    }
    void joined(VehicleEnds.End front,VehicleEnds.End rear) {
        if(!automatic){h.succeed();return;}
        h.startSequence().thenWaitUntil(()->{
            h.assertTrue(manualRun.state.equals("COMPLETE"),"after hook: "+manualRun.operationStage+" "+manualRun.reason);
            h.assertTrue(!b.cab.protection.tripped() && MechanicalCoupling.get().secured(front,rear)
                    && front.port().linkedEndpoint()!=null,"automatic hook and trainline at terminal");
            try {h.assertTrue(PneumaticAutomation.paired(front,rear),"BP connected at terminal");}
            catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
        }).thenSucceed();
    }
    void drive(int tick){
        var level=h.getLevel();var f=VehicleEnds.resolve(level,b.endId);var r=VehicleEnds.resolve(level,a.endId);
        var mech=MechanicalCoupling.get();double gap=mech.distance(f,r);
        double speed=dev.ryanhcode.sable.Sable.HELPER.getVelocity(level,b.train,b.cab.getParentPos().getCenter()).length()*3.6;
        var signal=SignalRuntimeAccess.provider().signalForTrain(AutomaticDriving.atsSample(level,b.cab));
        var desc=b.cab.protection.description();
        if (desc.contains("接近停车站")) {
            h.assertTrue(!stationConfirmed && manualRun.warnedStop!=null && !b.cab.automatic(),"one manual timetable warning");
            var sample=AutomaticDriving.atsSample(level,b.cab);
            System.out.println("MANUAL_STOP_WARNING tick="+tick+" edge="+sample.edgeId()+" action="+manualRun.warnedStop);
            h.assertTrue(!entrance.edgeId().equals(sample.edgeId()),"warning only in the immediately preceding block");
            var pos=b.cab.getParentPos().north(5);String channel=edn.lakeopossmc.drivebysable.cable.CableNetworkManager.WORLD_CHANNEL;
            edn.lakeopossmc.drivebysable.cable.CableNetworkManager.trySetSignalAt(level,pos,channel,0);
            h.runAfterDelay(2,()->edn.lakeopossmc.drivebysable.cable.CableNetworkManager.trySetSignalAt(level,pos,channel,15));
            h.runAfterDelay(5,()->{
                h.assertTrue(!b.cab.protection.description().contains("接近停车站"),"wired ATS confirm clears station warning");
                System.out.println("MANUAL_STOP_ACKNOWLEDGED");
                stationConfirmed=true;
                drive(tick+5);
            });
            return;
        }
        if(tick%100==0) System.out.println("ATS_COUPLING t="+tick+" gap="+gap+" kmh="+speed+" signal="+signal+" sample="+AutomaticDriving.atsSample(level,b.cab)+" run="+manualRun.step+"/"+manualRun.state+"/"+manualRun.reason+" cab="+b.cab.protection.description());
        if(mech.secured(f,r)){
            h.assertTrue(passedEntrance && (automatic?b.cab.automatic():stationConfirmed) && b.cab.atsEnabled() && !b.cab.protection.tripped(),"B moved on yellow authority and closed its physical coupler with A");
            System.out.println("ATS_COUPLING_JOINT_VERIFIED startGap="+startGap+" endGap="+gap+" automatic="+automatic+" target="+target);
            joined(f,r);return;
        }
        h.assertTrue(signal!=null && signal.coupling() && target.equals(signal.couplingTarget()),"B retains A-specific authority t="+tick+" gap="+gap+" signal="+signal);
        if(tick==0){
            var sample=AutomaticDriving.atsSample(level,b.cab);
            var foreign=new jp.omiyalab.omiyasignals.compat.PhysicalSignalSample("other",sample.dimension(),sample.edgeId(),sample.headingNodeId(),0,sample.fraction());
            h.assertTrue(SignalRuntimeAccess.provider().signalForTrain(foreign).power()==9,"a third train gets stop on B's coupling approach");
        }
        if(startGap-gap>8)passedEntrance=true;
        for(var module:PhysicalTraction.cabModules(b.cab)){
            if(!automatic && module instanceof MNotchControllerModule n && n.isThrottle())CouplingControls.command(n,speed<(gap>3?2.5:.9)?1:0);
        }
        h.assertTrue(tick<2850,"coupler never closed, gap="+gap+" speed="+speed);
        h.runAfterDelay(2,()->drive(tick+2));
    }
}
