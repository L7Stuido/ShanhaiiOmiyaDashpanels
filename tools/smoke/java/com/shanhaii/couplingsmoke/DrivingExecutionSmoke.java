package com.shanhaii.couplingsmoke;

import com.google.gson.*;
import com.shanhaii.omiyadashpanels.operations.*;
import com.shanhaii.omiyadashpanels.telemetry.*;
import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.*;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.track.TrackMaterial;
import jp.omiyalab.omiyasignals.SignalRuntimeAccess;
import jp.omiyalab.omiyasignals.rail.RailIds;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.*;
import com.shanhaii.omiyadashpanels.cab.CabPackets;
import net.minecraft.network.RegistryFriendlyByteBuf;
import io.netty.buffer.Unpooled;
import static com.shanhaii.couplingsmoke.CouplingExtensionsSmoke.check;

/** Deterministic track feedback exercises real module actuators, not a physical driving acceptance. */
@GameTestHolder("drive_validation_smoke") @PrefixGameTestTemplate(false)
public class DrivingExecutionSmoke {
    @GameTest(template="empty",timeoutTicks=100)
    public static void feedback_driving_sequence(GameTestHelper h)throws Exception {
        var level=h.getLevel();var body=CouplingSmoke.body(h,2);var panel=CouplingExtensionsSmoke.panel(body,0);
        var control=CouplingSmoke.module(panel,ReverserModules.TRAIN_CONTROL.get(),"master",0);
        var throttle=CouplingSmoke.module(panel,ReverserModules.M_THROTTLE_CONTROLLER.get(),"power",3);
        var brake=CouplingSmoke.module(panel,ReverserModules.M_BRAKE_CONTROLLER.get(),"brake",6);
        // Exercise the non-keyed reverser used by the current total-controller cab.
        var reverse=CouplingSmoke.module(panel,ReverserModules.REVERSER_CONTROLLER.get(),"direction",9);
        CouplingControls.command(reverse, true);
        var gauge=CouplingSmoke.module(CouplingExtensionsSmoke.panel(body,1),ReverserModules.BC_BP_PRESSURE_METER.get(),"air",0);
        for(String channel:List.of("BP","BC")){
            var mapping=((InstrumentMappings)(Object)gauge).mappings$channels().get(channel);var tag=new CompoundTag();tag.putString("value","pressure");mapping.values().get(0).load(tag,level.registryAccess());
            tag=new CompoundTag();tag.putString("value",channel);mapping.values().get(1).load(tag,level.registryAccess());
        }
        pressure(gauge,500,0);
        var modules=List.<moth.boxxed.panels.api.module.Module>of(control,throttle,brake,reverse,gauge);
        var graph=new TrackGraph();var a=new TrackNode(new TrackNodeLocation(0,64,0).in(level),TrackGraph.nextNodeId(),new Vec3(0,1,0));
        var b=new TrackNode(new TrackNodeLocation(100,64,0).in(level),TrackGraph.nextNodeId(),new Vec3(0,1,0));graph.addNode(a);graph.addNode(b);
        var edge=new TrackEdge(a,b,null,TrackMaterial.ANDESITE);var back=new TrackEdge(b,a,null,TrackMaterial.ANDESITE);graph.putConnection(a,b,edge);graph.putConnection(b,a,back);
        var ops=new RailwayOperations();var steps=new JsonArray();
        String[] actions={"ORIGIN","STOP","REVERSE","TERMINATE"};double[] points={.2,.5,.5,.8};
        for(int i=0;i<4;i++){var s=new JsonObject();s.addProperty("action",actions[i]);s.addProperty("station","Fixture "+i);s.addProperty("offsetSeconds",i*60);s.addProperty("departureOffsetSeconds",i*60+(i==1?20:0));s.addProperty("minimumDwell",i==1?20:0);s.addProperty("edgeId",RailIds.edge(edge));s.addProperty("fromNodeId",RailIds.node(i==3?b:a));s.addProperty("position",points[i]);s.addProperty("speedLimit",40);steps.add(s);}
        var routeJson=new JsonObject();routeJson.addProperty("name","Actuator sequence");routeJson.add("steps",steps);var route=ops.putRoute(routeJson);route=ops.publish(route.id(),route.revision());
        var service=new JsonObject();service.addProperty("route",route.id().toString());service.addProperty("trainNumber","0007");service.addProperty("departureSecond",21600);ops.putService(service);ops.tick();
        var run=ops.runs().iterator().next();var execute=Arrays.stream(AutomaticDriving.class.getDeclaredMethods()).filter(m->m.getName().equals("execute")).findFirst().orElseThrow();execute.setAccessible(true);
        var previous=SignalRuntimeAccess.provider();int[] aspect={0};
        SignalRuntimeAccess.install(new SignalRuntimeAccess.Provider(){public String bindTrack(net.minecraft.server.level.ServerLevel l,net.minecraft.core.BlockPos p){return null;}public int aspectPower(String b,String d){return aspect[0];}public SignalRuntimeAccess.TrainSignal signalForTrain(jp.omiyalab.omiyasignals.compat.PhysicalSignalSample sample){return aspect[0]<0?null:new SignalRuntimeAccess.TrainSignal("fixture",aspect[0]);}public SignalRuntimeAccess.TrainSignal sampleTrain(net.minecraft.server.level.ServerLevel l,net.minecraft.core.BlockPos p){return signalForTrain(null);}});
        try {
            var entryNode=new TrackNode(new TrackNodeLocation(-100,64,0).in(level),TrackGraph.nextNodeId(),new Vec3(0,1,0));
            graph.addNode(entryNode);
            var feeder=new TrackEdge(entryNode,a,null,TrackMaterial.ANDESITE);
            graph.putConnection(entryNode,a,feeder);graph.putConnection(a,entryNode,new TrackEdge(a,entryNode,null,TrackMaterial.ANDESITE));
            com.simibubi.create.Create.RAILWAYS.trackNetworks.put(graph.id,graph);
            var automaticField=TrainControlModule.class.getDeclaredField("automatic");automaticField.setAccessible(true);
            control.traction(new com.shanhaii.dashpanels.reverser.traction.TractionSettings(true,6400000,300000,180,240,2.5,.24,3));
            automaticField.setBoolean(control,true);
            check(!control.atsEnabled(),"unwired ATS defaults off");
            var c=new TrackNode(new TrackNodeLocation(200,64,0).in(level),TrackGraph.nextNodeId(),new Vec3(0,1,0));
            graph.addNode(c);
            var exit=new TrackEdge(b,c,null,TrackMaterial.ANDESITE);
            graph.putConnection(b,c,exit);graph.putConnection(c,b,new TrackEdge(c,b,null,TrackMaterial.ANDESITE));
            var sequence=List.of(marker(edge,.1,RailwayOperations.Action.ORIGIN),marker(feeder,.92,RailwayOperations.Action.PASS),
                    marker(feeder,.96,RailwayOperations.Action.PASS),marker(edge,.08,RailwayOperations.Action.STOP),
                    marker(exit,.5,RailwayOperations.Action.TERMINATE));
            var probe=new RailwayOperations.Run(UUID.randomUUID(),run.service,"TEST",
                    new RailwayOperations.Route(UUID.randomUUID(),"curve",1,sequence,true),0);
            var terminalMarker=marker(edge,.95,RailwayOperations.Action.TERMINATE);
            var endProbe=new RailwayOperations.Run(UUID.randomUUID(),run.service,"END",
                    new RailwayOperations.Route(UUID.randomUUID(),"terminal",1,List.of(sequence.getFirst(),terminalMarker),true),0);
            endProbe.step=1;
            execute.invoke(null,level,ops,endProbe,control,modules,new RailPosition(body.getUniqueId(),graph,exit,17,.20),throttle,brake,reverse);
            check(endProbe.returnMoving && AutomaticDriving.directCommand(control).direction()==-1,"terminal pickup beyond final edge reverses with sub-1 km/h drift");
            var originProbe=new RailwayOperations.Run(UUID.randomUUID(),run.service,"ORIGIN",probe.route,0);
            execute.invoke(null,level,ops,originProbe,control,modules,new RailPosition(body.getUniqueId(),graph,edge,22,-.20),throttle,brake,reverse);
            check(originProbe.returnMoving && AutomaticDriving.directCommand(control).direction()==-1,"overshot origin enters return mode without a velocity reset");
            check(!RailwayOperations.stopped(1.0/3.6) && RailwayOperations.stopped(-.99/3.6),"strict absolute standstill threshold");
            probe.step=1;
            execute.invoke(null,level,ops,probe,control,modules,new RailPosition(body.getUniqueId(),graph,feeder,0,8),throttle,brake,reverse);
            check(AutomaticDriving.directCommand(control).request()>0,"high-speed PASS markers permit acceleration far from stop");
            execute.invoke(null,level,ops,probe,control,modules,new RailPosition(body.getUniqueId(),graph,feeder,90,8),throttle,brake,reverse);
            check(AutomaticDriving.directCommand(control).brakeDemand()>0 && probe.step==1,"already braking for station across two high-speed PASS markers");
            // At 72 km/h and a nominal 1 m/s², the old 80% curve still applied traction 260 m out.
            var longNode=new TrackNode(new TrackNodeLocation(1200,64,0).in(level),TrackGraph.nextNodeId(),new Vec3(0,1,0));graph.addNode(longNode);
            var longEdge=new TrackEdge(c,longNode,null,TrackMaterial.ANDESITE);
            graph.putConnection(c,longNode,longEdge);graph.putConnection(longNode,c,new TrackEdge(longNode,c,null,TrackMaterial.ANDESITE));
            var fast=new RailwayOperations.Run(UUID.randomUUID(),run.service,"FAST",new RailwayOperations.Route(UUID.randomUUID(),"fast",1,
                    List.of(marker(longEdge,.1,RailwayOperations.Action.ORIGIN),marker(longEdge,.8,RailwayOperations.Action.TERMINATE)),true),0);
            fast.step=1;double normalBrake=control.serviceDeceleration.get();
            control.serviceDeceleration.set(1.0);
            execute.invoke(null,level,ops,fast,control,modules,new RailPosition(body.getUniqueId(),graph,longEdge,540,20),throttle,brake,reverse);
            check(AutomaticDriving.directCommand(control).brakeDemand()>0 && AutomaticDriving.directCommand(control).request()==0,"72 km/h brakes by 260 m");
            control.serviceDeceleration.set(normalBrake);
            probe.step=3;
            execute.invoke(null,level,ops,probe,control,modules,new RailPosition(body.getUniqueId(),graph,exit,14,1),throttle,brake,reverse);
            check(probe.returnDirection==1 && AutomaticDriving.directCommand(control).brakeDemand()==1,"cross-edge overrun brakes before forward planning");
            execute.invoke(null,level,ops,probe,control,modules,new RailPosition(body.getUniqueId(),graph,exit,15,0),throttle,brake,reverse);
            check(probe.returnMoving && AutomaticDriving.directCommand(control).direction()==-1 && Math.abs(probe.remaining+107)<.001,
                    "reverse leg follows the stop's published departure route back across the node");
            for(int aspectCode : List.of(-1,9)) {
                aspect[0]=aspectCode;
                execute.invoke(null,level,ops,run,control,modules,new RailPosition(body.getUniqueId(),graph,feeder,75,0),throttle,brake,reverse);
                var frame=AutomaticDriving.directCommand(control);
                check(frame!=null&&frame.request()>0&&frame.brakeDemand()==0,"ATS off permits direct traction on missing or red signal");
            }
            aspect[0]=6;
            var approach=new RailPosition(body.getUniqueId(),graph,feeder,0,8);
            execute.invoke(null,level,ops,run,control,modules,approach,throttle,brake,reverse);
            check(AutomaticDriving.directCommand(control).request()>0,"ATS off permits acceleration above the caution limit");
            control.setValues((name,sink)->{if(name.equals(TrainControlModule.ATS_ENABLE))sink.setAnalog(1);});
            check(control.atsEnabled(),"ATS enable accepts a sustained nonzero input");
            execute.invoke(null,level,ops,run,control,modules,approach,throttle,brake,reverse);
            check(AutomaticDriving.directCommand(control).brakeDemand()>0,"switching on applies the caution speed limit");
            execute.invoke(null,level,ops,run,control,modules,new RailPosition(body.getUniqueId(),graph,feeder,75,0),throttle,brake,reverse);
            check(!run.state.equals("BLOCKED") && AutomaticDriving.directCommand(control).request()>0,"energized ATS permits traction below the ordinary yellow limit");
            aspect[0]=9;
            execute.invoke(null,level,ops,run,control,modules,new RailPosition(body.getUniqueId(),graph,feeder,75,0),throttle,brake,reverse);
            check(run.state.equals("BLOCKED")&&AutomaticDriving.directCommand(control).brakeDemand()>0,"energized ATS stops direct automation at red");
            control.setValues((name,sink)->{if(name.equals(TrainControlModule.ATS_ENABLE))sink.setAnalog(0);});
            execute.invoke(null,level,ops,run,control,modules,new RailPosition(body.getUniqueId(),graph,feeder,75,0),throttle,brake,reverse);
            check(AutomaticDriving.directCommand(control).request()>0,"removing ATS power resumes the same red-signal run");
            control.setValues((name,sink)->{if(name.equals(TrainControlModule.ATS_ENABLE))sink.setAnalog(15);});
            aspect[0]=0;
            execute.invoke(null,level,ops,run,control,modules,new RailPosition(body.getUniqueId(),graph,feeder,75,10),throttle,brake,reverse);
            var direct=AutomaticDriving.directCommand(control);
            check(direct!=null&&direct.request()==0&&direct.brakeDemand()>0&&direct.direction()==1,
                    "a single timetable control update issues direct braking before a stop without waiting for the brake handle");
            automaticField.setBoolean(control,false);control.traction(com.shanhaii.dashpanels.reverser.traction.TractionSettings.DEFAULT);
            execute.invoke(null,level,ops,run,control,modules,new RailPosition(body.getUniqueId(),graph,feeder,75,0),throttle,brake,reverse);
            check(run.step==0 && run.entryPath!=null && run.state.equals("APPROACH_ORIGIN") && throttle.getPosition()>0,"actual feeder automatically routed to first stop: "+run.reason);
            execute.invoke(null,level,ops,run,control,modules,new RailPosition(body.getUniqueId(),graph,edge,20,0),throttle,brake,reverse);
            check(run.step==1&&reverse.getAnalog()==15,"charged origin selects forward and advances actual action: "+run.state+" / "+run.reason+" / "+com.shanhaii.omiyadashpanels.cab.CabTelemetry.sample("air",gauge).readings()+" / reverse="+reverse.getAnalog());
            execute.invoke(null,level,ops,run,control,modules,new RailPosition(body.getUniqueId(),graph,edge,22,0),throttle,brake,reverse);
            check(throttle.getPosition()>0&&brake.getPosition()==8,"clear signal and released brakes permit traction");
            control.traction(new com.shanhaii.dashpanels.reverser.traction.TractionSettings(true,6400000,300000,180,240,2.5,.24,3));
            automaticField.setBoolean(control,true);
            var overshot=new RailPosition(body.getUniqueId(),graph,edge,62,2);
            execute.invoke(null,level,ops,run,control,modules,overshot,throttle,brake,reverse);
            check(run.step==1 && run.arrived<0 && !run.returnMoving && AutomaticDriving.directCommand(control).brakeDemand()==1,"moving overrun brakes before reversing");
            overshot=new RailPosition(body.getUniqueId(),graph,edge,65,0);
            aspect[0]=9;
            execute.invoke(null,level,ops,run,control,modules,overshot,throttle,brake,reverse);
            check(run.state.equals("BLOCKED") && AutomaticDriving.directCommand(control).request()==0,"return waits at red");
            aspect[0]=0;
            execute.invoke(null,level,ops,run,control,modules,overshot,throttle,brake,reverse);
            check(run.returnMoving && AutomaticDriving.directCommand(control).direction()==-1 && AutomaticDriving.directCommand(control).request()>0,"return after signal clears");
            execute.invoke(null,level,ops,run,control,modules,new RailPosition(body.getUniqueId(),graph,edge,50.4,0),throttle,brake,reverse);
            check(run.returnDirection==0 && run.automaticDirection==1 && run.arrived>=0 && run.step==1,"recovered berth records arrival under original direction");
            automaticField.setBoolean(control,false);control.traction(com.shanhaii.dashpanels.reverser.traction.TractionSettings.DEFAULT);
            aspect[0]=9;execute.invoke(null,level,ops,run,control,modules,new RailPosition(body.getUniqueId(),graph,edge,25,2),throttle,brake,reverse);
            check(throttle.getPosition()==0&&brake.getPosition()<8&&run.state.equals("BLOCKED"),"restrictive signal removes traction and commands braking");aspect[0]=0;
            execute.invoke(null,level,ops,run,control,modules,new RailPosition(body.getUniqueId(),graph,edge,50,0),throttle,brake,reverse);
            check(run.step==1&&run.state.equals("DWELL"),"early stop waits for schedule and minimum dwell");ops.tickWorld(23);
            aspect[0]=9;execute.invoke(null,level,ops,run,control,modules,new RailPosition(body.getUniqueId(),graph,edge,50,0),throttle,brake,reverse);
            check(run.step==1&&run.actual.size()==1&&run.state.equals("BLOCKED"),"red departure signal cannot record a departure");aspect[0]=0;
            execute.invoke(null,level,ops,run,control,modules,new RailPosition(body.getUniqueId(),graph,edge,50,0),throttle,brake,reverse);
            check(run.step==2&&run.actual.size()==2,"verified stop records arrival and departure once");ops.tickWorld(34);
            execute.invoke(null,level,ops,run,control,modules,new RailPosition(body.getUniqueId(),graph,edge,50,0),throttle,brake,reverse);
            check(run.step==2&&reverse.getAnalog()==15&&run.state.equals("BRAKING"),"reversal waits for physical brake feedback");
            pressure(gauge,500,150);
            execute.invoke(null,level,ops,run,control,modules,new RailPosition(body.getUniqueId(),graph,edge,50,0),throttle,brake,reverse);
            check(run.step==3&&reverse.getAnalog()==0&&brake.getPosition()<8,"stopped reversal changes actual reverser under brake");ops.tickWorld(51);
            execute.invoke(null,level,ops,run,control,modules,new RailPosition(body.getUniqueId(),graph,back,80,-.20),throttle,brake,reverse);
            check(run.state.equals("COMPLETE")&&throttle.getPosition()==0&&brake.getPosition()<8,"terminal requires physical stopped feedback and retains brake");
            check(run.actual.size()==4,"one durable result per physical action");
        }finally{com.simibubi.create.Create.RAILWAYS.trackNetworks.remove(graph.id);SignalRuntimeAccess.install(previous);dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).removeSubLevel(body,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);}
        h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=100,batch="hud_timetable")
    public static void timetable_follows_current_number(GameTestHelper h)throws Exception {
        var level=h.getLevel();
        var body=CouplingSmoke.body(h,2);
        var ops=RailwayOperations.get(level.getServer());
        var serviceIds=new ArrayList<UUID>();
        var prefix="HUD"+body.getUniqueId().toString().substring(0,8).toUpperCase(Locale.ROOT);
        String firstNumber=prefix+"A",secondNumber=prefix+"B";
        try {
            var panel=CouplingExtensionsSmoke.panel(body,0);
            var desk=CouplingSmoke.module(panel,ReverserModules.TRAIN_CONTROL.get(),"master",0);
            var cab=new com.shanhaii.omiyadashpanels.cab.CabBindings.Cab(UUID.randomUUID(),panel.getBlockPos());
            cab.body=body.getUniqueId();
            cab.panels.add(new com.shanhaii.omiyadashpanels.cab.CabBindings.Panel(UUID.randomUUID(),panel.getBlockPos()));
            var draft=ops.putRoute(JsonParser.parseString("""
                    {"name":"HUD test","steps":[{"action":"ORIGIN","station":"A","offsetSeconds":0},
                    {"action":"TERMINATE","station":"B","offsetSeconds":30}]}
                    """).getAsJsonObject());
            var route=ops.publish(draft.id(),draft.revision());
            var runs=new ArrayList<RailwayOperations.Run>();
            for(String number:List.of(firstNumber,secondNumber)){
                var request=new JsonObject();
                request.addProperty("route",route.id().toString());
                request.addProperty("departureSecond",70000);
                request.addProperty("trainNumber",number);
                var service=ops.putService(request);
                serviceIds.add(service.id());
                runs.add(ops.departNow(service.id()));
            }
            var old=runs.getFirst();
            old.controller=((ModuleIdentity)(Object)desk).moduleId();
            old.vehicle=cab.body;
            java.util.function.Supplier<String> timetable=()->CabNavigation.rows(level,cab).stream()
                    .filter(row->row.key().equals("system/timetable")).findFirst().orElseThrow().state().getString();
            desk.setTrainNumber(firstNumber.toLowerCase(Locale.ROOT),false);
            check(timetable.get().contains(firstNumber)&&CabNavigation.nextStop(level,desk).station().equals("B"),"current active run and stop");
            var before=new CabPackets.Data(cab.id,CabNavigation.rows(level,cab),Map.of());
            desk.setTrainNumber("",true);
            var saved=TrainControlModule.VehicleParameters.load(desk.vehicleParameters().save());
            desk.vehicleParameters(saved.withModuleName(desk.getName()));
            check(saved.noTrainNumber()&&timetable.get().equals("无车次")&&CabNavigation.nextStop(level,desk).equals(CabNavigation.StopDisplay.EMPTY),"clear active run while retaining operational history");
            var after=new CabPackets.Data(cab.id,CabNavigation.rows(level,cab),Map.of());
            var buffer=new RegistryFriendlyByteBuf(Unpooled.buffer(),level.registryAccess());
            try {
                CabPackets.Delta.CODEC.encode(buffer,CabPackets.Delta.between(before,after));
                var received=CabPackets.Delta.CODEC.decode(buffer).apply(before);
                check(received.rows().stream().filter(row->row.key().equals("system/timetable")).findFirst().orElseThrow()
                        .state().getString().equals("无车次"),"client HUD delta replaces the old timetable");
            } finally {buffer.release();}
            check(CabNavigation.options(level,cab.id).services().isEmpty(),"no stale service choices");
            desk.setTrainNumber("",false);
            check(timetable.get().equals("无车次"),"automatic identification cannot recover a number from a stale desk claim");
            old.state="COMPLETE";
            desk.setTrainNumber(firstNumber,false);
            check(timetable.get().contains(firstNumber),"same-number completion available");
            desk.setTrainNumber("",true);
            check(timetable.get().equals("无车次"),"completed run cleared");
            desk.setTrainNumber(secondNumber,false);
            check(timetable.get().contains(secondNumber),"new number resolves its own run");
            runs.getLast().vehicle=UUID.randomUUID();
            check(!timetable.get().contains(prefix),"another vehicle cannot supply a timetable");
            check(old.state.equals("COMPLETE")&&old.vehicle.equals(cab.body),"dashboard leaves history intact");
            h.succeed();
        } finally {
            for(var run:ops.runs())if(serviceIds.contains(run.service))ops.controlRun(run.id,"cancel");
            for(var id:serviceIds)ops.removeService(id);
            dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level).removeSubLevel(body,dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        }
    }
    private static RailwayOperations.Step marker(TrackEdge edge,double position,RailwayOperations.Action action){
        return new RailwayOperations.Step(action,"",0,0,RailIds.edge(edge),RailIds.node(edge.node1),null,null,null,position,0,0,120,null,null);
    }
    private static void pressure(moth.boxxed.panels.api.module.Module gauge,double bp,double bc){for(var e:Map.of("BP",bp,"BC",bc).entrySet()){((FloatReadingStore)(Object)gauge).readings$values().put(e.getKey(),new FloatReadingStore.Reading(e.getValue(),"kPa",500,e.getKey()));ReadingFreshness.touch(gauge,e.getKey());}}
}
