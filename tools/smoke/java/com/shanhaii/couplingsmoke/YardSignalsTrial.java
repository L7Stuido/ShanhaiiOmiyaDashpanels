package com.shanhaii.couplingsmoke;

import java.util.*;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.dashpanels.reverser.traction.PhysicalTraction;
import com.shanhaii.omiyadashpanels.cab.CabTelemetry;
import jp.omiyalab.omiyasignals.SignalRuntimeAccess;
import jp.omiyalab.omiyasignals.block.*;
import jp.omiyalab.omiyasignals.compat.*;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.*;
import jp.omiyalab.omiyasignals.rail.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("yard_signals_trial")
@PrefixGameTestTemplate(false)
public class YardSignalsTrial {
    final ThreeStationTrial[] cars=new ThreeStationTrial[4];
    final OmiyaSignalBlockEntity[] lights=new OmiyaSignalBlockEntity[2];
    final SpeedometerModule[] meters=new SpeedometerModule[2];
    final StationApproach[] approaches=new StationApproach[2];
    final StationTrack[] tracks=new StationTrack[2];
    final UUID stationId=UUID.randomUUID();
    final CouplingSocketModule[] ends=new CouplingSocketModule[4];
    boolean midEntered,tailEntered;
    final boolean[] clear=new boolean[2],passed=new boolean[2];
    UUID[] routes=new UUID[2];
    GameTestHelper h;
    @GameTest(template="empty",timeoutTicks=1800)
    public static void physical_parallel_arrivals(GameTestHelper h){
        var t=new YardSignalsTrial();t.h=h;
        for(int i=0;i<4;i++){
            var car=t.cars[i]=new ThreeStationTrial();car.level=h.getLevel();
            car.trackX=i==3?20:8;car.spawnZ=i==3?19:19-i*12;car.lead=i==0||i==3;car.number=i==3?"Y02":"Y01";
        }
        t.cars[0].build();t.cars[3].build();
        h.runAfterDelay(45,()->{t.infrastructure();for(var c:t.cars)c.assemble();h.runAfterDelay(40,()->t.join());});
    }
    void infrastructure(){
        var data=DispatchSavedData.get(h.getLevel().getServer());
        for(int i=0;i<2;i++){
            var c=cars[3*i];var p=c.point(19,1);String edge=p.edgeId();
            String[] ends=edge.split("~");String next=ends[0].equals(p.fromNodeId())?ends[1]:ends[0];
            var dest=c.point(45,1);String end=Arrays.stream(dest.edgeId().split("~")).filter(n->!n.equals(dest.fromNodeId())).findFirst().orElseThrow();
            var sec=new SignalSection(UUID.randomUUID(),"双向"+i,"both",p.fromNodeId(),end,List.of(edge,dest.edgeId()),false,List.of(p.fromNodeId(),end),"","#558899",true);
            data.putSignalSection(sec);
            approaches[i]=new StationApproach(UUID.randomUUID(),"X"+i,"up",edge);
            tracks[i]=new StationTrack(UUID.randomUUID(),(i+1)+"道",List.of(dest.edgeId()),"");
            var at=c.pos(2,1,28);var block=OmiyaBlocks.OMIYA_SIGNAL.get();
            h.getLevel().setBlockAndUpdate(at,block.defaultBlockState());
            lights[i]=(OmiyaSignalBlockEntity)h.getLevel().getBlockEntity(at);
            lights[i].configure(new SignalSettings("b",0,0,0,0,false,"r;"+stationId+";"+approaches[i].id()+";*",false,"X"+i));
        }
        data.putStation(new StationZone(stationId,"双列站场","#126688","","minecraft:overworld",List.of(),0,-30,29,141,List.of(approaches),List.of(tracks)));
    }
    void join(){
        int at=0;
        for(int i=0;i<3;i++){
            var panel=cars[i].cab.parentBlockEntity;
            ends[at++]=CouplingSmoke.module(panel,ReverserModules.COUPLING_SOCKET.get(),"前端",12);
            if(i==1)ends[at++]=CouplingSmoke.module(panel,ReverserModules.COUPLING_SOCKET.get(),"后端",14);
        }
        for(int i=0;i<4;i+=2)
            h.assertTrue(CouplingNetworkSavedData.connect(h.getLevel(),CouplingEndpointReference.of(ends[i]),CouplingEndpointReference.of(ends[i+1])),"trainline socket pair "+i);
        for(int i=0;i<2;i++){
            var c=cars[i*3];meters[i]=CouplingSmoke.module(c.cab.parentBlockEntity,ReverserModules.SPEEDMETER.get(),"车速",15);
            var settings=c.cab.vehicleParameters().save();
            settings.putBoolean("internal_ats",true);
            PhysicalTraction.saveSharedConfiguration(c.cab,c.cab.traction(),TrainControlModule.VehicleParameters.load(settings));
            c.signalChannel(c.cab.getParentPos().north(2),TrainControlModule.ATS_ENABLE);
        }
        h.runAfterDelay(50,()->check(0));
    }
    private void verifyDeparture(String owner) {
        var data = new DispatchSavedData();
        var c = cars[0];
        var zone = new StationZone(UUID.randomUUID(),"发车试验","#126688","","minecraft:overworld",List.of(),0,-31,29,143,List.of(),List.of()).normalized();
        var topology = new SignalSectionService(); topology.rebuildTopology();
        var ends = new ArrayList<String>();
        for (int z : List.of(-24,30)) {
            var p = c.point(z,1); double f = p.edgeId().startsWith(p.fromNodeId()+"~") ? p.position() : 1-p.position();
            ends.add(p.edgeId()+"#"+Math.round(f*1_000_000_000));
        }
        var track = new StationTrack(UUID.randomUUID(),"双端点股道",List.of(),"",ends,null,List.of())
                .withSpans(topology.berthSpans(zone,ends,null));
        var exit = new StationApproach(UUID.randomUUID(),"北出口","up",c.point(60,1).edgeId());
        data.putStation(new StationZone(zone.id(),zone.name(),zone.color(),"",zone.dimension(),zone.polygon(),
                zone.minX(),zone.minZ(),zone.maxX(),zone.maxZ(),List.of(exit),List.of(track)));
        var service = new StationRouteService();
        var traffic = SimurailBridge.capture(h.getLevel().getServer());
        service.tick(h.getLevel().getServer(),data,traffic);
        var route = service.openRoute(data,zone.id(),exit.id(),track.id(),"departure");
        h.assertTrue(owner.equals(route.occupyingTrainId()),"three physically coupled cars own the departure");
        System.out.println("PHYSICAL_THREE_CAR_DEPARTURE_OK edges="+track.edgeIds().size());
    }
    void check(int tick){
        var data=DispatchSavedData.get(h.getLevel().getServer());var api=SignalRuntimeAccess.provider();
        var samples=Arrays.stream(cars).map(c->PhysicalSignalBridge.sample(h.getLevel(),c.cab.getParentPos())).toList();
        if(tick==0){
            System.out.println("YARD_ACTUAL_SAMPLES "+samples);
            h.assertTrue(samples.stream().noneMatch(Objects::isNull),"all four physical vehicles have rail samples");
            h.assertTrue(samples.get(0).trainId().equals(samples.get(1).trainId()) && samples.get(0).trainId().equals(samples.get(2).trainId())
                    && !samples.get(0).trainId().equals(samples.get(3).trainId()),"head middle and tail share identity, adjacent consist is distinct");
            verifyDeparture(samples.getFirst().trainId());
            var service=new StationRouteService();
            for(int i=0;i<2;i++){
                var origin=api.locate(lights[i]);h.assertTrue(origin!=null,"mast projected onto actual graph");
                var r=service.prepareRoute(data,stationId,approaches[i].id(),tracks[i].id(),"manual",h.getLevel().getGameTime(),null,true,origin,null);
                routes[i]=r.id();
            }
        }
        for(int i=0;i<2;i++){
            var c=cars[i*3];var sample=samples.get(i*3);var r=data.getActiveRoute(routes[i]);
            var signal=sample==null?null:api.signalForTrain(sample);
            var head=c.train.logicalPose().position();
            double speed=dev.ryanhcode.sable.Sable.HELPER.getVelocity(h.getLevel(),c.train,c.cab.getParentPos().getCenter()).length()*3.6;
            double hud=CabTelemetry.sample("meter",meters[i],speed).readings().getFirst().value();
            if(tick%100==0)System.out.println("YARD_ACTUAL "+i+" t="+tick+" pos="+head+" hud="+hud+" status="+c.cab.status()+" ats="+c.cab.atsEnabled()+" signal="+signal+" lamp="+lights[i].power()+" phase="+(r==null?"gone":r.phase())+" traction="+PhysicalTraction.status(c.cab));
            var binding=PhysicalTraction.cab(c.cab);
            var row=com.shanhaii.omiyadashpanels.operations.CabNavigation.rows(h.getLevel(),binding).stream()
                    .filter(item->item.key().equals("system/signal")).findFirst().orElseThrow();
            var observed=c.cab.observedSignal;
            if(c.cab.internalAts() && c.cab.atsEnabled() && c.cab.status()==TrainControlModule.TRANSMITTING){
                String expected=observed==null?"不可用":"信号代码 "+observed.power();
                h.assertTrue(expected.equals(row.state().getString()),"cab HUD must display the lead ATS observation at rest and in motion");
                if(lights[i].power()==0 && signal!=null && signal.power()==0 && observed!=null && observed.power()==0)clear[i]=true;
            }
            if(tick>=10 && clear[i]){
                for(var m:PhysicalTraction.localModules(c.cab)){
                    if(m instanceof MNotchControllerModule n)CouplingControls.command(m,n.isThrottle()?4:8);
                }
            }
            if(clear[i] && hud>1 && head.z()>28 && lights[i].power()==9 && signal!=null && signal.power()==0 && c.cab.atsEnabled())passed[i]=true;
        }
        double mid=cars[1].train.logicalPose().position().z(),tail=cars[2].train.logicalPose().position().z();
        if(tick%100==0)System.out.println("MU_BODIES t="+tick+" mid="+mid+" tail="+tail+" receivers="+cars[1].cab.status()+"/"+cars[2].cab.status()+" forces="+PhysicalTraction.status(cars[1].cab)+"/"+PhysicalTraction.status(cars[2].cab));
        if(mid>16 && mid<31 && samples.get(1)!=null && api.signalForTrain(samples.get(1))!=null && api.signalForTrain(samples.get(1)).power()==0)midEntered=true;
        if(tail>16 && tail<31 && samples.get(2)!=null && api.signalForTrain(samples.get(2))!=null && api.signalForTrain(samples.get(2)).power()==0)tailEntered=true;
        if(passed[0] && passed[1] && midEntered && tailEntered){
            var own=samples.get(0);
            for(int i=1;i<=2;i++)h.assertTrue(api.signalForTrain(samples.get(i)).power()==0,"receiver "+i+" retained authority");
            var foreign=new PhysicalSignalSample(samples.get(3).trainId(),own.dimension(),own.edgeId(),own.headingNodeId(),own.speed(),own.fraction());
            h.assertTrue(api.signalForTrain(foreign).power()==9,"other consist denied on occupied track");
            var snapshots=new RailSnapshotService();
            snapshots.rebuildTopology();
            snapshots.rebuildState(h.getLevel().getServer(),data);
            var eye=cars[0].train.logicalPose().position();
            var marks=snapshots.gogglesScene().nearby(own.dimension(),new net.minecraft.world.phys.Vec3(eye.x(),eye.y(),eye.z()),128);
            h.assertTrue(marks.stream().anyMatch(m->m.kind()==GogglesScene.Kind.OCCUPIED && m.label().contains("Y01")),
                    "occupied overlay stripe identifies the physical three-car consist by train number");
            System.out.println("GOGGLES_PHYSICAL_OCCUPANCY_OK");
            System.out.println("TRAILING_CARS_CONFIRMED mid="+mid+" tail="+tail+" head="+cars[0].train.logicalPose().position().z()+" signal="+api.signalForTrain(own));
            System.out.println("TWO_PHYSICAL_TRAINS_THREE_CAR_IDENTITY_HUD_ATS_MAST_PASS");
            CouplingNetworkSavedData.disconnect(h.getLevel(),CouplingEndpointReference.of(ends[3]));
            h.runAfterDelay(8,()->{
                var front=PhysicalSignalBridge.sample(h.getLevel(),cars[0].cab.getParentPos());
                var middle=PhysicalSignalBridge.sample(h.getLevel(),cars[1].cab.getParentPos());
                var detached=PhysicalSignalBridge.sample(h.getLevel(),cars[2].cab.getParentPos());
                h.assertTrue(front!=null && middle!=null && detached!=null && front.trainId().equals(middle.trainId())
                        && !front.trainId().equals(detached.trainId()),"uncoupled tail has its own identity despite identical service number");
                var denied=api.signalForTrain(detached);
                h.assertTrue(denied!=null && denied.power()==9,"detached tail loses previous consist authority");
                System.out.println("UNCOUPLED_TAIL_OWN_ID_AND_STOP "+denied);
                h.succeed();
            });return;
        }
        if(tick>=1250){h.fail("both physical cabs must traverse their masts at speed with onward authority");return;}
        h.runAfterDelay(5,()->check(tick+5));
    }
}
