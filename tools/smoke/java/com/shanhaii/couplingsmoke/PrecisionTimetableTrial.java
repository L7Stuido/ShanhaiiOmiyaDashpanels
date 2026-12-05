package com.shanhaii.couplingsmoke;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import com.shanhaii.omiyadashpanels.operations.*;
import jp.omiyalab.omiyasignals.data.DispatchSavedData;
import jp.omiyalab.omiyasignals.model.*;
import jp.omiyalab.omiyasignals.rail.RailIds;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("precision_timetable_trial") @PrefixGameTestTemplate(false)
public class PrecisionTimetableTrial extends ThreeStationTrial {
    private final Set<Integer> open = new HashSet<>();
    private double startZ;
    @Override BlockPos pos(int dx,int dy,int z){return new BlockPos(12769+dx,106+dy,18367+z-9);}

    @GameTest(template="empty",timeoutTicks=1500)
    public static void last_metre_and_terminal_doors(GameTestHelper h){
        var t=new PrecisionTimetableTrial();
        t.level=h.getLevel();
        for(int x=797;x<=799;x++)for(int z=1144;z<=1158;z++)t.level.setChunkForced(x,z,true);
        t.build();
        h.runAfterDelay(45,()->{t.assemble();h.runAfterDelay(70,()->t.start(h));});
    }

    private void start(GameTestHelper h){
        leftDoor=CouplingSmoke.module(cab.parentBlockEntity,ReverserModules.BLACKSWITCH.get(),"左侧车门",11);
        rightDoor=CouplingSmoke.module(cab.parentBlockEntity,ReverserModules.BLACKSWITCH.get(),"右侧车门",12);
        var position=RailPosition.sample(level,cab.getParentPos(),Direction.SOUTH,0);
        var edge=position.edge();var edgeId=RailIds.edge(edge);var from=RailIds.node(edge.node1);var to=RailIds.node(edge.node2);
        var endEdge=edge;
        double endPos=position.position()+.8;
        while(endPos>endEdge.getLength()){
            endPos-=endEdge.getLength();
            var at=endEdge.node2;var prior=endEdge.node1;
            endEdge=position.graph().getConnectionsFrom(at).values().stream().filter(e->e.node2!=prior).findFirst().orElseThrow();
        }
        System.out.println("PRECISION mark "+edgeId+" pos="+position.position()+" length="+edge.getLength()+" end="+RailIds.edge(endEdge));
        var data=DispatchSavedData.get(level.getServer());var station=UUID.randomUUID();
        data.putSignalSection(new SignalSection(UUID.randomUUID(),"正线","both",from,to,List.of(edgeId),false));
        if(endEdge!=edge)data.putSignalSection(new SignalSection(UUID.randomUUID(),"终端","both",RailIds.node(endEdge.node1),RailIds.node(endEdge.node2),List.of(RailIds.edge(endEdge)),false));
        data.putStation(new StationZone(station,"试验站","#558899","","minecraft:overworld",List.of(),12760,18320,12790,18410,List.of(),List.of()));
        var steps=new JsonArray();
        for(int i=0;i<2;i++){
            var step=new JsonObject();
            step.addProperty("action",i==0?"ORIGIN":"TERMINATE");step.addProperty("station","试验站");
            step.addProperty("stationId",station.toString());step.addProperty("edgeId",i==0?edgeId:RailIds.edge(endEdge));step.addProperty("fromNodeId",i==0?from:RailIds.node(endEdge.node1));
            step.addProperty("position",i==0?position.position()/edge.getLength():endPos/endEdge.getLength());
            step.addProperty("doorSide",i==0?"LEFT":"RIGHT");step.addProperty("minimumDwell",150);step.addProperty("speedLimit",1.4);
            steps.add(step);
        }
        var ops=RailwayOperations.get(level.getServer());
        var request=new JsonObject();request.addProperty("name","末段 0.8 m");request.addProperty("untimed",true);request.add("steps",steps);
        var route=ops.putRoute(request);
        var valid=OperationalRouteValidator.validate(route,data,ops.clockRate());h.assertTrue(valid.valid(),valid.errors().toString());
        route=ops.publish(route.id(),route.revision());
        var service=new JsonObject();service.addProperty("route",route.id().toString());service.addProperty("trainNumber",number);
        run=ops.departNow(ops.putService(service).id());
        startZ=train.logicalPose().position().z();
        enableAutomatic();observe(h,0);
    }

    private void observe(GameTestHelper h,int ticks){
        boolean left=Boolean.TRUE.equals(CouplingControls.read(leftDoor)),right=Boolean.TRUE.equals(CouplingControls.read(rightDoor));
        if(left||right){
            h.assertTrue((run.step==0)==left && left!=right && RailwayOperations.stopped(run.lastSpeed),"correct door side while stopped");
            open.add(run.step);
        }
        if(run.state.equals("COMPLETE")){
            double advance=train.logicalPose().position().z()-startZ;
            h.assertTrue(open.equals(Set.of(0,1))&&!left&&!right,"origin and terminus both closed after opening");
            h.assertTrue(run.actual.size()==2 && run.actual.stream().allMatch(a->a.departed()-a.arrived()>=150),"minimum dwell honoured at both ends");
            h.assertTrue(advance>.05 && Math.abs(.8-advance)<=.75 && RailwayOperations.stopped(run.lastSpeed),"within stop tolerance after advancing "+advance);
            System.out.println("PRECISION_UNTIMED_TERMINAL_OK advance="+advance+" error="+(.8-advance)+" records="+run.actual);
            h.succeed();return;
        }
        if(ticks%100==0)System.out.println("PRECISION_ATO t="+ticks+" step="+run.step+" state="+run.state+" reason="+run.reason+" distance="+run.remaining+" dz="+(train.logicalPose().position().z()-startZ));
        h.runAfterDelay(1,()->observe(h,ticks+1));
    }
}
